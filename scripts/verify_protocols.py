"""Black-box protocol acceptance, including both replicas; Python standard library only.

Run: docker compose --profile verify run --rm acceptance
The runner serves controlled target pages on its own container address.
"""
import base64
import hashlib
import http.client
import json
import os
import socket
import struct
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlencode, urlsplit

BASE = os.environ.get("BASE_URL", "http://localhost:8080")
REPLICAS = [os.environ.get("APP1_URL", BASE), os.environ.get("APP2_URL", BASE)]
TOKEN = os.environ.get("ADMIN_TOKEN", "test-admin-token")
RESULTS = []
RELEASE = threading.Event()
STOP_SLOW = threading.Event()


def check(name, passed, details=None):
    RESULTS.append({"check": name, "passed": bool(passed), "details": details})
    assert passed, f"{name}: {details}"


def request(base, path, method="GET", body=None, headers=None):
    uri = urlsplit(base)
    conn = http.client.HTTPConnection(uri.hostname, uri.port or 80, timeout=10)
    conn.request(method, path, body=body, headers=headers or {})
    reply = conn.getresponse()
    result = reply.status, dict((k.lower(), v) for k, v in reply.getheaders()), reply.read()
    conn.close()
    return result


def create(target, base=BASE):
    status, headers, body = request(base, "/api/link", "POST", urlencode({"url": target}),
                                    {"Content-Type": "application/x-www-form-urlencoded"})
    data = json.loads(body)
    check("create 201 and exact public authority", status == 201 and
          headers["location"] == data["url"] == base + "/" + data["hash"], data)
    return data["hash"]


def problem(path, expected, method="GET", body=None, headers=None):
    status, response_headers, raw = request(BASE, path, method, body, headers)
    data = json.loads(raw)
    check(f"problem {expected} {path}", status == expected and
          response_headers.get("content-type", "").startswith("application/problem+json") and
          all(data.get(key) for key in ("type", "title", "detail", "instance")) and
          data.get("status") == expected and data["instance"] == path, data)


