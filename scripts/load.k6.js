import http from "k6/http";
import { check, sleep } from "k6";

export const options = {
  vus: Number(__ENV.VUS || 5),
  duration: __ENV.DURATION || "30s",
  thresholds: {
    checks: ["rate==1"],
  },
};

const BASE = __ENV.BASE_URL || "http://localhost:8080";

export default function () {
  const create = http.post(`${BASE}/api/link`, { url: "https://example.com/load" });
  if (check(create, { "create 201": (response) => response.status === 201 })) {
    let hash;
    try {
      hash = create.json("hash");
    } catch (_) {
      hash = null;
    }

    if (check(hash, { "create returned a hash": (value) => typeof value === "string" && value.length > 0 })) {
      const redirect = http.get(`${BASE}/${hash}`, { redirects: 0 });
      check(redirect, { "redirect 307": (response) => response.status === 307 });
    }
  }
  sleep(0.2);
}
