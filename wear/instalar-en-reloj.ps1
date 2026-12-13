# Instala en el reloj la ultima version de Eko publicada en GitHub (etiquetas wear-N).
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$base = Join-Path $env:LOCALAPPDATA 'EkoReloj'
$adb  = Join-Path $base 'platform-tools\adb.exe'
$conf = Join-Path $base 'reloj.txt'
New-Item -ItemType Directory -Force $base | Out-Null

if (-not (Test-Path $adb)) {
  Write-Host 'Descargando las herramientas de Android (solo la primera vez)...'
  $zip = Join-Path $env:TEMP 'platform-tools.zip'
  Invoke-WebRequest 'https://dl.google.com/android/repository/platform-tools-latest-windows.zip' -OutFile $zip
  Expand-Archive $zip -DestinationPath $base -Force
}

Write-Host 'Buscando la ultima version de Eko para el reloj...'
$rels = Invoke-RestMethod 'https://api.github.com/repos/drobrapp/eko/releases?per_page=40' -Headers @{ 'User-Agent' = 'eko-reloj' }
$rel = $rels | Where-Object { $_.tag_name -like 'wear-*' } | Select-Object -First 1
if (-not $rel) { Write-Host 'Todavia no hay ninguna version del reloj en GitHub. Espera a que termine de compilar.'; exit 1 }
$url = ($rel.assets | Where-Object { $_.name -like '*.apk' } | Select-Object -First 1).browser_download_url
$apk = Join-Path $env:TEMP 'eko-reloj.apk'
Invoke-WebRequest $url -OutFile $apk
Write-Host "Version encontrada: $($rel.name)"

# adb escribe avisos normales por la salida de error: que no paren el script
$ErrorActionPreference = 'Continue'
& $adb start-server 2>&1 | Out-Null

function Try-Connect($addr) {
  if (-not $addr) { return $false }
  $r = (& $adb connect $addr 2>&1) -join ' '
  return ($r -match 'connected to')
}

$addr = if (Test-Path $conf) { (Get-Content $conf -Raw).Trim() } else { '' }
if (-not (Try-Connect $addr)) {
  Write-Host ''
  Write-Host 'En el reloj: Ajustes > Opciones para desarrolladores > Depuracion inalambrica (activada).'
  $addr = (Read-Host 'Escribe la IP y el puerto que salen ahi (ejemplo 192.168.1.40:41235)').Trim()
  if (-not (Try-Connect $addr)) {
    Write-Host ''
    Write-Host 'Hay que vincular el reloj (solo una vez).'
    Write-Host 'En el reloj, dentro de Depuracion inalambrica: Vincular nuevo dispositivo.'
    Write-Host 'En esa pantalla salen una IP:puerto (el puerto es DISTINTO al de antes) y un codigo de 6 cifras.'
    do { $pair = (Read-Host 'IP y puerto de la pantalla de vinculacion').Trim() } while (-not $pair)
    $code = (Read-Host 'Codigo de 6 cifras').Trim()
    & $adb pair $pair $code
    if (-not (Try-Connect $addr)) { Write-Host 'No se pudo conectar con el reloj. Revisa que este en la misma WiFi.'; exit 1 }
  }
  Set-Content $conf $addr
}

Write-Host 'Instalando Eko en el reloj...'
$res = (& $adb -s $addr install -r $apk 2>&1) -join ' '
Write-Host $res
if ($res -match 'UPDATE_INCOMPATIBLE|signatures do not match') {
  Write-Host ''
  Write-Host 'La version del reloj tiene otra firma y no se puede instalar encima.'
  Write-Host 'Para instalar hay que desinstalar la anterior: Eko empezara de cero en el reloj (necesidades, racha y recuerdos).'
  $ok = Read-Host 'Desinstalar la version anterior e instalar la nueva? (s/n)'
  if ($ok -ne 's') { Write-Host 'No se ha cambiado nada.'; exit 1 }
  & $adb -s $addr uninstall app.drobr.eko
  & $adb -s $addr install $apk
}
# Ya no hay app: intenta poner la esfera de Eko directamente (si el reloj no lo permite, se elige a mano)
& $adb -s $addr shell am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE --es operation set-watchface --ecn component app.drobr.eko/app.drobr.eko.watch.EkoFace 2>&1 | Out-Null
Write-Host ''
Write-Host 'Listo. Si no ves a Eko, manten pulsada la esfera del reloj y elige Eko.'
