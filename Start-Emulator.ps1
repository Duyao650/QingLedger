$ErrorActionPreference = 'Stop'
$emulatorPath = Join-Path $env:LOCALAPPDATA 'Android\Sdk\emulator\emulator.exe'
if (!(Test-Path -LiteralPath $emulatorPath)) { throw '没有找到安卓模拟器。' }
# This is an interactive phone preview, so display its window.
Start-Process -FilePath $emulatorPath -ArgumentList @('-avd', 'Ledger_Pixel6_API35', '-no-snapshot') -WindowStyle Normal
