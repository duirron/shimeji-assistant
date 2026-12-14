# Writes the Outlook calendar events from now to the end of today, one JSON object per line.
# Used by Shimeji-ee for "Aizen, o que eu tenho hoje?". Needs the classic desktop Outlook open.
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.Encoding]::UTF8

try { $outlook = [Runtime.InteropServices.Marshal]::GetActiveObject('Outlook.Application') }
catch { Write-Output '{"error":"outlook"}'; exit 0 }

$olFolderCalendar = 9
$calendar = $outlook.Session.GetDefaultFolder($olFolderCalendar).Items
$calendar.IncludeRecurrences = $true
$calendar.Sort('[Start]')

$now = Get-Date
$endOfDay = $now.Date.AddDays(1)
$filter = "[Start] < '" + $endOfDay.ToString('g') + "' AND [End] > '" + $now.ToString('g') + "'"
foreach ($item in $calendar.Restrict($filter)) {
    if ($item.Start -ge $endOfDay) { break }
    [pscustomobject]@{
        start    = $item.Start.ToString('HH:mm')
        end      = $item.End.ToString('HH:mm')
        minutes  = [int][Math]::Round(($item.Start - $now).TotalMinutes)
        subject  = $item.Subject
        location = $item.Location
        allDay   = [bool]$item.AllDayEvent
    } | ConvertTo-Json -Compress
}
