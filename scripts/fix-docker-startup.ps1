<#
.SYNOPSIS
  Fixes Docker Desktop on Windows when it will not start and shows
  "An unexpected error occurred ... The file cannot be accessed by the system."

.DESCRIPTION
  Symptom: Docker Desktop opens a red error box whose text ends with something like

      ... listening on unix://C:/Users/<you>/AppData/Local/Docker/run/dockerInference: remove ...:
      The file cannot be accessed by the system.

  Cause: when Docker Desktop is stopped abruptly (power cut, forced shutdown, crash) it leaves behind
  small "socket" files. On some Windows builds those files can no longer be deleted - not by Docker,
  not by Explorer, not by `del` - so every later start fails when Docker tries to remove them.

  Fix: Windows cannot delete the files, but it CAN rename the folder that contains them. This script
  stops Docker Desktop, renames the affected folders to "<name>.stale-<time>" (nothing is deleted, so it
  is fully reversible) and creates fresh empty ones. Docker Desktop recreates its sockets there on start.

  It does not touch your containers, images or volumes: those live in a different place.
  Do NOT click "Reset to factory defaults" in the error box - that WOULD delete all your Docker data.

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File scripts\fix-docker-startup.ps1

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File scripts\fix-docker-startup.ps1 -StartDocker
#>
[CmdletBinding(SupportsShouldProcess)]
param(
    # Start Docker Desktop again when the cleanup is done.
    [switch]$StartDocker
)

$ErrorActionPreference = 'Stop'

# Where Docker Desktop keeps its sockets.
$folders = @(
    (Join-Path $env:LOCALAPPDATA 'Docker\run'),
    (Join-Path $env:LOCALAPPDATA 'docker-secrets-engine')
)

function Test-HasStaleSocket([string]$folder) {
    if (-not (Test-Path -LiteralPath $folder)) { return $false }
    $found = Get-ChildItem -LiteralPath $folder -Force -ErrorAction SilentlyContinue |
        Where-Object { -not $_.PSIsContainer -and ($_.Attributes -band [IO.FileAttributes]::ReparsePoint) }
    return [bool]$found
}

Write-Host "Stopping Docker Desktop (if it is running)..."
Get-Process | Where-Object { $_.ProcessName -match '^(Docker Desktop|com\.docker\.[a-z]+|docker-desktop|docker-secrets-engine)$' } |
    ForEach-Object {
        if ($PSCmdlet.ShouldProcess($_.ProcessName, 'Stop-Process')) {
            Stop-Process -Id $_.Id -Force -ErrorAction SilentlyContinue
        }
    }
Start-Sleep -Seconds 2

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$fixed = 0
foreach ($folder in $folders) {
    if (-not (Test-HasStaleSocket $folder)) {
        Write-Host "  ok       $folder  (no stale socket files)"
        continue
    }
    $leaf = Split-Path $folder -Leaf
    $newName = "$leaf.stale-$stamp"
    if ($PSCmdlet.ShouldProcess($folder, "rename to $newName and recreate")) {
        Rename-Item -LiteralPath $folder -NewName $newName
        New-Item -ItemType Directory -Path $folder | Out-Null
        Write-Host "  fixed    $folder  (old one kept as $newName)"
        $fixed++
    }
}

if ($fixed -eq 0) {
    Write-Host "Nothing needed fixing. If Docker still does not start, restart Windows and try again."
} else {
    Write-Host "Done. $fixed folder(s) were moved aside; the '.stale-*' copies can be deleted later."
}

if ($StartDocker) {
    $exe = Join-Path $env:ProgramFiles 'Docker\Docker\Docker Desktop.exe'
    if (Test-Path $exe) {
        Write-Host "Starting Docker Desktop..."
        Start-Process $exe
    } else {
        Write-Warning "Docker Desktop.exe was not found at $exe"
    }
} else {
    Write-Host "Now start Docker Desktop from the Start menu."
}

Write-Host ""
Write-Host "Tip: quit Docker Desktop from its tray icon (right-click -> Quit) before shutting Windows down;"
Write-Host "an abrupt stop is what leaves the files behind."
