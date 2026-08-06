<#
.SYNOPSIS
    Run the four preregistered v2 RAG ablation arms.

.DESCRIPTION
    The script deliberately restarts the backend between arms.  The run's
    retrievalConfigSnapshot is checked after creation, so a misconfigured
    BM25 or reranker arm cannot silently become a degraded experiment.
    Secrets are read from .env.rag-formal.local and are never printed.
#>

[CmdletBinding()]
param(
    [string]$RepoRoot = "",
    [string]$EnvFile = "",
    [string]$DatasetSnapshot = "",
    [string]$SelectionFile = "",
    [string]$RunPrefix = "v2-formal-20260805",
    [int]$WorkerTimeoutSeconds = 14400,
    [ValidateRange(1, 32)]
    [int]$CaseConcurrency = 1,
    [ValidateRange(0, 5)]
    [int]$CaseRetries = 0,
    [double]$CaseRetryDelaySeconds = 2,
    [string]$RagasMetrics = "",
    [string]$RagasJudgeModelOverride = "",
    [ValidateRange(1, 16)]
    [int]$RagasMaxWorkers = 1,
    [ValidateRange(0, 3)]
    [int]$RagasRetries = 0,
    [double]$RagasRetryDelaySeconds = 5,
    [double]$RagasTimeoutSeconds = 120,
    [switch]$DisableRagas,
    [switch]$UseRagasJudgeAsEvaluatedModel,
    [switch]$UseRuntimeAdminToken,
    [switch]$KeepBackend
)

$ErrorActionPreference = "Stop"
$scriptRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
if ([string]::IsNullOrWhiteSpace($RepoRoot)) { $RepoRoot = (Resolve-Path (Join-Path $scriptRoot "..")).Path }
if ([string]::IsNullOrWhiteSpace($EnvFile)) { $EnvFile = Join-Path $scriptRoot ".env.rag-formal.local" }
if ([string]::IsNullOrWhiteSpace($DatasetSnapshot)) { $DatasetSnapshot = Join-Path $scriptRoot "golden-dataset-v2\resolved-dataset-v2.json" }
if ([string]::IsNullOrWhiteSpace($SelectionFile)) { $SelectionFile = Join-Path $scriptRoot "golden-dataset-v2\formal-selection-v2-50.json" }
$script:backendLauncher = $null
$script:backendAppPid = $null
$script:activeBackendUrl = $null
$script:originalBackendUrl = $null
$script:controlBackendUrl = $null

function Import-DotEnv([string]$Path) {
    if (!(Test-Path -LiteralPath $Path)) { throw "Missing env file: $Path" }
    foreach ($line in Get-Content -LiteralPath $Path) {
        $trimmed = $line.Trim()
        if (!$trimmed -or $trimmed.StartsWith("#")) { continue }
        if ($trimmed.StartsWith("export ")) { $trimmed = $trimmed.Substring(7).Trim() }
        if ($trimmed -notmatch '^([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)$') { continue }
        $name = $Matches[1]
        $value = $Matches[2].Trim()
        if (($value.StartsWith('"') -and $value.EndsWith('"')) -or
            ($value.StartsWith("'") -and $value.EndsWith("'"))) {
            $value = $value.Substring(1, $value.Length - 2)
        }
        [Environment]::SetEnvironmentVariable($name, $value, "Process")
    }
}

function Require-Env([string]$Name) {
    $value = [Environment]::GetEnvironmentVariable($Name, "Process")
    if ([string]::IsNullOrWhiteSpace($value)) { throw "Missing required environment variable: $Name" }
}

