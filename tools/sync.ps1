# Ships the current state everywhere:
#   1. builds the APK (stops here if the build fails, so a broken build is never committed or installed)
#   2. commits all changes
#   3. installs the APK on every connected adb device (phone and watch), only if the app changed
#   4. pushes to GitHub
#
# Usage:
#   .\tools\sync.ps1 -Message "Describe the change"
#   .\tools\sync.ps1 -Auto          # used by the Claude Code Stop hook; quiet when nothing changed
#   .\tools\sync.ps1 -NoPush        # build + install only (no commit/push)
param(
    [string] $Message,
    [switch] $Auto,
    [switch] $NoPush,
    [switch] $ForceInstall
)
$ErrorActionPreference = 'Continue'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
$env:Path = [Environment]::GetEnvironmentVariable('Path','Machine') + ';' + [Environment]::GetEnvironmentVariable('Path','User')
if (-not $env:JAVA_HOME -and (Test-Path 'C:\Program Files\Android\Android Studio\jbr')) {
    $env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
}
# Gradle can't reach its daemon when the AF_UNIX socket lands in a restricted Temp folder.
$uds = Join-Path $env:USERPROFILE '.gradle\uds-tmp'
New-Item -ItemType Directory -Force $uds | Out-Null
$env:JAVA_TOOL_OPTIONS = "-Djdk.net.unixdomain.tmpdir=$uds"

$gitDir = (git rev-parse --git-dir 2>$null)
if (-not $gitDir) { Write-Host 'sync: not a git repository'; exit 1 }
# The hook stays idle until the GitHub repository is connected.
if ($Auto -and -not (git remote)) { exit 0 }

# One sync at a time.
$lock = Join-Path $gitDir 'sync.lock'
if ((Test-Path $lock) -and ((Get-Date) - (Get-Item $lock).LastWriteTime).TotalMinutes -lt 15) {
    Write-Host 'sync: another sync is running'; exit 0
}
New-Item -ItemType File -Force $lock | Out-Null
try {
    $dirty = git status --porcelain
    $upstream = git rev-parse --abbrev-ref --symbolic-full-name '@{u}' 2>$null
    $unpushed = if ($upstream) { git rev-list --count '@{u}..HEAD' 2>$null } else { 0 }
    $stateFile = Join-Path $gitDir 'last-installed-app'
    $lastInstalled = if (Test-Path $stateFile) { (Get-Content $stateFile -Raw).Trim() } else { '' }

    if ($Auto -and -not $dirty -and [int]$unpushed -eq 0) {
        # Nothing new to commit or push; still install if the devices are behind.
        $appTree = (git rev-parse 'HEAD:app' 2>$null) + ':' + (git rev-parse 'HEAD:build.gradle.kts' 2>$null)
        if ($appTree -eq $lastInstalled) { exit 0 }
    }

    # 1. Build
    $appChanged = $ForceInstall -or ($dirty | Where-Object { $_ -match '\s(app/|build\.gradle\.kts|settings\.gradle\.kts|gradle/)' })
    $apk = 'app\build\outputs\apk\debug\app-debug.apk'
    Write-Host 'sync: building...'
    $buildLog = & .\gradlew.bat assembleDebug --quiet 2>&1
    if ($LASTEXITCODE -ne 0) {
        Write-Host 'sync: BUILD FAILED - nothing committed, installed or pushed.'
        $buildLog | Select-Object -Last 30 | ForEach-Object { Write-Host $_ }
        exit 2
    }

    # 2. Commit
    if ($dirty -and -not $NoPush) {
        if (-not $Message) {
            $files = git status --porcelain | ForEach-Object { [IO.Path]::GetFileNameWithoutExtension($_.Substring(3).Trim('"')) } | Select-Object -Unique
            $list = ($files | Select-Object -First 5) -join ', '
            if ($files.Count -gt 5) { $list += " and $($files.Count - 5) more" }
            $Message = "Update $list"
        }
        git add -A
        $msgFile = Join-Path $gitDir 'SYNC_MSG'
        # UTF-8 without a byte-order mark (PowerShell 5.1's -Encoding utf8 adds one, which ends up in the subject).
        [IO.File]::WriteAllText($msgFile, "$Message`n`nCo-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`n", (New-Object Text.UTF8Encoding $false))
        git commit --quiet -F $msgFile
        Remove-Item $msgFile -ErrorAction SilentlyContinue
        Write-Host "sync: committed `"$Message`""
    }

    # 3. Install on every connected device (only when the app itself changed)
    $appTree = (git rev-parse 'HEAD:app' 2>$null) + ':' + (git rev-parse 'HEAD:build.gradle.kts' 2>$null)
    if ($NoPush) { $appTree = 'working-tree' }
    if ($ForceInstall -or $appChanged -or $appTree -ne $lastInstalled) {
        $serials = adb devices | Select-Object -Skip 1 | Where-Object { $_ -match '^\S+\s+device$' } | ForEach-Object { ($_ -split '\s+')[0] }
        if (-not $serials) {
            Write-Host 'sync: no adb devices connected - install skipped (reconnect Wireless debugging and run .\tools\sync.ps1 -ForceInstall).'
        } else {
            $allOk = $true
            foreach ($s in $serials) {
                $job = Start-Job { param($serial, $path) & adb -s $serial install -r $path 2>&1 } -ArgumentList $s, (Resolve-Path $apk).Path
                if (Wait-Job $job -Timeout 180) { $out = Receive-Job $job; Remove-Job $job } else { Stop-Job $job; Remove-Job $job -Force; $out = 'timed out' }
                $model = (adb -s $s shell getprop ro.product.model 2>$null)
                if ("$out" -match 'Success') { Write-Host "sync: installed on $model" }
                else { $allOk = $false; Write-Host "sync: install FAILED on $model : $out" }
            }
            if ($allOk -and -not $NoPush) { Set-Content -Path $stateFile -Value $appTree }
        }
    }

    # 4. Push
    if (-not $NoPush -and (git remote)) {
        $pushOut = git push --quiet 2>&1
        if ($LASTEXITCODE -eq 0) { Write-Host 'sync: pushed to GitHub' }
        else { Write-Host "sync: push FAILED: $pushOut"; exit 2 }
    }
} finally {
    Remove-Item $lock -ErrorAction SilentlyContinue
}
