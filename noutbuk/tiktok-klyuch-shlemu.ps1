# tiktok-klyuch-shlemu.ps1 (ТЕСТ 2.8.31-tt) — прочитать push-адрес TikTok из логов Live Studio и передать его ШЛЕМУ по
# домашней Wi-Fi. Дальше шлем сам шлёт картинку в TikTok (четвёртой площадкой), ноутбук в эфире не участвует.
# Ключ — секрет: в окне не показывается, уходит только на шлем (http://<шлем>:8779), больше никуда.
# Это в обход правил TikTok (ключ он не выдавал) — тестовая сборка, риск ограничения аккаунта принят.
# Порядок: в Live Studio «Начать эфир» (пустой) → эта строка. -Adres — адрес шлема вручную (если plus.local не нашёлся).
param([string]$Adres, [string[]]$Papki, [double]$Chasov = 2, [int]$Port = 8779)

if (-not $Papki) {
    $Papki = @()
    foreach ($b in @($env:APPDATA, $env:LOCALAPPDATA, $env:TEMP)) {
        if ($b) { $Papki += @(Get-ChildItem -Path $b -Directory -ErrorAction SilentlyContinue | Where-Object { $_.Name -match 'tiktok|live ?studio|bytedance' } | ForEach-Object FullName) }
    }
}
$RASSH = '\.(log|txt|json|cfg|conf|ini|dat|trace|out|jsonl|ndjson)$'
$TT_HOST = '(^|\.)(tiktokcdn|tiktokcdn-eu|tiktokcdn-us|byteoversea|tiktokv)\.(com|net)$'

function Svezhij-Adres($papki, [double]$chasov) {
    $s = (Get-Date).AddHours(-$chasov); $luchshee = $null
    foreach ($p in $papki) {
        foreach ($f in @(Get-ChildItem -Path $p -Recurse -ErrorAction SilentlyContinue | Where-Object {
            -not $_.PSIsContainer -and $_.LastWriteTime -gt $s -and $_.Length -lt 20MB -and $_.Name -match $RASSH })) {
            $t = $null; try { $t = [IO.File]::ReadAllText($f.FullName) } catch { continue }
            if ($t.IndexOf('rtmp', [StringComparison]::OrdinalIgnoreCase) -lt 0) { continue }
            foreach ($m in [regex]::Matches($t, 'rtmps://[A-Za-z0-9.\-]+(:\d+)?/[^\s"''<>\\,;]+/[^\s"''<>\\,;]+')) {
                $u = $m.Value
                $mm = [regex]::Match($u, '^rtmps://([^/:\s]+)')
                if ($mm.Success -and $mm.Groups[1].Value.ToLowerInvariant() -match $TT_HOST) {
                    if (-not $luchshee -or $luchshee.Kogda -lt $f.LastWriteTime) {
                        $server = ($u -replace '(^rtmps://[^/]+/[^/?]+)/.*$', '$1')
                        $luchshee = [pscustomobject]@{ Url = $u; Server = $server; Kogda = $f.LastWriteTime }
                    }
                }
            }
        }
    }
    return $luchshee
}

function Shlem-Adresa($ruchnoy) {
    if ($ruchnoy) { return @($ruchnoy) }
    $a = @('plus.local')
    try { $a += (Get-DnsClientCache -ErrorAction SilentlyContinue | Where-Object { $_.Entry -match 'plus' } | ForEach-Object Data) } catch { }
    return @($a | Where-Object { $_ } | Select-Object -Unique)
}

Write-Host ''
Write-Host '=== Передать адрес TikTok шлему (тест) ===' -ForegroundColor Cyan
$push = Svezhij-Adres $Papki $Chasov
if (-not $push) { Write-Host 'Адреса TikTok в логах нет. Запусти пустой эфир в Live Studio и попробуй снова.' -ForegroundColor Yellow; return }
Write-Host ("Нашёл адрес TikTok: {0}/… (ключ скрыт)." -f $push.Server) -ForegroundColor Green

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