function Invoke-Api {
    param(
        [ValidateSet("GET", "POST")][string]$Method,
        [string]$Path,
        [object]$Body = $null,
        [hashtable]$Headers = @{}
    )
    $base = $script:controlBackendUrl
    if ([string]::IsNullOrWhiteSpace($base)) { $base = [Environment]::GetEnvironmentVariable("RAG_EVAL_BACKEND_URL", "Process") }
    $base = $base.TrimEnd('/')
    $allHeaders = @{ Authorization = [Environment]::GetEnvironmentVariable("RAG_EVAL_ADMIN_TOKEN", "Process") }
    foreach ($key in $Headers.Keys) { $allHeaders[$key] = $Headers[$key] }
    try {
        if ($null -eq $Body) {
            $response = Invoke-RestMethod -Method $Method -Uri ($base + $Path) -Headers $allHeaders
        } else {
            $json = $Body | ConvertTo-Json -Depth 50 -Compress
            $response = Invoke-RestMethod -Method $Method -Uri ($base + $Path) `
                -Headers $allHeaders -ContentType "application/json" -Body $json
        }
    } catch {
        throw "API $Method $Path failed: $($_.Exception.Message)"
    }
    if ($null -eq $response -or $response.code -ne 1) {
        $message = if ($response) { $response.message } else { "empty response" }
        throw "API $Method $Path returned code=$($response.code): $message"
    }
    return $response.data
}

function Wait-Backend([int]$TimeoutSeconds = 180) {
    $port = ([uri]$script:activeBackendUrl).Port
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        $connection = Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($connection) { return }
        Start-Sleep -Seconds 2
    }
    throw "Backend did not become ready within ${TimeoutSeconds}s"
}

function Stop-Backend {
    if ($script:backendAppPid) {
        $app = Get-Process -Id $script:backendAppPid -ErrorAction SilentlyContinue
        if ($app) { Stop-Process -Id $script:backendAppPid -Force -ErrorAction SilentlyContinue }
    }
    if ($script:backendLauncher) {
        $launcher = Get-Process -Id $script:backendLauncher.Id -ErrorAction SilentlyContinue
        if ($launcher) { Stop-Process -Id $script:backendLauncher.Id -Force -ErrorAction SilentlyContinue }
    }
    $script:backendAppPid = $null
    $script:backendLauncher = $null
}

function Start-Backend([string]$Strategy, [bool]$Rerank, [string]$LogDirectory, [int]$Port = 18080) {
    Stop-Backend
    $script:activeBackendUrl = "http://localhost:$Port"
    $preexisting = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($preexisting) {
        throw "Dedicated backend port $Port is already in use by pid $($preexisting.OwningProcess); refusing to touch it"
    }
    $null = New-Item -ItemType Directory -Force -Path $LogDirectory
    $stdout = Join-Path $LogDirectory "backend.stdout.log"
    $stderr = Join-Path $LogDirectory "backend.stderr.log"
    $runArguments = "--server.port=$Port --rag.hybrid.strategy=$Strategy --rag.elasticsearch.enabled=true --rag.hybrid.vector-max-results=8 --rag.hybrid.bm25-max-results=8 --rag.hybrid.fusion-candidate-max-results=12 --rag.hybrid.final-max-results=5 --rag.reranker.enabled=$($Rerank.ToString().ToLowerInvariant())"
    $args = @(
        "spring-boot:run",
        "-Dspring-boot.run.arguments=`"$runArguments`""
    )
    $script:backendLauncher = Start-Process -FilePath "mvn.cmd" -ArgumentList $args `
        -WorkingDirectory (Join-Path $RepoRoot "backend") -WindowStyle Hidden `
        -RedirectStandardOutput $stdout -RedirectStandardError $stderr -PassThru
    Wait-Backend
    $connection = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($connection) { $script:backendAppPid = $connection.OwningProcess }
}

function Wait-Worker([string]$LogFile) {
    $workerRoot = Join-Path $RepoRoot "rag_eval_worker"
    $python = Join-Path $workerRoot ".venv\Scripts\python.exe"
    if (!(Test-Path -LiteralPath $python)) { throw "Worker Python not found: $python" }
    [Environment]::SetEnvironmentVariable("RAG_EVAL_BACKEND_URL", $script:activeBackendUrl, "Process")
    [Environment]::SetEnvironmentVariable("PYTHONUNBUFFERED", "1", "Process")
    $worker = Start-Process -FilePath $python -ArgumentList @("-m", "rag_eval_worker.worker", "--once") `
        -WorkingDirectory $workerRoot -WindowStyle Hidden -RedirectStandardOutput $LogFile `
        -RedirectStandardError ($LogFile + ".err") -PassThru
    try {
        Wait-Process -Id $worker.Id -Timeout $WorkerTimeoutSeconds -ErrorAction Stop
    } catch {
        Stop-Process -Id $worker.Id -Force -ErrorAction SilentlyContinue
        throw "Worker timed out after ${WorkerTimeoutSeconds}s"
    }
    # Wait-Process can return before the original Process object has refreshed
    # its native exit code. Refresh before treating a completed worker as a
    # failure; otherwise a successful run is reported as "code " (blank).
    $worker.Refresh()
    $exitCode = $worker.ExitCode
    if ($null -ne $exitCode -and -not [string]::IsNullOrWhiteSpace([string]$exitCode) -and [int]$exitCode -ne 0) {
        throw "Worker exited with code $exitCode; see $LogFile"
    }
    # Some Windows Python launchers expose an empty ExitCode even though the
    # child completed. The run-status/result-count checks immediately after
    # this function are authoritative, so let them decide in that case.
}

function Get-Run([long]$RunId, [long]$DatasetId) {
    $page = Invoke-Api -Method POST -Path "/rag-evaluation/runs/page" `
        -Body @{ pageSize = 200; currentPage = 1; datasetId = $DatasetId }
    $run = @($page.results) | Where-Object { [long]$_.id -eq $RunId } | Select-Object -First 1
    if (!$run) { throw "Run $RunId is not visible in the run page" }
    return $run
}

function Save-Json([string]$Path, [object]$Value) {
    $Value | ConvertTo-Json -Depth 100 | Set-Content -LiteralPath $Path -Encoding UTF8
}

function Configure-EvaluatedModelOverride {
    if (!$UseRagasJudgeAsEvaluatedModel) { return }
    foreach ($source in @("RAGAS_JUDGE_BASE_URL", "RAGAS_JUDGE_API_KEY", "RAGAS_JUDGE_MODEL")) {
        Require-Env $source
    }
    # Spring's relaxed environment binding overrides application.yaml only in the
    # isolated child JVM.  The existing control backend on 8080 is untouched.
    [Environment]::SetEnvironmentVariable(
        "LANGCHAIN4J_OPEN_AI_STREAMING_CHAT_MODEL_BASE_URL",
        [Environment]::GetEnvironmentVariable("RAGAS_JUDGE_BASE_URL", "Process"),
        "Process"
    )
    [Environment]::SetEnvironmentVariable(
        "LANGCHAIN4J_OPEN_AI_STREAMING_CHAT_MODEL_API_KEY",
        [Environment]::GetEnvironmentVariable("RAGAS_JUDGE_API_KEY", "Process"),
        "Process"
    )
    [Environment]::SetEnvironmentVariable(
        "LANGCHAIN4J_OPEN_AI_STREAMING_CHAT_MODEL_MODEL_NAME",
        [Environment]::GetEnvironmentVariable("RAGAS_JUDGE_MODEL", "Process"),
        "Process"
    )
    Write-Output "Evaluated model override enabled for isolated backend: RAGAS judge model/config (secret values hidden)"
    # The provider key is shared by answer generation and four RAGAS metric
    # calls.  Keep the aggregate request rate below the provider's 20/3-minute
    # quota.  An explicit env-file value still wins for a higher-quota key.
    if ([string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable("RAGAS_CASE_DELAY_SECONDS", "Process"))) {
        [Environment]::SetEnvironmentVariable("RAGAS_CASE_DELAY_SECONDS", "25", "Process")
    }
}

function Configure-WorkerOverrides {
    [Environment]::SetEnvironmentVariable(
        "RAG_EVAL_CASE_CONCURRENCY",
        [string]$CaseConcurrency,
        "Process"
    )
    [Environment]::SetEnvironmentVariable(
        "RAG_EVAL_CASE_RETRIES",
        [string]$CaseRetries,
        "Process"
    )
    [Environment]::SetEnvironmentVariable(
        "RAG_EVAL_CASE_RETRY_DELAY_SECONDS",
        [string]$CaseRetryDelaySeconds,
        "Process"
    )
    if (-not [string]::IsNullOrWhiteSpace($RagasMetrics)) {
        [Environment]::SetEnvironmentVariable("RAGAS_METRICS", $RagasMetrics, "Process")
    }
    [Environment]::SetEnvironmentVariable("RAGAS_MAX_WORKERS", [string]$RagasMaxWorkers, "Process")
    [Environment]::SetEnvironmentVariable("RAGAS_RETRIES", [string]$RagasRetries, "Process")
    [Environment]::SetEnvironmentVariable("RAGAS_RETRY_DELAY_SECONDS", [string]$RagasRetryDelaySeconds, "Process")
    [Environment]::SetEnvironmentVariable("RAGAS_TIMEOUT_SECONDS", [string]$RagasTimeoutSeconds, "Process")
    if ($DisableRagas) {
        [Environment]::SetEnvironmentVariable("RAG_EVAL_ENABLE_RAGAS", "false", "Process")
        [Environment]::SetEnvironmentVariable("RAGAS_REQUIRED", "false", "Process")
        [Environment]::SetEnvironmentVariable("RAGAS_CASE_DELAY_SECONDS", "0", "Process")
    }
}

try {
    Import-DotEnv $EnvFile
    if ($UseRuntimeAdminToken) {
        $runtimeAdminToken = [Environment]::GetEnvironmentVariable("RAG_EVAL_ADMIN_TOKEN_RUNTIME", "Process")
        if ([string]::IsNullOrWhiteSpace($runtimeAdminToken)) {
            throw "-UseRuntimeAdminToken requires RAG_EVAL_ADMIN_TOKEN_RUNTIME in the process environment"
        }
        [Environment]::SetEnvironmentVariable("RAG_EVAL_ADMIN_TOKEN", $runtimeAdminToken, "Process")
    }
    if (-not [string]::IsNullOrWhiteSpace($RagasJudgeModelOverride)) {
        [Environment]::SetEnvironmentVariable("RAGAS_JUDGE_MODEL", $RagasJudgeModelOverride, "Process")
    }
    if ($DisableRagas -and $UseRagasJudgeAsEvaluatedModel) {
        throw "-DisableRagas and -UseRagasJudgeAsEvaluatedModel cannot be used together"
    }
    $script:originalBackendUrl = [Environment]::GetEnvironmentVariable("RAG_EVAL_BACKEND_URL", "Process")
    $script:controlBackendUrl = $script:originalBackendUrl
    foreach ($name in @(
        "RAG_EVAL_BACKEND_URL", "RAG_EVAL_ADMIN_TOKEN", "RAG_EVAL_WORKER_TOKEN",
        "RAG_EVAL_ENABLE_RAGAS", "RAGAS_REQUIRED", "RAGAS_JUDGE_BASE_URL",
        "RAGAS_JUDGE_API_KEY", "RAGAS_JUDGE_MODEL", "RAGAS_EMBEDDING_BASE_URL",
        "RAGAS_EMBEDDING_API_KEY", "RAGAS_EMBEDDING_MODEL"
    )) { Require-Env $name }
    Configure-EvaluatedModelOverride
    Configure-WorkerOverrides
    if (!(Test-Path -LiteralPath $DatasetSnapshot)) { throw "Missing dataset snapshot: $DatasetSnapshot" }
    if (!(Test-Path -LiteralPath $SelectionFile)) { throw "Missing formal selection file: $SelectionFile" }
    $snapshot = Get-Content -LiteralPath $DatasetSnapshot -Raw -Encoding UTF8 | ConvertFrom-Json
    $selection = Get-Content -LiteralPath $SelectionFile -Raw -Encoding UTF8 | ConvertFrom-Json
    $datasetId = [long]$snapshot.datasetId
    if ($datasetId -le 0 -or [int]$snapshot.caseCount -ne 120) { throw "Dataset snapshot is not the expected v2 120-case snapshot" }
    $selectedGoldIds = @($selection.selectedGoldIds | ForEach-Object { [string]$_ })
    $snapshotGoldIds = @($snapshot.cases | ForEach-Object { [string]$_.goldId })
    $missingSelected = @($selectedGoldIds | Where-Object { $_ -notin $snapshotGoldIds })
    $uniqueSelectedIds = @($selectedGoldIds | Sort-Object -Unique)
    if ([int]$selection.activeCaseCount -ne $selectedGoldIds.Count -or
        $selectedGoldIds.Count -eq 0 -or
        $uniqueSelectedIds.Count -ne $selectedGoldIds.Count -or
        $missingSelected.Count -gt 0) {
        throw "Selection activeCaseCount, IDs and v2 snapshot membership do not agree"
    }
    $expectedCaseCount = $selectedGoldIds.Count
    $null = & python (Join-Path $PSScriptRoot "golden-dataset-v2\dataset_tool.py") validate

    $rootOutput = Join-Path $PSScriptRoot ("results\" + $RunPrefix)
    $null = New-Item -ItemType Directory -Force -Path $rootOutput
    Save-Json (Join-Path $rootOutput "selection.json") $selection
    Save-Json (Join-Path $rootOutput "experiment-config.json") @{
        runPrefix = $RunPrefix
        selectedCaseCount = $expectedCaseCount
        ragasEnabled = -not $DisableRagas
        caseConcurrency = $CaseConcurrency
        caseRetries = $CaseRetries
        caseRetryDelaySeconds = $CaseRetryDelaySeconds
        ragasMaxWorkers = $RagasMaxWorkers
        ragasRetries = $RagasRetries
        ragasRetryDelaySeconds = $RagasRetryDelaySeconds
        ragasTimeoutSeconds = $RagasTimeoutSeconds
        ragasJudgeModel = [Environment]::GetEnvironmentVariable("RAGAS_JUDGE_MODEL", "Process")
        ragasMetrics = if ([string]::IsNullOrWhiteSpace($RagasMetrics)) {
            [Environment]::GetEnvironmentVariable("RAGAS_METRICS", "Process")
        } else { $RagasMetrics }
        createdAt = (Get-Date).ToString("o")
    }
    $modelId = [Environment]::GetEnvironmentVariable("RAG_EVAL_MODEL_ID", "Process")
    if ([string]::IsNullOrWhiteSpace($modelId)) { $modelId = "default" }
    $strategies = @(
        @{ Name = "VECTOR_ONLY"; Rerank = $false },
        @{ Name = "BM25_ONLY"; Rerank = $false },
        @{ Name = "HYBRID_RRF"; Rerank = $false },
        @{ Name = "HYBRID_RERANK"; Rerank = $true }
    )
    $runRecords = @()
    $promptSnapshot = $null
    $baselineRunId = $null

    foreach ($arm in $strategies) {
        $strategy = $arm.Name
        $armDir = Join-Path $rootOutput $strategy
        Start-Backend -Strategy $strategy -Rerank ([bool]$arm.Rerank) -LogDirectory $armDir
        $body = @{
            datasetId = $datasetId
            name = "$RunPrefix-$($strategy.ToLowerInvariant())"
            modelId = $modelId
            promptSnapshot = if ($null -eq $promptSnapshot) { "" } else { $promptSnapshot }
            baselineRunId = $baselineRunId
        }
        $created = Invoke-Api -Method POST -Path "/rag-evaluation/runs" -Body $body
        $runId = [long]$created.id
        if ($null -eq $promptSnapshot) { $promptSnapshot = [string]$created.promptSnapshot }
        if ([string]::IsNullOrWhiteSpace($promptSnapshot)) { throw "Run $runId did not freeze a prompt" }
        Save-Json (Join-Path $armDir "run-created.json") $created
        Wait-Worker (Join-Path $armDir "worker.log")
        $finished = Get-Run -RunId $runId -DatasetId $datasetId
        $retrieval = ([string]$finished.retrievalConfigSnapshot) | ConvertFrom-Json
        if ([string]$retrieval.strategy -ne $strategy) { throw "Run $runId snapshot strategy mismatch" }
        if ($strategy -in @("BM25_ONLY", "HYBRID_RRF", "HYBRID_RERANK") -and -not [bool]$retrieval.bm25Active) {
            throw "Run $runId requested BM25 but server snapshot says bm25Active=false"
        }
        if ($strategy -eq "HYBRID_RERANK" -and -not [bool]$retrieval.rerankerActive) {
            throw "Run $runId requested rerank but server snapshot says rerankerActive=false"
        }
        Save-Json (Join-Path $armDir "run-finished.json") $finished
        $results = Invoke-Api -Method POST -Path "/rag-evaluation/results/page" `
            -Body @{ pageSize = 500; currentPage = 1; runId = $runId }
        Save-Json (Join-Path $armDir "results.json") $results
        if ([string]$finished.status -ne "COMPLETED") { throw "Run $runId ended with status $($finished.status)" }
        $caseResults = @($results.results)
        if ($caseResults.Count -ne $expectedCaseCount) {
            throw "Run $runId returned $($caseResults.Count) results; expected $expectedCaseCount enabled cases"
        }
        $invalidCases = @($caseResults | Where-Object { -not [string]::IsNullOrWhiteSpace([string]$_.errorMessage) })
        if ($invalidCases.Count -gt 0) {
            throw "Run $runId contains $($invalidCases.Count) case errors; formal result is invalid. See results.json"
        }
        if ([Environment]::GetEnvironmentVariable("RAG_EVAL_ENABLE_RAGAS", "Process").ToLowerInvariant() -in @("1", "true", "yes", "on")) {
            foreach ($caseResult in $caseResults) {
                $metric = ([string]$caseResult.metrics) | ConvertFrom-Json
                $expectedRoute = [string]$caseResult.evalCase.expectedRoute
                if ($null -eq $metric.answer_correctness) {
                    throw "Run $runId case $($caseResult.caseId) is missing RAGAS answer_correctness"
                }
                if ($expectedRoute -eq "LOCAL_KB" -and ($null -eq $metric.faithfulness -or $null -eq $metric.ragas_context_recall)) {
                    throw "Run $runId case $($caseResult.caseId) is missing required RAGAS context metrics"
                }
            }
        }
        if ($null -eq $baselineRunId) { $baselineRunId = $runId }
        $runRecords += $finished
    }

    foreach ($candidate in $runRecords | Where-Object { [long]$_.id -ne $baselineRunId }) {
        $comparison = Invoke-Api -Method GET -Path "/rag-evaluation/runs/compare?baselineRunId=$baselineRunId&candidateRunId=$([long]$candidate.id)"
        Save-Json (Join-Path $rootOutput ("compare-vector-vs-" + ([string]$candidate.name).Split('-')[-1] + ".json")) $comparison
    }
    Save-Json (Join-Path $rootOutput "runs.json") $runRecords
    Write-Output "Formal RAG experiment completed: $rootOutput"
} finally {
    if (!$KeepBackend) { Stop-Backend }
}
