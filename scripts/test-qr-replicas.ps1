
<#
.SYNOPSIS
Cross-replica QR acceptance checks for feature 0007.

.DESCRIPTION
Start the complete Docker Compose product first:
    docker compose up --build -d --wait
Then run:
    pwsh -File scripts/test-qr-replicas.ps1
The script:
- Creates a short URL through nginx.
- Requests its PNG directly from app1 and app2.
- Requests its PNG through nginx.
- Decodes all downloaded images using the project's ZXing verifier.
- Confirms that QR requests do not create click rows.
- Resolves the public short URL through the host's public endpoint.
- Checks the expected 307 and Location.

The generated test link is retained in PostgreSQL, following the
acceptance-script approach used by features 0004 and 0008.
#>

[CmdletBinding()]
param(
    [string] $LoadBalancerUrl = 'http://lb',
    [string] $PublicBaseUrl = 'http://localhost:8080'
)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false

$workspace = Split-Path -Parent $PSScriptRoot
$runId = [Guid]::NewGuid().ToString('N')
$artifactDir = Join-Path $workspace "build/qr-acceptance/$runId"

function Invoke-Compose {
    param([string[]] $Command)

    $previousPreference = $ErrorActionPreference

    try {
        $ErrorActionPreference = 'Continue'
        $output = & docker compose @Command 2>&1
    }
    finally {
        $ErrorActionPreference = $previousPreference
    }

    if ($LASTEXITCODE -ne 0) {
        throw "Docker Compose command failed: $($output -join [Environment]::NewLine)"
    }

    return ($output -join "`n").Trim()
}

function Assert-Condition {
    param(
        [bool] $Condition,
        [string] $Message
    )

    if (-not $Condition) {
        throw $Message
    }
}

function Invoke-Request {
    param(
        [string] $Destination,
        [string] $Path,
        [string] $Method = 'GET',
        [string] $UrlForm = ''
    )

    $source = if ($Destination -eq 'app2') { 'app2' } else { 'app1' }
    $origin = if ($Destination -eq 'lb') {
        $LoadBalancerUrl.TrimEnd('/')
    } else {
        'http://localhost:8080'
    }

    $command = @(
        'exec', '-T', $source, 'curl',
        '--silent', '--show-error', '--max-time', '20',
        '--include', '--request', $Method
    )

    if ($UrlForm) {
        $command += @('--data-urlencode', "url=$UrlForm")
    }

    $raw = Invoke-Compose -Command ($command + "$origin$Path")
    $parts = ($raw -replace "`r`n", "`n") -split "`n`n", 2
    $lines = $parts[0] -split "`n"

    $headers = @{}

    foreach ($line in ($lines | Select-Object -Skip 1)) {
        $header = $line -split ':', 2

        if ($header.Length -eq 2) {
            $headers[$header[0].ToLowerInvariant()] = $header[1].Trim()
        }
    }

    [pscustomobject] @{
        Status = [int] ($lines[0] -split ' ')[1]
        Headers = $headers
        Body = if ($parts.Length -eq 2) { $parts[1] } else { '' }
    }
}

function Get-ClickCount {
    param([string] $Hash)

    $sql = "SELECT count(*) FROM click WHERE hash = '$Hash'"

    $result = Invoke-Compose -Command @(
        'exec', '-T', 'db',
        'psql', '-U', 'urlshortener', '-d', 'urlshortener',
        '-v', 'ON_ERROR_STOP=1', '-At', '-c', $sql
    )

    return [int] $result
}

