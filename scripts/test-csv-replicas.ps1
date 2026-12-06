
<#
.SYNOPSIS
Cross-replica CSV acceptance for feature 0005.

.DESCRIPTION
Requires the complete Docker Compose product to be running:
    docker compose up --build -d --wait

Run:
    pwsh -File scripts/test-csv-replicas.ps1

Checks:
- CSV upload directly through app1 and app2.
- Original CSV columns and row results.
- Public URL origin and generated hashes.
- Redirect from the other application replica.
- GET /{hash} remains a 307 even with Accept: image/png.
- Two completion records are eventually stored by analytics.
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
$artifactDir = Join-Path $workspace "build/csv-acceptance/$runId"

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
        throw "Docker Compose command failed: $($output -join "`n")"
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

function Test-Readiness {
    param([string] $Destination)

    $source = if ($Destination -eq 'app2') { 'app2' } else { 'app1' }
    $origin = if ($Destination -eq 'lb') {
        $LoadBalancerUrl.TrimEnd('/')
    } else {
        'http://localhost:8080'
    }

    $status = Invoke-Compose -Command @(
        'exec', '-T', $source, 'curl',
        '--silent', '--show-error',
        '--output', '/dev/null',
        '--write-out', '%{http_code}',
        "$origin/actuator/health/readiness"
    )

    Assert-Condition ($status -eq '200') "$Destination readiness returned $status"
}

function Invoke-CsvUpload {
    param(
        [string] $Source,
        [string] $Target
    )

    $remoteInput = "/tmp/csv-$runId-$Source-input.csv"
    $remoteOutput = "/tmp/csv-$runId-$Source-output.csv"
    $localInput = Join-Path $artifactDir "$Source-input.csv"
    $localOutput = Join-Path $artifactDir "$Source-response.csv"

    $csv =
        "name,url,description`r`n" +
        "$Source,$Target,""description, with comma""`r`n" +
        "blank,   ,blank URL`r`n" +
        "invalid,not-a-url,invalid URL`r`n"

    [System.IO.File]::WriteAllText(
        $localInput,
        $csv,
        [System.Text.UTF8Encoding]::new($false)
    )

    Invoke-Compose -Command @(
        'cp', $localInput, "${Source}:$remoteInput"
    ) | Out-Null

    $metadata = Invoke-Compose -Command @(
        'exec', '-T', $Source, 'curl',
        '--silent', '--show-error', '--max-time', '30',
        '--output', $remoteOutput,
        '--write-out', '%{http_code}|%{content_type}',
        '--header', 'Accept: text/csv',
        '--form', "file=@$remoteInput;type=text/csv",
        'http://localhost:8080/api/link/csv'
    )

    $parts = $metadata -split '\|', 2

    Assert-Condition (
        $parts.Count -eq 2 -and
        $parts[0] -eq '200' -and
        $parts[1] -match '^text/csv(;|$)'
    ) "$Source CSV upload returned '$metadata'"

    Invoke-Compose -Command @(
        'cp', "${Source}:$remoteOutput", $localOutput
    ) | Out-Null

    $header = (Get-Content -LiteralPath $localOutput -TotalCount 1).Trim()

    Assert-Condition (
        $header -ceq 'name,url,description,shortUrl,status'
    ) "$Source returned an unexpected CSV header: $header"

    $rows = @(Import-Csv -LiteralPath $localOutput)

    Assert-Condition ($rows.Count -eq 3) "$Source returned $($rows.Count) rows instead of 3"

    $statuses = @($rows | ForEach-Object { $_.status })

    Assert-Condition (
        ($statuses -join ',') -ceq 'CREATED,BLANK_URL,INVALID_URL'
    ) "$Source returned unexpected statuses: $($statuses -join ',')"

    Assert-Condition (
        $rows[0].description -ceq 'description, with comma'
    ) "$Source did not preserve the quoted comma"

    Assert-Condition (
        $rows[1].shortUrl -eq '' -and $rows[2].shortUrl -eq ''
    ) "$Source returned a shortUrl for a rejected row"

    $shortUri = [System.Uri]::new([string]$rows[0].shortUrl)
    $expectedOrigin = [System.Uri]::new($PublicBaseUrl)
    $hash = $shortUri.AbsolutePath.Trim('/')

    Assert-Condition (
        $shortUri.Scheme -ceq $expectedOrigin.Scheme -and
        $shortUri.Authority -ceq $expectedOrigin.Authority
    ) "$Source returned an incorrect public URL: $shortUri"

    Assert-Condition (
        $hash -cmatch '^[A-Za-z0-9]+$'
    ) "$Source returned an invalid short hash: $hash"

    Write-Host "PASS ${Source}: CSV 200, correct rows, public URL and hash=$hash"

    return [pscustomobject] @{
        Hash = $hash
        Target = $Target
        Response = $localOutput
    }
}

function Assert-RedirectFromReplica {
    param(
        [string] $Destination,
        [string] $Hash,
        [string] $ExpectedTarget
    )

    $source = if ($Destination -eq 'app2') { 'app2' } else { 'app1' }
    $origin = if ($Destination -eq 'lb') {
        $LoadBalancerUrl.TrimEnd('/')
    } else {
        'http://localhost:8080'
    }

    $raw = Invoke-Compose -Command @(
        'exec', '-T', $source, 'curl',
        '--silent', '--show-error', '--max-time', '15',
        '--dump-header', '-',
        '--output', '/dev/null',
        '--write-out', "`n%{http_code}",
        '--header', 'Accept: image/png',
        "$origin/$Hash"
    )

    $statusMatch = [regex]::Match($raw, '(?m)^307\s*$')
    $locationMatch = [regex]::Match($raw, '(?im)^Location:\s*(.+?)\s*$')

    Assert-Condition $statusMatch.Success "$Destination did not return HTTP 307"
    Assert-Condition $locationMatch.Success "$Destination did not return Location"

    $actualTarget = $locationMatch.Groups[1].Value.Trim()

    Assert-Condition (
        $actualTarget -ceq $ExpectedTarget
    ) "$Destination redirected to '$actualTarget', expected '$ExpectedTarget'"

    Write-Host "PASS ${Destination}: HTTP 307, correct Location for $Hash"
}

