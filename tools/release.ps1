# Publishes a GitHub release with an installable APK.
#   1. sets versionName to -Version and bumps versionCode by 1 in app/build.gradle.kts
#   2. runs sync.ps1: build, commit, install on connected devices, push
#   3. tags the commit v<Version> and pushes the tag
#   4. creates the GitHub release "UWB Find v<Version>" with uwb-find-<Version>.apk attached
#
# Usage:
#   .\tools\release.ps1 -Version 1.0 -Notes "What changed, one line per item"
#   .\tools\release.ps1 -Version 1.0 -DryRun   # shows what would happen, changes nothing
# Without -Notes, the notes list the commit titles since the previous release.
param(
    [Parameter(Mandatory)] [ValidatePattern('^\d+\.\d+(\.\d+)?$')] [string] $Version,
    [string] $Notes,
    [switch] $DryRun
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
$env:Path = [Environment]::GetEnvironmentVariable('Path','Machine') + ';' + [Environment]::GetEnvironmentVariable('Path','User')

$tag = "v$Version"
if (git tag --list $tag) { throw "Tag $tag already exists - pick a new version." }
$gradleFile = 'app\build.gradle.kts'
$gradle = Get-Content $gradleFile -Raw
if ($gradle -notmatch 'versionCode = (\d+)') { throw 'versionCode not found' }
$code = [int]$Matches[1] + 1

$prev = git tag --list 'v*' --sort=-v:refname | Select-Object -First 1
$range = if ($prev) { "$prev..HEAD" } else { 'HEAD' }
if (-not $Notes) {
    $lines = git log $range --format='- %s' --no-merges
    $Notes = if ($lines) { "## Changes`n" + ($lines -join "`n") } else { '' }
} elseif ($Notes -notmatch '(?m)^#') {
    # Plain lines become a bullet list; notes that bring their own '## ' sections are kept as written.
    $Notes = ($Notes -split "`n" | ForEach-Object { $t = $_.Trim(); if ($t -and $t -notmatch '^[-*]') { "- $t" } else { $t } }) -join "`n"
    $Notes = "## Changes`n$Notes"
}
$Notes += @"


## Install
Download **uwb-find-$Version.apk** and install the same file on your phone and your watch:
``````
adb -s <phone> install -r uwb-find-$Version.apk
adb -s <watch> install -r uwb-find-$Version.apk
``````
Needs a Pixel phone and Pixel Watch with UWB on Android 16+ / Wear OS 6+. See the README for setup.
"@

if ($DryRun) {
    Write-Host "release: would publish $tag (versionCode $code), previous release: $(if ($prev) { $prev } else { 'none' })"
    Write-Host "----- notes -----`n$Notes"
    exit 0
}

# 1. Version
$gradle = $gradle -replace 'versionCode = \d+', "versionCode = $code" -replace 'versionName = "[^"]*"', "versionName = `"$Version`""
[IO.File]::WriteAllText((Resolve-Path $gradleFile), $gradle, (New-Object Text.UTF8Encoding $false))

# 2. Build, commit, install, push
& "$PSScriptRoot\sync.ps1" -Message "Release $tag"
if ($LASTEXITCODE -ne 0) { throw 'sync failed - release not published.' }

# 3. Tag
git tag -a $tag -m "UWB Find $tag"
# git prints progress on stderr, which 'Stop' would treat as a failure; check the exit code instead.
$ErrorActionPreference = 'Continue'
git push origin $tag 2>&1 | Out-Host
$ErrorActionPreference = 'Stop'
if ($LASTEXITCODE -ne 0) { throw "pushing tag $tag failed" }

# 4. GitHub release with the APK
$outDir = 'build\release'
New-Item -ItemType Directory -Force $outDir | Out-Null
$apk = Join-Path $outDir "uwb-find-$Version.apk"
Copy-Item 'app\build\outputs\apk\debug\app-debug.apk' $apk -Force
$notesFile = Join-Path $outDir 'notes.md'
[IO.File]::WriteAllText((Join-Path $root $notesFile), $Notes, (New-Object Text.UTF8Encoding $false))
gh release create $tag $apk --title "UWB Find $tag" --notes-file $notesFile
if ($LASTEXITCODE -ne 0) { throw 'gh release create failed' }
Write-Host "release: published $tag"
