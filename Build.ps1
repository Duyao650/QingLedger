param([string]$GradleCache = 'D:\AndroidBuildCaches\gradle', [string]$JavaPath = "$env:USERPROFILE\.jdks\ms-21.0.11")
$ErrorActionPreference = 'Stop'
if (!(Test-Path -LiteralPath (Join-Path $JavaPath 'bin\java.exe'))) { throw '请通过 -JavaPath 指定 JDK 21 路径。' }
$env:JAVA_HOME = $JavaPath
$env:GRADLE_USER_HOME = $GradleCache
Push-Location $PSScriptRoot
try { & '.\gradlew.bat' assembleDebug testDebugUnitTest --console=plain; if ($LASTEXITCODE -ne 0) { throw '构建失败，请查看上方日志。' } }
finally { Pop-Location }
