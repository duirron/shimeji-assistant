# Installs a new version of Shimeji-ee (started by Updater.java): waits for it to close,
# copies the files, opens it again and, if the new version does not open, puts the old one back.
param([int]$AizenPid, [string]$From, [string]$To, [string]$Settings, [string]$Build)
$ErrorActionPreference = 'Stop'
$marker = Join-Path $Settings 'atualizacao-nova'
$backup = Join-Path $Settings 'atualizacao\anterior'
$program = Join-Path $To 'Shimeji-ee.exe'

function Copy-Files($source, $target) {
    # The settings of this computer stay as they are
    robocopy $source $target /E /NFL /NDL /NJH /NP /R:10 /W:1 /XF settings.properties servidor.properties *.log *.lck
    if ($LASTEXITCODE -ge 8) { throw "robocopy: $LASTEXITCODE" }
}
function Test-Aizen {
    [bool](Get-CimInstance Win32_Process -Filter "Name='javaw.exe' OR Name='java.exe'" |
        Where-Object { $_.CommandLine -like "*$To\Shimeji-ee.jar*" })
}
function Stop-Aizen {
    Get-CimInstance Win32_Process -Filter "Name='javaw.exe' OR Name='java.exe'" |
        Where-Object { $_.CommandLine -like "*$To\Shimeji-ee.jar*" } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
}

Wait-Process -Id $AizenPid -Timeout 20 -ErrorAction SilentlyContinue
Stop-Process -Id $AizenPid -Force -ErrorAction SilentlyContinue
Start-Sleep -Seconds 1

$ok = $false
try {
    New-Item -ItemType Directory -Force $backup | Out-Null
    Copy-Item (Join-Path $To 'Shimeji-ee.jar'), $program $backup
    Copy-Item (Join-Path $To 'conf') $backup -Recurse
    Copy-Files $From $To
    Start-Process $program -WorkingDirectory $To
    # The new version deletes the marker when it opens
    for ($i = 0; $i -lt 120 -and -not $ok; $i++) { Start-Sleep -Seconds 1; $ok = -not (Test-Path $marker) }
    # Still running, but waiting for somebody (the choice of character, for example): it did open
    if (-not $ok) { $ok = Test-Aizen }
} catch { Write-Output $_ }

if (-not $ok) {
    Write-Output "Version $Build did not open: going back"
    Stop-Aizen
    Start-Sleep -Seconds 2
    Set-Content (Join-Path $Settings 'atualizacao-falhou') $Build -Encoding ASCII
    Remove-Item $marker -Force -ErrorAction SilentlyContinue
    if (Test-Path (Join-Path $backup 'Shimeji-ee.jar')) { Copy-Files $backup $To }
    Start-Process $program -WorkingDirectory $To
} else { Write-Output "Version $Build installed" }
Remove-Item $From -Recurse -Force -ErrorAction SilentlyContinue
