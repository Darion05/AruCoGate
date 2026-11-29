[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('physical', 'pilot', 'engineering', 'formal')][string]$Mode,
    [Parameter(Mandatory)][string]$Session,
    [Parameter(Mandatory)][ValidatePattern('^[a-fA-F0-9]{7,40}$')][string]$BuildCommit,
    [string]$EvidenceRoot = (Join-Path $env:USERPROFILE 'AruCoGate-Test-Evidence'),
    [string]$References,
    [string]$FormalApproval,
    [string]$EngineeringEndorsement,
    [switch]$ReusePrintedPilot,
    [switch]$WatchDebug,
    [string[]]$Case,
    [string]$Serial,
    [string]$Adb,
    [string]$Python
)

$ErrorActionPreference = 'Stop'
if (-not $Adb) {
    $adbCommand = Get-Command adb.exe -ErrorAction SilentlyContinue
    if ($adbCommand) {
        $Adb = $adbCommand.Source
    } else {
        $sdkRoots = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, (Join-Path $env:LOCALAPPDATA 'Android\Sdk'))
        foreach ($sdkRoot in $sdkRoots) {
            if ($sdkRoot) {
                $candidate = Join-Path $sdkRoot 'platform-tools\adb.exe'
                if (Test-Path -LiteralPath $candidate -PathType Leaf) {
                    $Adb = $candidate
                    break
                }
            }
        }
    }
}
if (-not $Adb) { throw 'Android SDK ADB is missing. Supply -Adb with the full adb.exe path.' }

if (-not $Serial) {
    $devices = & $Adb devices -l
    if ($LASTEXITCODE -ne 0) { throw 'ADB could not list connected devices.' }
    $deviceLines = @($devices | Select-String '^(?<serial>\S+)\s+device\s+.*\bmodel:SM_G991U\b')
    if ($deviceLines.Count -ne 1) {
        throw 'Connect and authorize exactly one Samsung SM-G991U, or select its ADB serial with -Serial.'
    }
    $Serial = $deviceLines[0].Matches[0].Groups['serial'].Value
}

if (-not $Python) {
    $candidates = @(Get-Command python.exe -All -ErrorAction SilentlyContinue |
        Where-Object Source -NotMatch '\\Microsoft\\WindowsApps\\' |
        ForEach-Object Source)
    $pythonHome = Join-Path $env:LOCALAPPDATA 'Python'
    if (Test-Path -LiteralPath $pythonHome -PathType Container) {
        $candidates += @(Get-ChildItem -LiteralPath $pythonHome -Directory -Filter 'pythoncore-*' |
            Sort-Object Name -Descending |
            ForEach-Object { Join-Path $_.FullName 'python.exe' })
    }
    $Python = $candidates | Where-Object { Test-Path -LiteralPath $_ -PathType Leaf } | Select-Object -First 1
}
if (-not $Python) { throw 'Supply -Python with the full path to a Python 3.9+ executable.' }
& $Python -B -c 'import sys; sys.exit(sys.version_info < (3, 9))'
if ($LASTEXITCODE -ne 0) { throw 'Python 3.9 or later is required.' }

$arguments = @(
    '-B', (Join-Path $PSScriptRoot 'session.py'),
    '--mode', $Mode, '--session', $Session, '--build-commit', $BuildCommit,
    '--evidence-root', $EvidenceRoot, '--adb', $Adb, '--serial', $Serial
)
if ($References) { $arguments += @('--references', $References) }
if ($FormalApproval) { $arguments += @('--formal-approval', $FormalApproval) }
if ($EngineeringEndorsement) { $arguments += @('--engineering-endorsement', $EngineeringEndorsement) }
if ($ReusePrintedPilot) { $arguments += '--reuse-printed-pilot' }
if ($WatchDebug) { $arguments += '--watch-debug' }
foreach ($caseId in $Case) { $arguments += @('--case', $caseId) }
& $Python @arguments
exit $LASTEXITCODE
