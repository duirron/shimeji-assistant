<#
.SYNOPSIS
    Makes the Shimeji-ee mascot peek in from the edge of the screen and say something.

.EXAMPLE
    shimeji-notify.ps1 -Title "Build finished" -Message "All tests passed"

.EXAMPLE
    shimeji-notify.ps1 -Title "Claude" -Message "Done" -Focus Code.exe -UnlessForeground Code.exe

.NOTES
    Shimeji-ee must be running. The token and port are read from %USERPROFILE%\.shimeji-notify.
    Exits with 0 even when Shimeji-ee is not running, so it never breaks the caller.
#>
param(
    [Parameter(Mandatory = $true)][string]$Title,
    [string]$Message = '',
    [string]$Source = 'script',
    [string]$Link = '',
    [string]$Focus = '',
    [string[]]$UnlessForeground = @(),
    [int]$Seconds = 0
)

function Send-ShimejiNotification {
    param([hashtable]$Body)

    $dir = Join-Path $env:USERPROFILE '.shimeji-notify'
    $tokenFile = Join-Path $dir 'token'
    if (-not (Test-Path $tokenFile)) { return 'shimeji-not-configured' }
    $token = (Get-Content $tokenFile -Raw).Trim()

    $port = 47321
    $config = Join-Path $dir 'notify.properties'
    if (Test-Path $config) {
        $line = Select-String -Path $config -Pattern '^\s*api\.port\s*=\s*(\d+)' | Select-Object -First 1
        if ($line) { $port = [int]$line.Matches[0].Groups[1].Value }
    }

    $json = $Body | ConvertTo-Json -Compress
    try {
        $response = Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:$port/notify" -TimeoutSec 3 `
            -Headers @{ Authorization = "Bearer $token" } -ContentType 'application/json; charset=utf-8' `
            -Body ([Text.Encoding]::UTF8.GetBytes($json))
        return $response.status
    }
    catch {
        return 'shimeji-not-running'
    }
}

$body = @{ title = $Title; message = $Message; source = $Source }
if ($Link) { $body.link = $Link }
if ($Focus) { $body.focus = $Focus }
if ($UnlessForeground.Count -gt 0) { $body.unlessForeground = $UnlessForeground }
if ($Seconds -gt 0) { $body.seconds = $Seconds }

Write-Output (Send-ShimejiNotification -Body $body)
exit 0
