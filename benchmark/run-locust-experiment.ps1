[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)] [string]$RunId,
    [Parameter(Mandatory = $true)] [string]$LocustFiles,
    [string]$BaseUrl = "http://localhost:8081",
    [string]$Scenario = "locust",
    [string]$Stages = "",
    [int]$Users = 5,
    [int]$SpawnRate = 5,
    [string]$Duration = "30s",
    [string]$ModelId = "default",
    [int]$ResourceDurationSeconds = 45,
    [string]$Username = "admin",
    [string]$Password = "123",
    [string]$OutputRoot = "benchmark/results/conversation-fault-ticket-20260805",
    [switch]$AllowLocustFailures
)

$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$outputRootPath = Join-Path $repo $OutputRoot
New-Item -ItemType Directory -Force -Path $outputRootPath | Out-Null
$output = Join-Path $outputRootPath $RunId
New-Item -ItemType Directory -Force -Path $output | Out-Null
$baseUri = [Uri]$BaseUrl

function Invoke-Python {
    param([Parameter(Mandatory = $true)] [string[]]$Arguments)
    & python @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "python command failed with exit code ${LASTEXITCODE}: $($Arguments -join ' ')"
    }
}

$manifestArguments = @(
    "-m", "benchmark.tools.experiment_manifest", "--repo", $repo,
    "--output", (Join-Path $output "manifest.json"),
    "-p", "experimentId=$RunId", "-p", "scenario=$Scenario",
    "-p", "locustFiles=$LocustFiles", "-p", "model=$ModelId",
    "-p", "duration=$Duration", "-p", "users=$Users"
)
if ($Stages) {
    $manifestArguments += @("-p", "loadStages=$Stages")
}
Invoke-Python $manifestArguments

$loginBody = @{ username = $Username; password = $Password } | ConvertTo-Json
$login = Invoke-RestMethod -Uri "$BaseUrl/user/login" -Method Post `
    -ContentType "application/json" -Body $loginBody -TimeoutSec 10
if ($login.code -ne 1 -or -not $login.data.token) {
    throw "benchmark login failed: Result.code=$($login.code)"
}

$env:BENCHMARK_BASE_URL = $BaseUrl
$env:BENCHMARK_EXPERIMENT_ID = $RunId
$env:BENCHMARK_ADMIN_TOKEN = $login.data.token
$env:BENCHMARK_USERNAME = $Username
$env:BENCHMARK_PASSWORD = $Password
$env:BENCHMARK_ADMIN_USERNAME = $Username
$env:BENCHMARK_ADMIN_PASSWORD = $Password
$env:BENCHMARK_CHAT_MODEL_ID = $ModelId
$env:BENCHMARK_FAULT_MODEL_ID = $ModelId
$env:BENCHMARK_OUTPUT_DIR = $output
$env:BENCHMARK_READ_TIMEOUT_SECONDS = "20"
if ($Stages) {
    $env:BENCHMARK_LOAD_STAGES = $Stages
    $env:BENCHMARK_LOAD_SPAWN_RATE = [string]$SpawnRate
}

$resourceArguments = @(
    "-m", "benchmark.tools.resource_sampler", "--port", [string]$baseUri.Port,
    "--interval", "1", "--duration", [string]$ResourceDurationSeconds,
    "--output", (Join-Path $output "resources.csv"),
    "--resilience-url", "$BaseUrl/benchmark/resilience/models",
    "--resilience-output", (Join-Path $output "resilience.jsonl")
)
$resource = Start-Process -FilePath "python" -ArgumentList $resourceArguments `
    -WorkingDirectory $repo -RedirectStandardOutput (Join-Path $output "sampler.stdout.log") `
    -RedirectStandardError (Join-Path $output "sampler.stderr.log") -PassThru -WindowStyle Hidden

$locustArguments = @(
    "-m", "locust", "-f", $LocustFiles, "--host", $BaseUrl, "--headless",
    "--csv", (Join-Path $output $RunId), "--html", (Join-Path $output "$RunId.html")
)
if ($Stages) {
    # step_shape.py owns the stage schedule; a fixed -u/-t would conflict with it.
    $locustArguments += @("--spawn-rate", [string]$SpawnRate)
} else {
    $locustArguments += @("-u", [string]$Users, "-r", [string]$SpawnRate, "-t", $Duration)
}
& python @locustArguments
$locustExit = $LASTEXITCODE

try {
    Wait-Process -Id $resource.Id -Timeout ([Math]::Max(10, $ResourceDurationSeconds + 5)) -ErrorAction SilentlyContinue
} finally {
    if (-not $resource.HasExited) {
        $resource.CloseMainWindow()
    }
}

if ($locustExit -ne 0 -and -not $AllowLocustFailures) {
    throw "locust failed with exit code $locustExit"
}
if ($locustExit -ne 0) {
    Write-Warning "locust exited with $locustExit; retaining expected business-conflict artifacts"
}
Write-Output "run=$RunId output=$output"