function Get-CsvStatsCount {
    param([DateTimeOffset] $StartedAt)

    $timestamp = $StartedAt.ToUniversalTime().ToString(
        'yyyy-MM-dd HH:mm:ss.fff zzz',
        [System.Globalization.CultureInfo]::InvariantCulture
    )

    $sql =
        "SELECT count(*) FROM csv_upload_stats " +
        "WHERE occurred_at >= TIMESTAMPTZ '$timestamp' " +
        "AND total_rows = 3 AND created_rows = 1 AND rejected_rows = 2"

    $output = Invoke-Compose -Command @(
        'exec', '-T', 'db',
        'psql', '-U', 'urlshortener', '-d', 'urlshortener',
        '-v', 'ON_ERROR_STOP=1', '-At', '-c', $sql
    )

    return [int]$output
}

function Wait-CsvStats {
    param(
        [DateTimeOffset] $StartedAt,
        [int] $Expected
    )

    $deadline = [DateTimeOffset]::UtcNow.AddSeconds(30)
    $count = 0

    while ([DateTimeOffset]::UtcNow -lt $deadline) {
        $count = Get-CsvStatsCount -StartedAt $StartedAt

        if ($count -eq $Expected) {
            Write-Host "PASS analytics persisted $count CSV upload summaries"
            return
        }

        if ($count -gt $Expected) {
            throw "Expected $Expected CSV summaries, found $count"
        }

        Start-Sleep -Milliseconds 250
    }

    throw "Analytics persisted $count of $Expected expected CSV summaries"
}


Push-Location -LiteralPath $workspace

try {
    $null = New-Item -ItemType Directory -Force -Path $artifactDir

    $running = (
        Invoke-Compose -Command @('ps', '--status', 'running', '--services')
    ) -split "`r?`n"

    foreach ($service in @('db', 'redis', 'rabbit', 'app1', 'app2', 'lb')) {
        Assert-Condition ($service -in $running) "$service is not running"
    }

    foreach ($destination in @('app1', 'app2', 'lb')) {
        Test-Readiness -Destination $destination
    }

    Write-Host 'PASS app1, app2 and nginx readiness'

    $startedAt = [DateTimeOffset]::UtcNow

    $target1 = "https://example.com/csv-$runId/app1"
    $created1 = Invoke-CsvUpload -Source 'app1' -Target $target1

    Assert-RedirectFromReplica `
        -Destination 'app2' `
        -Hash $created1.Hash `
        -ExpectedTarget $target1

    $target2 = "https://example.com/csv-$runId/app2"
    $created2 = Invoke-CsvUpload -Source 'app2' -Target $target2

    Assert-RedirectFromReplica `
        -Destination 'app1' `
        -Hash $created2.Hash `
        -ExpectedTarget $target2

    Assert-RedirectFromReplica `
        -Destination 'lb' `
        -Hash $created1.Hash `
        -ExpectedTarget $target1

    Wait-CsvStats -StartedAt $startedAt -Expected 2

    Write-Host ''
    Write-Host 'PASS feature 0005: app1 -> app2, app2 -> app1, nginx and analytics'
    Write-Host "Evidence directory: $artifactDir"
}
finally {
    foreach ($service in @('app1', 'app2')) {
        foreach ($kind in @('input', 'output')) {
            $remotePath = "/tmp/csv-$runId-$service-$kind.csv"

            try {
                Invoke-Compose -Command @(
                    'exec', '-T', $service,
                    'rm', '-f', $remotePath
                ) | Out-Null
            }
            catch {
                Write-Warning "Could not remove $remotePath"
            }
        }
    }

    Pop-Location
}
