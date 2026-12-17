<#
.SYNOPSIS
    Claude Code "PermissionRequest" hook: when Claude needs your permission and you are not
    in VS Code, the Shimeji-ee mascot asks you in its speech bubble, with Permitir / Negar.

.NOTES
    Claude Code sends the request as JSON on standard input. This script prints the
    decision as JSON, or nothing (then Claude Code shows its normal permission dialog):
    when you are already in VS Code, when Shimeji-ee is not running, when nobody answers
    in time, or when you go back to VS Code while the bubble is open.
    Always exits with 0.
#>
param(
    # Programs where you answer Claude yourself: no bubble while one of them is focused.
    [string[]]$Editors = @('Code.exe'),
    # How long the bubble waits for an answer.
    [int]$Seconds = 120
)

$ErrorActionPreference = 'Stop'

function Get-ForegroundExe {
    try {
        Add-Type -Namespace ShimejiAsk -Name Win -MemberDefinition @'
[DllImport("user32.dll")] public static extern System.IntPtr GetForegroundWindow();
[DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(System.IntPtr hWnd, out uint pid);
'@ -ErrorAction SilentlyContinue
        $processId = 0
        [void][ShimejiAsk.Win]::GetWindowThreadProcessId([ShimejiAsk.Win]::GetForegroundWindow(), [ref]$processId)
        return (Get-Process -Id $processId).ProcessName + '.exe'
    } catch { return '' }
}

function Get-Description($data) {
    $tool = [string]$data.tool_name
    $toolInput = $data.tool_input
    switch -Regex ($tool) {
        '^Bash$|^PowerShell$' { return "rodar:`n" + [string]$toolInput.command }
        '^(Edit|Write|MultiEdit|NotebookEdit)$' { return "alterar o arquivo:`n" + [string]$(if ($toolInput.file_path) { $toolInput.file_path } else { $toolInput.notebook_path }) }
        '^Read$' { return "ler:`n" + [string]$toolInput.file_path }
        '^WebFetch$' { return "abrir:`n" + [string]$toolInput.url }
        '^WebSearch$' { return "pesquisar:`n" + [string]$toolInput.query }
        default { return "usar $tool" }
    }
}

try {
    [Console]::InputEncoding = [Text.Encoding]::UTF8
    $data = [Console]::In.ReadToEnd() | ConvertFrom-Json
    if ($data.hook_event_name -ne 'PermissionRequest') { exit 0 }

    $foreground = Get-ForegroundExe
    if ($Editors | Where-Object { $_ -ieq $foreground }) { exit 0 }

    $configDir = Join-Path $env:USERPROFILE '.shimeji-notify'
    $token = (Get-Content (Join-Path $configDir 'token') -Raw).Trim()
    $port = 47321
    $settings = Join-Path $configDir 'notify.properties'
    if (Test-Path $settings) {
        $line = Select-String -Path $settings -Pattern '^\s*api\.port\s*=\s*(\d+)' | Select-Object -First 1
        if ($line) { $port = [int]$line.Matches[0].Groups[1].Value }
    }

    $project = if ($data.cwd) { " ($(Split-Path $data.cwd -Leaf))" } else { '' }
    $what = Get-Description $data
    # Never ask to allow something that is not all in the bubble: Claude Code asks, showing it whole
    if ($what.Length -gt 600) { exit 0 }
    $body = @{
        question           = "Claude$project quer $what"
        options            = @('Permitir', 'Negar')
        seconds            = $Seconds
        cancelIfForeground = $Editors
    } | ConvertTo-Json -Compress

    $answer = Invoke-RestMethod -Uri "http://127.0.0.1:$port/ask" -Method Post -TimeoutSec ($Seconds + 15) `
        -Headers @{ Authorization = "Bearer $token" } -ContentType 'application/json; charset=utf-8' `
        -Body ([Text.Encoding]::UTF8.GetBytes($body))

    $decision = switch ([int]$answer.answer) {
        0 { @{ behavior = 'allow' } }
        1 { @{ behavior = 'deny'; message = 'O usuário negou pelo Shimeji.' } }
        default { $null }
    }
    if ($decision) {
        @{ hookSpecificOutput = @{ hookEventName = 'PermissionRequest'; decision = $decision } } | ConvertTo-Json -Depth 5 -Compress
    }
} catch {
    # Shimeji-ee not running, or anything else: Claude Code asks as usual
}
exit 0
