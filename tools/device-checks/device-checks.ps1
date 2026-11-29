[CmdletBinding()]
param(
    [string[]]$Check = @('All'),
    [string]$Case,
    [string]$BuildCommit,
    [string]$EvidenceRoot = (Join-Path $env:USERPROFILE 'AruCoGate-Test-Evidence'),
    [string]$Session = 'tc-p8a-05',
    [string]$Adb,
    [string]$Serial,
    [string]$Python
)

$ErrorActionPreference = 'Stop'
# powershell.exe -File passes 'A,B' as one string, so split on commas here
$Check = @($Check | ForEach-Object { $_ -split '[,;\s]+' } | Where-Object { $_ })
$valid = @('All', 'Preflight', 'TcInt07A', 'TcInt07B', 'TcInt07D', 'P8A03', 'P8A04', 'P8A05', 'Permission')
foreach ($c in $Check) { if ($valid -notcontains $c) { throw "Unknown check '$c'. Valid: $($valid -join ', ')" } }
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path

if (-not $Adb) {
    $cmd = Get-Command adb.exe -ErrorAction SilentlyContinue
    if ($cmd) { $Adb = $cmd.Source } else {
        foreach ($sdk in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, (Join-Path $env:LOCALAPPDATA 'Android\Sdk'))) {
            if ($sdk -and (Test-Path (Join-Path $sdk 'platform-tools\adb.exe'))) { $Adb = Join-Path $sdk 'platform-tools\adb.exe'; break }
        }
    }
}
if (-not $Adb) { throw 'Supply -Adb with the full adb.exe path.' }
if (-not $Serial) {
    $lines = @(& $Adb devices -l | Select-String '^(?<serial>\S+)\s+device\s+.*\bmodel:SM_G991U\b')
    if ($lines.Count -ne 1) { throw 'Connect and authorize exactly one Samsung SM-G991U, or pass -Serial.' }
    $Serial = $lines[0].Matches[0].Groups['serial'].Value
}
if (-not $Python) {
    $candidates = @(Get-Command python.exe -All -ErrorAction SilentlyContinue |
        Where-Object Source -NotMatch '\\Microsoft\\WindowsApps\\' | ForEach-Object Source)
    $home2 = Join-Path $env:LOCALAPPDATA 'Python'
    if (Test-Path $home2) {
        $candidates += @(Get-ChildItem $home2 -Directory -Filter 'pythoncore-*' | Sort-Object Name -Descending |
            ForEach-Object { Join-Path $_.FullName 'python.exe' })
    }
    $Python = $candidates | Where-Object { Test-Path -LiteralPath $_ -PathType Leaf } | Select-Object -First 1
}
if (-not $Python) { throw 'Supply -Python with the full path to a Python 3.9+ executable.' }
if (-not $BuildCommit) { $BuildCommit = '338d255' }  # the commit the installed debug APK was built from; pass another after rebuilding

$map = @{ Preflight = 'preflight'; TcInt07A = 'tcint07-a'; TcInt07B = 'tcint07-b'; TcInt07D = 'tcint07-d';
          P8A03 = 'p8a03'; P8A04 = 'p8a04'; Permission = 'permission' }
# Permission revokes the camera, so it runs last but one; TC-INT-07 D reads the process watches of the earlier checks.
$order = @('Preflight', 'TcInt07A', 'TcInt07B', 'P8A03', 'P8A04', 'P8A05', 'Permission', 'TcInt07D')
if ($Check -contains 'All') { $Check = $order } else { $Check = $order | Where-Object { $Check -contains $_ } }

function Invoke-Device([string[]]$names) {
    $a = @('-B', (Join-Path $PSScriptRoot 'device_checks.py')) + $names +
        @('--adb', $Adb, '--serial', $Serial, '--evidence-root', $EvidenceRoot, '--session', $Session)
    if ($Case) { $a += @('--case', $Case) }
    & $Python @a
    if ($LASTEXITCODE -ne 0) { Write-Warning "Check(s) $($names -join ', ') reported a FAIL. Continuing; see result.md in the run folder." }
}

foreach ($item in $Check) {
    if ($item -eq 'P8A05') {
        Write-Host "`n=== P8A05 (TC-P8A-05) ==="
        Write-Host 'Part 1 (this script): cover one input wire, photograph, press Reject (Retake). Part 2 (the collector): remove the paper, photograph again;'
        Write-Host 'the collector compares that photo with the reference. Follow the collector prompts as in the engineering run.'
        Invoke-Device @('p8a05-faulty')
        $caseId = if ($Case) { $Case } else { 'C08' }
        & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $repo 'tools\physical-recognition\collect.ps1') `
            -Mode physical -Session $Session -BuildCommit $BuildCommit -Case $caseId -EvidenceRoot $EvidenceRoot -Adb $Adb -Serial $Serial -Python $Python
        Invoke-Device @('p8a05-after')
    } else {
        Invoke-Device @($map[$item])
    }
}
Write-Host "`nDone. Results: $EvidenceRoot\device-checks\*\result.md. Next: run export-evidence.ps1 (see tools/device-checks/README.md)."
