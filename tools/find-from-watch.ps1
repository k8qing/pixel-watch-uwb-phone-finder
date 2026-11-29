# Presses "Find phone" on the watch over adb, waits, then prints both devices' UWBTEST logs.
# Usage: .\tools\find-from-watch.ps1 [-Seconds 12]
# Finds the phone and the watch among the connected adb devices automatically.
param([int] $Seconds = 12)
$env:Path = [Environment]::GetEnvironmentVariable('Path','Machine') + ';' + [Environment]::GetEnvironmentVariable('Path','User')

function Run-Adb([string] $serial, [string[]] $adbArgs, [int] $timeoutSec = 15) {
    $job = Start-Job { param($s, $a) & adb -s $s @a 2>$null } -ArgumentList $serial, $adbArgs
    if (Wait-Job $job -Timeout $timeoutSec) { $out = Receive-Job $job; Remove-Job $job; return $out }
    Stop-Job $job; Remove-Job $job -Force; Write-Host "(adb timed out on $serial)"; return $null
}

$phone = $null; $watch = $null
foreach ($line in (adb devices | Select-Object -Skip 1)) {
    if ($line -notmatch '^(\S+)\s+device$') { continue }
    $serial = $Matches[1]
    $traits = Run-Adb $serial @('shell', 'getprop', 'ro.build.characteristics') 10
    if ("$traits" -match 'watch') { $watch = $serial } else { $phone = $serial }
}
if (-not $phone -or -not $watch) { Write-Host "Need both a phone and a watch connected over adb (phone=$phone watch=$watch)."; exit 1 }

Run-Adb $phone @('logcat', '-c') | Out-Null
Run-Adb $watch @('logcat', '-c') | Out-Null
Run-Adb $watch @('shell', 'input', 'keyevent', 'KEYCODE_WAKEUP') | Out-Null
Run-Adb $watch @('shell', 'am', 'start', '-n', 'dev.uwbsearch.uwbtest/.MainActivity', '--ez', 'find', 'true') | Out-Null
Write-Host "pressed Find on watch at $(Get-Date -Format HH:mm:ss); waiting $Seconds s..."
Start-Sleep -Seconds $Seconds

Write-Host "`n=== PHONE ==="
Run-Adb $phone @('logcat', '-d', '-s', 'UWBTEST:*', 'AndroidRuntime:E', 'ActivityTaskManager:W')
Write-Host "--- phone: background-launch decisions ---"
Run-Adb $phone @('logcat', '-d') | Select-String -Pattern 'uwbtest' | Select-String -Pattern 'Background activity|BAL|abort|blocked|FullScreen|START u0' | Select-Object -Last 8
Write-Host "`n=== WATCH ==="
Run-Adb $watch @('logcat', '-d', '-s', 'UWBTEST:*', 'AndroidRuntime:E')
