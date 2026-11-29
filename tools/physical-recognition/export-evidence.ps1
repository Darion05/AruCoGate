[CmdletBinding()]
param(
    [string]$EvidenceRoot = (Join-Path $env:USERPROFILE 'AruCoGate-Test-Evidence'),
    [string]$Out,
    [string]$RepoRoot,
    [string[]]$G6,
    [string[]]$G6Search,
    [switch]$PullFromDevice,
    [switch]$StageInRepo,
    [string]$Python,
    [string]$Adb,
    [string]$Serial
)

$ErrorActionPreference = 'Stop'
# defaults that use $PSScriptRoot are set here: it can be empty inside param() in Windows PowerShell 5.1
if (-not $RepoRoot) { $RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path }
if (-not $Out) { $Out = Join-Path $EvidenceRoot ("export\evidence-package-{0:yyyyMMddTHHmmss}" -f (Get-Date)) }
if (-not $Python) {
    $candidates = @(Get-Command python.exe -All -ErrorAction SilentlyContinue |
        Where-Object Source -NotMatch '\\Microsoft\\WindowsApps\\' | ForEach-Object Source)
    $pythonHome = Join-Path $env:LOCALAPPDATA 'Python'
    if (Test-Path -LiteralPath $pythonHome -PathType Container) {
        $candidates += @(Get-ChildItem -LiteralPath $pythonHome -Directory -Filter 'pythoncore-*' |
            Sort-Object Name -Descending | ForEach-Object { Join-Path $_.FullName 'python.exe' })
    }
    $Python = $candidates | Where-Object { Test-Path -LiteralPath $_ -PathType Leaf } | Select-Object -First 1
}
if (-not $Python) { throw 'Supply -Python with the full path to a Python 3.9+ executable.' }

$arguments = @('-B', (Join-Path $PSScriptRoot 'export_evidence.py'),
    '--evidence-root', $EvidenceRoot, '--out', $Out, '--repo', $RepoRoot)
if ($G6) { $arguments += @('--g6') + $G6 }
if ($G6Search) { $arguments += @('--g6-search') + $G6Search }
if ($PullFromDevice) {
    if (-not $Adb) {
        $cmd = Get-Command adb.exe -ErrorAction SilentlyContinue
        if ($cmd) { $Adb = $cmd.Source } else { throw 'Supply -Adb with the full adb.exe path.' }
    }
    $arguments += @('--adb', $Adb)
    if ($Serial) { $arguments += @('--serial', $Serial) }
}
& $Python @arguments
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

if ($StageInRepo) {
    $name = '{0:yyyy-MM-dd}_device_printed-board_evidence' -f (Get-Date)
    $target = Join-Path $RepoRoot "docs\testing\verification-records\$name"
    if (Test-Path -LiteralPath $target) { throw "$target already exists. Evidence is not overwritten." }
    Copy-Item -LiteralPath $Out -Destination $target -Recurse
    Write-Host "Copied into the repository: $target"
    Write-Host 'Next, from the repository folder (the branch name is yours to choose):'
    Write-Host "  git switch -c evidence/printed-board"
    Write-Host "  git add `"$target`""
    Write-Host "  git commit -m `"Add printed-board verification evidence (text only)`""
    Write-Host "  git push -u origin evidence/printed-board"
    Write-Host 'Then tell Claude the branch name and the folder name above.'
} else {
    Write-Host "Review $Out\INDEX.md, then re-run with -StageInRepo (or copy the folder in yourself)."
}
