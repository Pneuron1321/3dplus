# skorost.ps1 — показать подключения ноутбука и замерить реальную скорость (особенно ВЫГРУЗКУ — она важна для стрима).
# Запусти на Wi-Fi, потом на USB-раздаче — и сравни. Для стрима важна именно отдача (upload).
# Запуск: powershell -ExecutionPolicy Bypass -File "...\skorost.ps1"
#   -VverhMB 5   сколько МБ отправлять для замера отдачи (по умолчанию 5)
#   -NizMB 10    сколько МБ качать для замера приёма (по умолчанию 10)
param([int]$VerhMB = 5, [int]$NizMB = 10,
      [string]$UrlNiz = 'https://speed.cloudflare.com/__down',
      [string]$UrlVerh = 'https://speed.cloudflare.com/__up')

$ErrorActionPreference = 'Continue'
try { [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12 } catch {}

function Mbit([long]$baytov, [double]$sek) {
    if ($sek -le 0) { return 0 }
    return [Math]::Round($baytov * 8 / $sek / 1MB, 2)
}

Write-Host ''
Write-Host '=== Подключения ноутбука ===' -ForegroundColor Cyan
try {
    $akt = $null
    try { $akt = (Get-NetRoute -DestinationPrefix '0.0.0.0/0' -ErrorAction SilentlyContinue | Sort-Object RouteMetric | Select-Object -First 1).InterfaceIndex } catch {}
    Get-NetAdapter -ErrorAction SilentlyContinue | Where-Object { $_.Status -eq 'Up' } | ForEach-Object {
        $metka = if ($_.ifIndex -eq $akt) { '  ← сейчас через него интернет' } else { '' }
        Write-Host ('  {0,-22} {1,-40} {2}{3}' -f $_.Name, $_.InterfaceDescription, $_.LinkSpeed, $metka)
    }
} catch { Write-Host '  (список адаптеров доступен только на Windows)' -ForegroundColor DarkGray }

Write-Host ''
Write-Host '=== Замер скорости (идёт 10-30 секунд) ===' -ForegroundColor Cyan

# ПРИЁМ (download)
try {
    $u = $UrlNiz + '?bytes=' + ($NizMB * 1MB)
    $sw = [Diagnostics.Stopwatch]::StartNew()
    $data = (New-Object Net.WebClient).DownloadData($u)
    $sw.Stop()
    Write-Host ('  Приём (download):  {0} Мбит/с' -f (Mbit $data.Length $sw.Elapsed.TotalSeconds)) -ForegroundColor Green
} catch { Write-Host ('  Приём: не удалось замерить (' + $_.Exception.Message + ')') -ForegroundColor DarkYellow }

# ОТДАЧА (upload) — это и есть то, что нужно для стрима
try {
    $payload = New-Object byte[] ($VerhMB * 1MB)
    $sw = [Diagnostics.Stopwatch]::StartNew()
    (New-Object Net.WebClient).UploadData($UrlVerh, 'POST', $payload) | Out-Null
    $sw.Stop()
    $up = Mbit $payload.Length $sw.Elapsed.TotalSeconds
    Write-Host ('  ОТДАЧА (upload):   {0} Мбит/с   ← для стрима важна ОНА' -f $up) -ForegroundColor Green
    Write-Host ''
    if ($up -ge 3)        { Write-Host '  Вывод: хватает на 720p. Можно стримить.' -ForegroundColor Green }
    elseif ($up -ge 1.5)  { Write-Host '  Вывод: хватит на 480p, на 720p впритык.' -ForegroundColor Yellow }
    elseif ($up -ge 0.7)  { Write-Host '  Вывод: только 360p и низкий битрейт.' -ForegroundColor Yellow }
    else                  { Write-Host '  Вывод: мало для видео (нужно хотя бы 0,7 Мбит/с на 360p). Пробуй USB-раздачу.' -ForegroundColor Red }
} catch { Write-Host ('  Отдача: не удалось замерить (' + $_.Exception.Message + ')') -ForegroundColor DarkYellow }

Write-Host ''
Write-Host 'Запусти ещё раз на другом подключении (Wi-Fi / USB) и сравни отдачу.' -ForegroundColor DarkGray
try { Read-Host 'Нажми Enter, чтобы закрыть' | Out-Null } catch {}
