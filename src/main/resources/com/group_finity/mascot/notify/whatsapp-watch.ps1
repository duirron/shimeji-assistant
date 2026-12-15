# Tells Shimeji-ee about new WhatsApp messages, also with WhatsApp minimized: it reads the
# notifications WhatsApp itself shows in Windows, and only WhatsApp's. It does not open
# WhatsApp, does not read conversations and does not mark anything as read.
# Exit codes: 2 = Windows does not let the notifications be read; 3 = they are all switched off.
# Prints one JSON object per line: {"type":"message","from":...,"text":...}
param([int]$ParentPid = 0)

$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.Encoding]::UTF8

function Send-Line($object) {
    [Console]::Out.WriteLine(($object | ConvertTo-Json -Compress))
    [Console]::Out.Flush()
}

Add-Type -AssemblyName System.Runtime.WindowsRuntime
[void][Windows.UI.Notifications.Management.UserNotificationListener, Windows.UI.Notifications, ContentType = WindowsRuntime]
$asTask = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
        $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]

function Wait-For($operation, $type) {
    $task = $asTask.MakeGenericMethod($type).Invoke($null, @($operation))
    if (-not $task.Wait(10000)) { throw 'Windows did not answer' }
    return , $task.Result
}

# The lists of Windows reach PowerShell as a closed box: this opens them
function Open-List($list, $type) {
    return [System.Linq.Enumerable].GetMethod('ToArray').MakeGenericMethod($type).Invoke($null, @(, $list))
}

function Test-Off {
    $setting = Get-ItemProperty 'HKCU:\Software\Microsoft\Windows\CurrentVersion\PushNotifications' -ErrorAction SilentlyContinue
    return $null -ne $setting -and $setting.ToastEnabled -eq 0
}

$listener = [Windows.UI.Notifications.Management.UserNotificationListener]::Current
$access = Wait-For ($listener.RequestAccessAsync()) ([Windows.UI.Notifications.Management.UserNotificationListenerAccessStatus])
if ("$access" -ne 'Allowed') {
    Send-Line @{ type = 'error'; text = "no access to the notifications ($access)" }
    exit 2
}
if (Test-Off) { exit 3 }
Send-Line @{ type = 'status'; text = 'whatsapp-connected' }

$seen = @{}
$first = $true
while ($true) {
    if ($ParentPid -and -not (Get-Process -Id $ParentPid -ErrorAction SilentlyContinue)) { exit 0 }
    if (Test-Off) { exit 3 }
    try {
        $now = @{}
        $all = Wait-For ($listener.GetNotificationsAsync([Windows.UI.Notifications.NotificationKinds]::Toast)) ([System.Collections.Generic.IReadOnlyList[Windows.UI.Notifications.UserNotification]])
        foreach ($notification in Open-List $all ([Windows.UI.Notifications.UserNotification])) {
            $app = ''
            try { $app = $notification.AppInfo.DisplayInfo.DisplayName } catch { }
            if ($app -notlike 'WhatsApp*') { continue }
            $now[$notification.Id] = $true
            if ($first -or $seen.ContainsKey($notification.Id)) { continue }
            $binding = $notification.Notification.Visual.GetBinding('ToastGeneric')
            if (-not $binding) { continue }
            $texts = @(Open-List $binding.GetTextElements() ([Windows.UI.Notifications.AdaptiveNotificationText]) | ForEach-Object { $_.Text } | Where-Object { $_ })
            if ($texts.Count -eq 0) { continue }
            Send-Line @{ type = 'message'; from = $texts[0]; text = (($texts | Select-Object -Skip 1) -join "`n") }
        }
        $seen = $now
        $first = $false
    }
    catch { Send-Line @{ type = 'error'; text = $_.Exception.Message } }
    Start-Sleep -Milliseconds 1500
}
