[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$Group,
    [Parameter(Mandatory = $true)][string]$CorpusManifest,
    [Parameter(Mandatory = $true)][long]$KnowledgeBaseId,
    [string]$Matrix = "benchmark/ingestion/experiment-matrix.yaml",
    [string]$OutputRoot = "benchmark/results",
    [string]$BaseUrl = "http://localhost:8080",
    [int]$Port = 8080,
    [switch]$Rerun,
    [switch]$CalibrateOnWarmup,
    [string]$RealProvider,
    [string]$RealModel
)

$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "../..")).Path
$backend = Join-Path $repo "backend"
$matrixPath = if ([System.IO.Path]::IsPathRooted($Matrix)) { $Matrix } else { Join-Path $repo $Matrix }
$corpusManifestPath = if ([System.IO.Path]::IsPathRooted($CorpusManifest)) { $CorpusManifest } else { Join-Path $repo $CorpusManifest }
$suiteName = "ingestion-{0:yyyyMMdd}" -f (Get-Date)
$resolvedOutput = [System.IO.Path]::GetFullPath((Join-Path $repo $OutputRoot))
$suiteOutput = Join-Path $resolvedOutput $suiteName
$groupOutput = Join-Path $suiteOutput $Group
New-Item -ItemType Directory -Force -Path $groupOutput | Out-Null
$backendLog = Join-Path $groupOutput "backend.log"
$uploadDir = Join-Path $groupOutput "uploads"
New-Item -ItemType Directory -Force -Path $uploadDir | Out-Null
$startupOut = Join-Path $groupOutput "startup.stdout.log"
$startupErr = Join-Path $groupOutput "startup.stderr.log"

$savedPythonPath = [Environment]::GetEnvironmentVariable("PYTHONPATH", "Process")
[Environment]::SetEnvironmentVariable("PYTHONPATH", (($repo, $savedPythonPath | Where-Object { $_ }) -join ";"), "Process")
$environmentJson = & python -m benchmark.ingestion.matrix --matrix $matrixPath --group $Group --environment
if ($LASTEXITCODE -ne 0) { throw "Matrix validation failed for group $Group" }
$groupEnvironment = $environmentJson | ConvertFrom-Json -AsHashtable
if ($RealProvider) { $groupEnvironment["BENCHMARK_REAL_EMBEDDING_PROVIDER"] = $RealProvider }
if ($RealModel) { $groupEnvironment["BENCHMARK_REAL_EMBEDDING_MODEL"] = $RealModel }
$groupEnvironment["BENCHMARK_LOG_FILE"] = $backendLog
$groupEnvironment["BENCHMARK_UPLOAD_LOCATION"] = $uploadDir + [System.IO.Path]::DirectorySeparatorChar

$savedEnvironment = @{}
foreach ($entry in $groupEnvironment.GetEnumerator()) {
    $savedEnvironment[$entry.Key] = [Environment]::GetEnvironmentVariable($entry.Key, "Process")
    [Environment]::SetEnvironmentVariable($entry.Key, [string]$entry.Value, "Process")
}

function Test-DescendantProcess {
    param([int]$CandidateId, [int]$AncestorId)
    $current = $CandidateId
    for ($depth = 0; $depth -lt 12 -and $current -gt 0; $depth++) {
        if ($current -eq $AncestorId) { return $true }
        $processInfo = Get-CimInstance Win32_Process -Filter "ProcessId=$current" -ErrorAction SilentlyContinue
        if (-not $processInfo) { return $false }
        $current = [int]$processInfo.ParentProcessId
    }
    return $false
}

function Wait-OwnedBackend {
    param([int]$LauncherPid, [int]$ListenPort, [int]$TimeoutSeconds = 180)
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        $listeners = @(Get-NetTCPConnection -State Listen -LocalPort $ListenPort -ErrorAction SilentlyContinue)
        foreach ($listener in $listeners) {
            $candidate = [int]$listener.OwningProcess
            if (Test-DescendantProcess -CandidateId $candidate -AncestorId $LauncherPid) {
                return $candidate
            }
        }
        Start-Sleep -Milliseconds 500
    }
    throw "Backend did not become ready on port $ListenPort within $TimeoutSeconds seconds"
}

$launcher = $null
$backendPid = $null
try {
    $launcher = Start-Process -FilePath "mvn.cmd" -ArgumentList @("spring-boot:run") `
        -WorkingDirectory $backend -RedirectStandardOutput $startupOut -RedirectStandardError $startupErr `
        -WindowStyle Hidden -PassThru
    $backendPid = Wait-OwnedBackend -LauncherPid $launcher.Id -ListenPort $Port

    $runnerArguments = @(
        "-m", "benchmark.ingestion.runner", "--matrix", $matrixPath, "--group", $Group,
        "--corpus-manifest", $corpusManifestPath, "--output-root", $groupOutput,
        "--knowledge-base-id", [string]$KnowledgeBaseId, "--base-url", $BaseUrl,
        "--repo", $repo, "--backend-pid", [string]$backendPid, "--backend-log", $backendLog
    )
    if ($Rerun) { $runnerArguments += "--rerun" }
    if ($CalibrateOnWarmup) { $runnerArguments += "--calibrate-on-warmup" }
    & python @runnerArguments
    if ($LASTEXITCODE -ne 0) { throw "Ingestion runner failed with exit code $LASTEXITCODE" }
}
finally {
    # Only IDs proven to belong to this invocation are touched. No process-name or port-wide kill is allowed.
    if ($backendPid -and (Get-Process -Id $backendPid -ErrorAction SilentlyContinue)) {
        Stop-Process -Id $backendPid -Force -ErrorAction SilentlyContinue
    }
    if ($launcher -and -not $launcher.HasExited -and $launcher.Id -ne $backendPid) {
        Stop-Process -Id $launcher.Id -Force -ErrorAction SilentlyContinue
    }
    foreach ($entry in $savedEnvironment.GetEnumerator()) {
        [Environment]::SetEnvironmentVariable($entry.Key, $entry.Value, "Process")
    }
    [Environment]::SetEnvironmentVariable("PYTHONPATH", $savedPythonPath, "Process")
}
