# Shimeji-ee notifications

When Shimeji-ee is running, a mascot can peek in from the right edge of the screen,
half way down and on top of every window, with a speech bubble. It does not take
the keyboard focus. Click the bubble to open the item (e-mail, event, page),
or wait and it slides away by itself.

It announces:

- **New e-mails and upcoming calendar events** from the classic desktop Outlook
  (Outlook must be open; nothing to log in to).
- **Nextcloud notifications**, for example from a company intranet.
- **Any message from another program**, through a local API. This is how AI
  assistants (Claude Code or others), build scripts, etc. can tell you something.

## Settings

The first start creates `%USERPROFILE%\.shimeji-notify\` with:

- `notify.properties`: what to watch and how. Restart Shimeji-ee after editing it.
- `token`: the secret that programs must send to the local API.

They live in your user folder, not in the Shimeji-ee folder, because they can hold
passwords. For Nextcloud, create an *app password* (avatar > Settings > Security >
"Create new app password"); never put your normal password there.

## Local API

Only connections from this computer are accepted, and every request needs the token.

```
POST http://127.0.0.1:47321/notify
Authorization: Bearer <contents of %USERPROFILE%\.shimeji-notify\token>
Content-Type: application/json

{
  "title": "Build finished",                 required
  "message": "All tests passed",             optional
  "source": "ci",                            optional, shown in the log
  "seconds": 15,                             optional, time on screen
  "link": "https://...",                     optional, opened when the bubble is clicked
  "focus": "Code.exe",                       optional, program brought to the front on click
  "unlessForeground": ["Code.exe"]           optional, skip if you are already in that program
}
```

Answers `{"status":"shown"}`, or `{"status":"skipped"}` when you were already in one of
the `unlessForeground` programs. `GET /health` needs no token.

From PowerShell, use [shimeji-notify.ps1](shimeji-notify.ps1):

```powershell
.\shimeji-notify.ps1 -Title "Build finished" -Message "All tests passed"
```

It exits with 0 even when Shimeji-ee is not running, so it can never break the caller.

## Claude Code

[claude-code/claude-hook.ps1](claude-code/claude-hook.ps1) makes the mascot say when Claude
finished a task (with the start of its answer) or needs you (a permission, a question),
but only while VS Code is not the focused window. Clicking the bubble brings VS Code back.

1. Copy `shimeji-notify.ps1` and `claude-code/claude-hook.ps1` to `%USERPROFILE%\.shimeji-notify\`.
   `claude-hook.ps1` must stay saved as UTF-8 *with* BOM, because Windows PowerShell 5.1
   reads files without one in the old Windows encoding, which breaks the accents.
2. Add to `%USERPROFILE%\.claude\settings.json`:

```json
{
  "hooks": {
    "Stop": [{ "hooks": [{ "type": "command", "timeout": 10,
      "command": "powershell.exe -NoProfile -ExecutionPolicy Bypass -File \"C:/Users/<you>/.shimeji-notify/claude-hook.ps1\"" }] }],
    "Notification": [{ "hooks": [{ "type": "command", "timeout": 10,
      "command": "powershell.exe -NoProfile -ExecutionPolicy Bypass -File \"C:/Users/<you>/.shimeji-notify/claude-hook.ps1\"" }] }]
  }
}
```

If you read Claude's answers somewhere else than VS Code, pass that program instead,
for example `... claude-hook.ps1 -Editors WindowsTerminal.exe`.