function Save-QrFromReplica {
    param(
        [string] $Destination,
        [string] $Hash
    )

    $source = if ($Destination -eq 'app2') { 'app2' } else { 'app1' }

    $origin = switch ($Destination) {
        'app1' { 'http://localhost:8080' }
        'app2' { 'http://localhost:8080' }
        'lb'   { $LoadBalancerUrl.TrimEnd('/') }
        default { throw "Unknown destination: $Destination" }
    }

    $remoteName = "qr-$runId-$Destination.png"
    $remotePath = "/tmp/$remoteName"
    $localPath = Join-Path $artifactDir $remoteName

    $output = Invoke-Compose -Command @(
        'exec', '-T', $source, 'curl',
        '--silent', '--show-error', '--max-time', '15',
        '--output', $remotePath,
        '--write-out', '%{http_code}|%{content_type}',
        '--header', 'Accept: image/png',
        "$origin/api/link/$Hash/qr"
    )

    $metadata = $output -split '\|', 2

    Assert-Condition (
        $metadata.Count -eq 2 -and
        $metadata[0] -eq '200' -and
        $metadata[1] -match '^image/png'
    ) "$Destination QR expected 200 image/png, got '$output'"

    $null = Invoke-Compose -Command @(
        'cp',
        ("{0}:{1}" -f $source, $remotePath),
        $localPath
    )

    $bytes = [System.IO.File]::ReadAllBytes($localPath)
    $signature = [byte[]](137, 80, 78, 71, 13, 10, 26, 10)

    Assert-Condition ($bytes.Length -gt 100) "$Destination returned an empty or truncated PNG"

    for ($index = 0; $index -lt $signature.Length; $index++) {
        Assert-Condition (
            $bytes[$index] -eq $signature[$index]
        ) "$Destination did not return a valid PNG signature"
    }

    Write-Host "PASS ${Destination}: HTTP 200, image/png, valid PNG file"

    [pscustomobject] @{
        Destination = $Destination
        Source = $source
        RemotePath = $remotePath
        LocalPath = $localPath
    }
}

