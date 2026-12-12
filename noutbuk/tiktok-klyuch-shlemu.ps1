# tiktok-klyuch-shlemu.ps1 (ТЕСТ 2.8.31-tt) — найти push-адрес TikTok в файлах Live Studio и передать его ШЛЕМУ по
# домашней Wi-Fi. Дальше шлем сам шлёт картинку в TikTok (четвёртой площадкой), ноутбук в эфире не участвует.
# Ищет по ВСЕМ файлам папок Live Studio за ВСЁ время (берёт самый свежий найденный адрес) — в т.ч. тот, что был раньше.
# Ключ — секрет: в окне не показывается, уходит только на шлем (http://<шлем>:8779), больше никуда.
# Это в обход правил TikTok (ключ он не выдавал) — тестовая сборка, риск ограничения аккаунта принят.
# Запуск: powershell -ExecutionPolicy Bypass -File "...\tiktok-klyuch-shlemu.ps1"
#   -Adres 192.168.x.x   адрес шлема вручную (если plus.local не нашёлся)
#   -Papki "C:\путь"     добавить свою папку к поиску
param([string]$Adres, [string[]]$Papki, [int]$Port = 8779, [int]$MaksMB = 60)

$TT = 'rtmps?://[A-Za-z0-9.\-]*(tiktokcdn|byteoversea|tiktokv|tiktok)[A-Za-z0-9.\-]*(:\d+)?/[^\s"''<>\\,;]+/[^\s"''<>\\,;]+'

function Papki-LS($ruchnye) {
    $k = @(
        (Join-Path $env:APPDATA 'TikTok LIVE Studio'),
        (Join-Path $env:LOCALAPPDATA 'Bytedance'),
        (Join-Path $env:LOCALAPPDATA 'TikTok LIVE Studio'),
        (Join-Path $env:LOCALAPPDATA 'Temp\tiktok-live-studio-compile-cache'),
        (Join-Path $env:LOCALAPPDATA 'Temp\TikTokLiveStudio'),
        (Join-Path $env:TEMP 'TikTokLiveStudio'),
        'C:\Program Files\TikTok LIVE Studio'
    )
    if ($ruchnye) { $k += $ruchnye }
    foreach ($b in @($env:APPDATA, $env:LOCALAPPDATA, $env:TEMP)) {
        if ($b -and (Test-Path $b)) {
            $k += @(Get-ChildItem -Path $b -Directory -ErrorAction SilentlyContinue |
                Where-Object { $_.Name -match 'tiktok|live ?studio|bytedance' } | ForEach-Object FullName)
        }
    }
    return @($k | Where-Object { $_ -and (Test-Path $_) } | Select-Object -Unique)
}

function Najti-Adres($papki, [int]$maksMB) {
    $fajly = @()
    foreach ($p in $papki) { $fajly += @(Get-ChildItem -Path $p -Recurse -File -ErrorAction SilentlyContinue | Where-Object { $_.Length -lt ($maksMB * 1MB) }) }
    $i = 0
    foreach ($f in @($fajly | Sort-Object LastWriteTime -Descending)) {
        $i++
        if ($i % 40 -eq 0) { Write-Host -NoNewline '.' }
        $m = $null
        try { $m = Select-String -Path $f.FullName -Pattern $TT -AllMatches -ErrorAction SilentlyContinue } catch { continue }
        if ($m) {
            $u = $m.Matches[0].Value
            $server = ($u -replace '(^rtmps?://[^/]+/[^/?]+)/.*$', '$1')
            Write-Host ''
            return [pscustomobject]@{ Url = $u; Server = $server; Fayl = $f.Name; Kogda = $f.LastWriteTime }
        }
    }
    Write-Host ''
    return $null
}

function Shlem-Adresa($ruchnoy) {
    if ($ruchnoy) { return @($ruchnoy) }
    $a = @('plus.local')
    try { $a += (Get-DnsClientCache -ErrorAction SilentlyContinue | Where-Object { $_.Entry -match 'plus' } | ForEach-Object Data) } catch { }
    return @($a | Where-Object { $_ } | Select-Object -Unique)
}

Write-Host ''
Write-Host '=== Передать адрес TikTok шлему (тест) ===' -ForegroundColor Cyan
Write-Host 'Ищу во всех файлах Live Studio (точка — каждые 40 файлов)…' -ForegroundColor DarkGray
$push = Najti-Adres (Papki-LS $Papki) $MaksMB
if (-not $push) { Write-Host 'Адреса TikTok в файлах Live Studio не нашёл.' -ForegroundColor Yellow; return }
Write-Host ("Нашёл адрес TikTok: {0}/… (ключ скрыт; файл {1}, {2})." -f $push.Server, $push.Fayl, $push.Kogda) -ForegroundColor Green

$otpravlen = $false
foreach ($sh in Shlem-Adresa $Adres) {
    $url = 'http://{0}:{1}/' -f $sh, $Port
    try {
        $r = Invoke-RestMethod -Uri $url -Method Post -Body $push.Url -TimeoutSec 6 -ErrorAction Stop
        if ($r.ok) {
            Write-Host ("Шлем принял адрес (сервер {0}). Теперь на шлеме: Плюсу «добавь тикток» или efir dobav tiktok." -f $r.server) -ForegroundColor Green
            $otpravlen = $true; break
        } else { Write-Host ("Шлем ({0}) отказал: {1}" -f $sh, $r.oshibka) -ForegroundColor Yellow }
    } catch { Write-Host ("Шлем {0} не ответил." -f $sh) -ForegroundColor DarkGray }
}
if (-not $otpravlen) {
    Write-Host 'Шлем не найден. Узнай его адрес в сети (IP Quest) и запусти: ...\tiktok-klyuch-shlemu.ps1 -Adres 192.168.x.x' -ForegroundColor Yellow
}
try { Read-Host 'Нажми Enter, чтобы закрыть' | Out-Null } catch {}
