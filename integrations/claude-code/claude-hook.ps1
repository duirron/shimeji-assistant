<#
.SYNOPSIS
    Claude Code hook: the Shimeji-ee mascot tells you when Claude finished or needs you,
    but only when you are not looking at VS Code already.

.NOTES
    Configure it for the "Stop" and "Notification" hook events (see README.md).
    Claude Code sends the hook data as JSON on standard input.
    Expects shimeji-notify.ps1 in the same folder. Always exits with 0.
#>
param(
    # Programs where you read Claude's answers: no message while one of them is focused,
    # and clicking the message brings the first one to the front.
    [string[]]$Editors = @('Code.exe')
)

$ErrorActionPreference = 'Stop'

function Get-LastAssistantText([string]$transcript) {
    # The transcript is JSON Lines; find the last assistant message that has text
    if (-not $transcript -or -not (Test-Path $transcript)) { return '' }
    $lines = Get-Content -Path $transcript -Tail 300 -Encoding UTF8
    for ($i = $lines.Count - 1; $i -ge 0; $i--) {
        try { $entry = $lines[$i] | ConvertFrom-Json } catch { continue }
        if ($entry.type -ne 'assistant' -or -not $entry.message.content) { continue }
        foreach ($part in @($entry.message.content)) {
            if ($part.type -eq 'text' -and $part.text.Trim()) {
                $text = ($part.text -replace '[`*#>_\[\]]', '' -replace '\s+', ' ').Trim()
                if ($text.Length -gt 180) { $text = $text.Substring(0, 177) + '...' }
                return $text
            }
        }
    }
    return ''
}

try {
    [Console]::InputEncoding = [Text.Encoding]::UTF8
    $data = [Console]::In.ReadToEnd() | ConvertFrom-Json

    $project = if ($data.cwd) { Split-Path $data.cwd -Leaf } else { '' }
    $where = if ($project) { " ($project)" } else { '' }

    switch ($data.hook_event_name) {
        'Stop' {
            $title = "Claude terminou$where"
            $message = Get-LastAssistantText $data.transcript_path
            if (-not $message) { $message = 'Terminei o que estava fazendo.' }
        }
        'Notification' {
            $title = "Claude precisa de você$where"
            $message = [string]$data.message
            if ($message -match 'permission to use (.+)$') { $message = "Preciso da sua permissão para usar $($Matches[1])." }
            elseif ($message -match 'permission') { $message = 'Preciso da sua permissão.' }
            elseif ($message -match 'waiting for your input') { $message = 'Estou esperando sua resposta.' }
        }
        default { exit 0 }
    }

    & (Join-Path $PSScriptRoot 'shimeji-notify.ps1') -Title $title -Message $message -Source 'claude' `
        -Focus $Editors[0] -UnlessForeground $Editors | Out-Null
}
catch {
    # Never disturb Claude Code because of a notification problem
}
exit 0