function Assert-PublicRedirect {
    param(
        [string] $ShortUrl,
        [string] $ExpectedTarget
    )

    $headersFile = Join-Path $artifactDir 'redirect-headers.txt'
    $bodyFile = Join-Path $artifactDir 'redirect-body.txt'

    $curl = if ($env:OS -eq 'Windows_NT') {
        'curl.exe'
    } else {
        'curl'
    }

    $status = & $curl `
        --silent --show-error --max-time 15 `
        --dump-header $headersFile `
        --output $bodyFile `
        --write-out '%{http_code}' `
        $ShortUrl

    if ($LASTEXITCODE -ne 0) {
        throw "Could not resolve the public short URL: $ShortUrl"
    }

    Assert-Condition (
        [string]$status -eq '307'
    ) "Public URL expected HTTP 307, got $status"

    $locationLine =
        Get-Content $headersFile |
        Where-Object { $_ -match '^Location:' } |
        Select-Object -Last 1

    Assert-Condition (
        -not [string]::IsNullOrWhiteSpace($locationLine)
    ) 'Public redirect did not return a Location header'

    $actualTarget = ($locationLine -replace '^Location:\s*', '').Trim()

    Assert-Condition (
        $actualTarget -ceq $ExpectedTarget
    ) "Public redirect returned '$actualTarget', expected '$ExpectedTarget'"

    Write-Host "PASS public short URL resolves through the host endpoint: 307"
}

$remoteFiles = [System.Collections.Generic.List[object]]::new()

Push-Location -LiteralPath $workspace

try {
    $null = New-Item -ItemType Directory -Force -Path $artifactDir

    # 1. Verify that every product component is running.
    $running = (
        Invoke-Compose -Command @('ps', '--status', 'running', '--services')
    ) -split "`n"

    foreach ($service in @('db', 'redis', 'rabbit', 'app1', 'app2', 'lb')) {
        Assert-Condition (
            $service -in $running
        ) "Start the Compose stack first: $service is not running"
    }

    # 2. Verify readiness directly on both replicas and through nginx.
    foreach ($destination in @('app1', 'app2', 'lb')) {
        $ready = Invoke-Request `
            -Destination $destination `
            -Path '/actuator/health/readiness'

        Assert-Condition (
            $ready.Status -eq 200
        ) "$destination readiness returned $($ready.Status)"
    }

    Write-Host 'PASS app1, app2 and load balancer are ready'

    # 3. Create a new URL through the load balancer.
    $target = "http://127.0.0.1:9/qr-acceptance/$runId"

    $created = Invoke-Request `
        -Destination 'lb' `
        -Path '/api/link' `
        -Method 'POST' `
        -UrlForm $target

    Assert-Condition (
        $created.Status -eq 201
    ) "Create expected 201, got $($created.Status): $($created.Body)"

    $createdBody = $created.Body | ConvertFrom-Json
    $hash = [string] $createdBody.hash

    Assert-Condition (
        $hash -cmatch '^[A-Za-z0-9]+$'
    ) "Unexpected hash: $hash"

    $shortUrl = [string] $created.Headers['location']

    Assert-Condition (
        $shortUrl -ceq [string] $createdBody.url
    ) 'JSON url differs from the Location header'

    $expectedPublicUrl = "$($PublicBaseUrl.TrimEnd('/'))/$hash"

    Assert-Condition (
        $shortUrl -ceq $expectedPublicUrl
    ) "Expected public Location '$expectedPublicUrl', got '$shortUrl'"

    Write-Host "Created hash=$hash"
    Write-Host "Public URL=$shortUrl"
    Write-Host "Target=$target"

    # 4. Check that creation did not register a click.
    $initialClicks = Get-ClickCount -Hash $hash

    Assert-Condition (
        $initialClicks -eq 0
    ) "New link unexpectedly has $initialClicks click rows"

    # 5. Request the QR directly from app1, app2 and through nginx.
    foreach ($destination in @('app1', 'app2', 'lb')) {
        $artifact = Save-QrFromReplica `
            -Destination $destination `
            -Hash $hash

        $remoteFiles.Add($artifact)
    }

    # 6. Decode all PNGs using the project's ZXing implementation.
    $pngFiles = @($remoteFiles | ForEach-Object { $_.LocalPath })

    $env:QR_EXPECTED_CONTENT = $shortUrl
    $env:QR_PNG_FILES = $pngFiles -join [System.IO.Path]::PathSeparator

    $gradle = if ($env:OS -eq 'Windows_NT') {
        '.\gradlew.bat'
    } else {
        './gradlew'
    }

    & $gradle --no-daemon verifyQrPng

    if ($LASTEXITCODE -ne 0) {
        throw 'One or more downloaded QR images did not decode correctly'
    }

    Write-Host 'PASS app1, app2 and nginx PNGs decode to the same public URL'

    # 7. QR requests must not create clicks.
    $clicksAfterQr = Get-ClickCount -Hash $hash

    Assert-Condition (
        $clicksAfterQr -eq $initialClicks
    ) 'Requesting QR images unexpectedly created click rows'

    Write-Host 'PASS QR generation created zero click rows'

    # 8. Resolve the URL encoded in the images through the public host endpoint.
    Assert-PublicRedirect `
        -ShortUrl $shortUrl `
        -ExpectedTarget $target

    Write-Host ''
    Write-Host 'PASS feature 0007: both replicas, nginx, QR decoding and public redirect'
    Write-Host "Evidence directory: $artifactDir"
}
finally {
    Remove-Item Env:\QR_EXPECTED_CONTENT -ErrorAction SilentlyContinue
    Remove-Item Env:\QR_PNG_FILES -ErrorAction SilentlyContinue

    # Remove temporary files from the app containers.
    foreach ($artifact in $remoteFiles) {
        try {
            $null = Invoke-Compose -Command @(
                'exec', '-T', $artifact.Source,
                'rm', '-f', $artifact.RemotePath
            )
        }
        catch {
            Write-Warning "Could not remove temporary file $($artifact.RemotePath)"
        }
    }

    Pop-Location
}
