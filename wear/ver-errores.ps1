# Saca del reloj los errores recientes de Eko y los guarda en el Escritorio (eko-errores.txt).
$ErrorActionPreference = 'Continue'
$base = Join-Path $env:LOCALAPPDATA 'EkoReloj'
$adb  = Join-Path $base 'platform-tools\adb.exe'
$conf = Join-Path $base 'reloj.txt'
if (-not (Test-Path $adb)) { Write-Host 'Primero ejecuta instalar-en-reloj.bat'; exit 1 }
$addr = if (Test-Path $conf) { (Get-Content $conf -Raw).Trim() } else { '' }
$r = (& $adb connect $addr 2>&1) -join ' '
if ($r -notmatch 'connected to') {
  $addr = (Read-Host 'IP y puerto de Depuracion inalambrica del reloj').Trim()
  $r = (& $adb connect $addr 2>&1) -join ' '
  if ($r -notmatch 'connected to') { Write-Host 'No se pudo conectar con el reloj.'; exit 1 }
  Set-Content $conf $addr
}
$out = Join-Path ([Environment]::GetFolderPath('Desktop')) 'eko-errores.txt'
$lines = & $adb -s $addr logcat -d -v time 2>&1 | Select-String -Pattern 'AndroidRuntime|app\.drobr\.eko|EkoFace|WatchFace|FATAL|watchface' | Select-Object -Last 150
$lines | Out-File -Encoding utf8 $out
Write-Host "Guardado en $out"
$lines | Select-Object -Last 40 | ForEach-Object { $_.Line }
