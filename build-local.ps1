param(
    [string]$Sdk = (Join-Path $env:LOCALAPPDATA 'Android\Sdk'),
    [string]$Studio = 'C:\Program Files\Android\Android Studio',
    [switch]$Offline
)
$ErrorActionPreference = 'Stop'
$env:ANDROID_HOME = $Sdk
$env:JAVA_HOME = Join-Path $Studio 'jbr'
$env:GRADLE_USER_HOME = Join-Path $PSScriptRoot '.tooling\gradle-home'
Push-Location $PSScriptRoot
try {
    $opts = @('--no-daemon', '--console=plain', ':app:assembleDebug')
    if ($Offline) { $opts = @('--offline') + $opts }
    & .\gradlew.bat @opts
    if ($LASTEXITCODE -ne 0) { throw "Gradle exited with code $LASTEXITCODE" }
    New-Item -ItemType Directory -Path 'build\local' -Force | Out-Null
    Copy-Item -LiteralPath 'app\build\outputs\apk\debug\app-debug.apk' -Destination 'build\local\StopAlarm-debug.apk' -Force
    Get-Item -LiteralPath 'build\local\StopAlarm-debug.apk' | Select-Object FullName,Length
} finally {
    Pop-Location
}
