# Watches the classic desktop Outlook for new e-mails and upcoming calendar events.
# Started by Shimeji-ee; prints one JSON object per line on standard output:
#   {"type":"mail","id":...,"from":...,"subject":...,"when":...,"body":...}
#   {"type":"event","id":...,"subject":...,"start":"HH:mm","minutes":N,"location":...}
#   {"type":"status","text":"outlook-connected" | "outlook-closed"}
#   {"type":"error","text":...}
# With -Open <EntryID> it opens that e-mail or event in Outlook and exits.
# It only reads from an Outlook that is already open, and stops when Shimeji-ee stops.
param(
    [int]$PollSeconds = 30,
    [int]$ReminderMinutes = 10,
    [int]$Mail = 1,
    [int]$ParentPid = 0,
    [string]$Open = ''
)

$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.Encoding]::UTF8

function Send-Line($object) {
    [Console]::Out.WriteLine(($object | ConvertTo-Json -Compress))
    [Console]::Out.Flush()
}

function Get-RunningOutlook {
    try { return [Runtime.InteropServices.Marshal]::GetActiveObject('Outlook.Application') } catch { return $null }
}

if ($Open) {
    $outlook = Get-RunningOutlook
    if (-not $outlook) { $outlook = New-Object -ComObject Outlook.Application }
    $outlook.Session.GetItemFromID($Open).Display()
    exit 0
}

$olFolderInbox = 6
$olFolderCalendar = 9
$olMail = 43

$started = Get-Date
$seenMail = @{}
$seenEvents = @{}
$connected = $null
$lastError = ''

while ($true) {
    if ($ParentPid -and -not (Get-Process -Id $ParentPid -ErrorAction SilentlyContinue)) { exit 0 }

    try {
        $outlook = Get-RunningOutlook
        if (-not $outlook) {
            if ($connected -ne $false) { Send-Line @{ type = 'status'; text = 'outlook-closed' } }
            $connected = $false
        }
        else {
            if ($connected -ne $true) { Send-Line @{ type = 'status'; text = 'outlook-connected' } }
            $connected = $true
            $session = $outlook.Session

            if ($Mail) {
                $items = $session.GetDefaultFolder($olFolderInbox).Items
                $items.Sort('[ReceivedTime]', $true)
                $count = 0
                foreach ($item in $items) {
                    if (++$count -gt 30) { break }
                    if ($item.Class -ne $olMail) { continue }
                    if ($item.ReceivedTime -lt $started) { break }
                    $id = $item.EntryID
                    if ($seenMail.ContainsKey($id)) { continue }
                    $seenMail[$id] = $true
                    if ($item.UnRead) {
                        $body = [string]$item.Body
                        if ($body.Length -gt 60000) { $body = $body.Substring(0, 60000) + "`n[...]" }
                        Send-Line @{ type = 'mail'; id = $id; from = $item.SenderName; subject = $item.Subject; when = $item.ReceivedTime.ToString('dd/MM/yyyy HH:mm'); body = $body }
                    }
                }
            }

            if ($ReminderMinutes -gt 0) {
                $now = Get-Date
                $calendar = $session.GetDefaultFolder($olFolderCalendar).Items
                $calendar.IncludeRecurrences = $true
                $calendar.Sort('[Start]')
                # Outlook reads the dates in the format of the Windows regional settings ('g')
                $filter = "[Start] >= '" + $now.AddMinutes(-1).ToString('g') + "' AND [Start] <= '" + $now.AddMinutes($ReminderMinutes).ToString('g') + "'"
                $upcoming = $calendar.Restrict($filter)
                $appointment = $upcoming.GetFirst()
                while ($null -ne $appointment) {
                    if (-not $appointment.AllDayEvent) {
                        $key = $appointment.EntryID + '|' + $appointment.Start.Ticks
                        if (-not $seenEvents.ContainsKey($key)) {
                            $seenEvents[$key] = $true
                            $minutes = [int][Math]::Max(0, [Math]::Ceiling(($appointment.Start - $now).TotalMinutes))
                            Send-Line @{ type = 'event'; id = $appointment.EntryID; subject = $appointment.Subject; start = $appointment.Start.ToString('HH:mm'); minutes = $minutes; location = $appointment.Location }
                        }
                    }
                    $appointment = $upcoming.GetNext()
                }
            }
            $lastError = ''
        }
    }
    catch {
        # Outlook can be busy (a dialog is open, it is syncing...); try again next round
        $message = $_.Exception.Message
        if ($message -ne $lastError) { Send-Line @{ type = 'error'; text = $message } }
        $lastError = $message
    }

    Start-Sleep -Seconds $PollSeconds
}