class Target(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path == "/hold":
            RELEASE.wait(10)
        if self.path == "/slow-body":
            self.send_response(200)
            self.send_header("Content-Length", "1000")
            self.end_headers()
            self.wfile.write(b"<html>")
            self.wfile.flush()
            STOP_SLOW.wait(20)
            return
        body = b'<html><head><meta property="og:title" content="Protocol story"><title>Fallback</title></head></html>'
        self.send_response(200)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        try:
            self.wfile.write(body)
        except (BrokenPipeError, ConnectionResetError):
            pass

    def log_message(self, *_):
        pass


class Events:
    def __init__(self, base, hash_value):
        uri = urlsplit(base)
        self.conn = http.client.HTTPConnection(uri.hostname, uri.port or 80, timeout=8)
        self.conn.request("GET", f"/api/preview/{hash_value}/events", headers={"Accept": "text/event-stream"})
        self.response = self.conn.getresponse()
        check("SSE content type", self.response.status == 200 and
              self.response.getheader("Content-Type").startswith("text/event-stream"))

    def next(self):
        while True:
            line = self.response.readline()
            if not line:
                raise AssertionError("SSE ended before the expected event")
            if line.startswith(b"data:"):
                return json.loads(line[5:])

    def close(self):
        self.response.close()
        self.conn.close()


class Socket:
    def __init__(self, base):
        uri = urlsplit(base)
        self.sock = socket.create_connection((uri.hostname, uri.port or 80), timeout=8)
        self.file = self.sock.makefile("rb")
        key = base64.b64encode(os.urandom(16)).decode()
        self.sock.sendall((f"GET /api/stats/live/socket HTTP/1.1\r\nHost: {uri.netloc}\r\n"
                           "Upgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13\r\n"
                           f"Sec-WebSocket-Key: {key}\r\n\r\n").encode())
        check("WebSocket upgrade 101", b" 101 " in self.file.readline())
        headers = {}
        while True:
            line = self.file.readline().strip()
            if not line:
                break
            name, value = line.split(b":", 1)
            headers[name.lower()] = value.strip()
        expected = base64.b64encode(hashlib.sha1((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").encode()).digest())
        check("WebSocket accept challenge", headers.get(b"sec-websocket-accept") == expected)

    def send_frame(self, data, opcode=1):
        mask = os.urandom(4)
        length = len(data)
        prefix = bytes([0x80 | opcode, 0x80 | length]) if length < 126 else bytes([0x80 | opcode, 0xFE]) + struct.pack("!H", length)
        self.sock.sendall(prefix + mask + bytes(value ^ mask[i % 4] for i, value in enumerate(data)))

    def command(self, action, hash_value=""):
        self.send_frame(json.dumps({"action": action, "hash": hash_value}).encode())

    def exact(self, count):
        value = self.file.read(count)
        if len(value) != count:
            raise AssertionError("WebSocket closed unexpectedly")
        return value

    def next(self):
        fragments = bytearray()
        while True:
            first, second = self.exact(2)
            length = second & 127
            if length == 126:
                length = struct.unpack("!H", self.exact(2))[0]
            elif length == 127:
                length = struct.unpack("!Q", self.exact(8))[0]
            data = self.exact(length)
            opcode = first & 15
            if opcode == 9:
                self.send_frame(data, opcode=10)
                continue
            if opcode == 8:
                raise AssertionError("Unexpected WebSocket close")
            fragments.extend(data)
            if first & 128:
                return json.loads(fragments)

    def close(self):
        try:
            self.send_frame(struct.pack("!H", 1000), opcode=8)
        finally:
            self.file.close()
            self.sock.close()


def wait_preview(hash_value, expected):
    until = time.monotonic() + 20
    while time.monotonic() < until:
        status, _, body = request(BASE, f"/api/preview/{hash_value}")
        if status == 200 and json.loads(body)["status"] == expected:
            return
        time.sleep(0.1)
    raise AssertionError(f"Preview did not reach {expected} within 20 seconds")


def main(target):
    form = {"Content-Type": "application/x-www-form-urlencoded"}
    problem("/api/link", 400, "POST", "url=+++", form)
    problem("/api/link", 400, "POST", "", form)
    problem("/api/link", 415, "POST", "{}", {"Content-Type": "application/json"})
    problem("/api/link", 406, "POST", "url=https%3A%2F%2Fexample.com", dict(form, Accept="text/plain"))
    problem("/missing-protocol-check", 404)
    problem("/api/stats/missing-protocol-check", 404)
    problem("/api/link/missing-protocol-check", 404)
    problem("/api/preview/missing-protocol-check/events", 404)
    problem("/api/stats/live/socket", 400)
    problem("/api/stats/live/socket", 403, headers={"Origin": "https://different.example"})
    hash_value = create(target + "/hold")
    wait_preview(hash_value, "PENDING")
    streams = []
    try:
        for base in [*REPLICAS, BASE]:
            stream = Events(base, hash_value)
            streams.append(stream)
            check("SSE initial PENDING", stream.next()["status"] == "PENDING")
        RELEASE.set()
        for stream in streams:
            data = stream.next()
            check("SSE cross-replica terminal push", data["status"] == "READY" and data["title"] == "Protocol story", data)
    finally:
        RELEASE.set()
        for stream in streams:
            stream.close()
    slow_started = time.monotonic()
    slow_hash = create(target + "/slow-body")
    wait_preview(slow_hash, "FAILED")
    check("Complete-body deadline within 20 seconds", time.monotonic() - slow_started < 20)
    sockets = []
    try:
        for base in [*REPLICAS, BASE]:
            ws = Socket(base)
            sockets.append(ws)
            ws.command("subscribe", hash_value)
            check("WebSocket initial zero", ws.next().get("totalClicks") == 0)
        check("Exact returned link redirects", request(BASE, "/" + hash_value)[0] == 307)
        for ws in sockets:
            check("WebSocket cross-replica push", ws.next().get("totalClicks") == 1)
            ws.command("ping")
            check("WebSocket client command pong", ws.next().get("type") == "pong")
            ws.command("subscribe", "missing-protocol-check")
            check("WebSocket unknown hash error", ws.next().get("problem", {}).get("status") == 404)
        _, initial_headers, initial_body = request(REPLICAS[0], f"/api/link/{hash_value}")
        etag = initial_headers["etag"]
        check("Metadata cache requires revalidation", initial_headers.get("cache-control") == "no-cache")
        check("Metadata initially active", json.loads(initial_body)["active"] is True)
        for base in REPLICAS:
            status, headers, body = request(base, f"/api/link/{hash_value}", headers={"If-None-Match": etag})
            check("Cross-replica conditional GET 304", status == 304 and not body and headers.get("etag") == etag)
        problem(f"/api/link/{hash_value}/deactivate", 401, "POST")
        check("Deactivation 204", request(BASE, f"/api/link/{hash_value}/deactivate", "POST", headers={"X-Admin-Token": TOKEN})[0] == 204)
        for base in [*REPLICAS, BASE]:
            status, headers, body = request(base, f"/api/link/{hash_value}", headers={"If-None-Match": etag})
            check("ETag invalidated immediately on every replica", status == 200 and headers["etag"] != etag and json.loads(body)["active"] is False)
        problem("/" + hash_value, 410)
        for ws in sockets:
            update = ws.next()
            check("WebSocket committed deactivation push", update.get("active") is False and update.get("totalClicks") == 1)
            ws.command("unsubscribe", hash_value)
            check("WebSocket unsubscribe", ws.next().get("type") == "unsubscribed")
    finally:
        for ws in sockets:
            ws.close()


if __name__ == "__main__":
    server = ThreadingHTTPServer(("0.0.0.0", 8099), Target)
    server.daemon_threads = True
    threading.Thread(target=server.serve_forever, daemon=True).start()
    address = os.environ.get("FIXTURE_HOST", socket.gethostbyname(socket.gethostname()))
    try:
        main(f"http://{address}:8099")
        print(json.dumps({"passed": len(RESULTS), "checks": RESULTS}, indent=2))
    finally:
        RELEASE.set()
        STOP_SLOW.set()
        server.shutdown()
