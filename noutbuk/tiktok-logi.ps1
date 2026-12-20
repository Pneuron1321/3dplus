# tiktok-logi.ps1 (ТЕСТ) — прочитать логи TikTok Live Studio и показать, ОТКУДА она берёт картинку
# (камера / телефон / приём потока / порты / устройства) и КУДА пушит. Ключи и токены НЕ показывает — замазывает.
# Вывод можно смело присылать Клоду: секретов в нём нет.
# Запуск: powershell -ExecutionPolicy Bypass -File "...\tiktok-logi.ps1"
#   -Chasov 48   сколько часов логов смотреть назад (по умолчанию 48)
#   -Vse         смотреть все файлы, не только свежие
#   -Papki "C:\путь"  вручную указать папку логов (если авто не нашёл)
param([string[]]$Papki, [double]$Chasov = 48, [switch]$Vse, [switch]$Polno)

$ErrorActionPreference = 'Continue'
$RASSH = '\.(log|txt|json|cfg|conf|ini|dat|trace|out|jsonl|ndjson|yaml|yml|xml)$'
$PREDEL_FAJL = 25MB
$NA_RAZDEL = 40          # сколько строк максимум в каждом разделе
$DLINA = 200            # максимум знаков в строке отчёта

# --- где искать ---
function Najti-Papki {
    if ($Papki) { return @($Papki | Where-Object { Test-Path $_ }) }
    $korni = @($env:APPDATA, $env:LOCALAPPDATA, $env:TEMP, $env:ProgramData,
               "$env:ProgramFiles", "${env:ProgramFiles(x86)}")
    $naydeno = @()
    foreach ($k in $korni) {
        if (-not $k -or -not (Test-Path $k)) { continue }
        $naydeno += @(Get-ChildItem -Path $k -Directory -ErrorAction SilentlyContinue |
            Where-Object { $_.Name -match 'tiktok|live ?studio|bytedance|streamkit|lemon8' } |
            ForEach-Object FullName)
    }
    return @($naydeno | Select-Object -Unique)
}

# --- замазка секретов: вернуть строку, безопасную для показа ---
function Skryt([string]$s) {
    if (-not $s) { return $s }
    # 1) ключ в rtmp(s)-адресе: всё после .../app/ — это имя потока (секрет)
    $s = [regex]::Replace($s, '(rtmps?://[^\s"''<>\\,;]+?/[^/\s"''<>\\,;]+/)([^\s"''<>\\,;]{6,})',
        { param($m) $m.Groups[1].Value + ('…ключ-скрыт(' + $m.Groups[2].Value.Length + ')') })
    # 2) значение после секретных меток
    $s = [regex]::Replace($s,
        '(?i)("?(stream[_-]?key|streamkey|key|token|secret|sign|signature|passwd|password|auth|authorization|sdk[_-]?key|session|cookie|access[_-]?token|refresh[_-]?token)"?\s*[:=]\s*"?)([^\s"'',;}]{6,})',
        { param($m) $m.Groups[1].Value + ('…скрыт(' + $m.Groups[3].Value.Length + ')') })
    # 3) одиночные длинные непонятные токены (>=28 знаков base64/hex)
    $s = [regex]::Replace($s, '(?<![\w./-])[A-Za-z0-9_\-]{28,}(?![\w.-])',
        { param($m) '…токен-скрыт(' + $m.Value.Length + ')' })
    if ($s.Length -gt $DLINA) { $s = $s.Substring(0, $DLINA) + ' …' }
    return $s.Trim()
}

# --- разделы: метка -> шаблон ---
$RAZDELY = [ordered]@{
    'ВХОД: телефон / пара / QR'        = 'phone|mobile|companion|pair|paired|qrcode|qr[_ ]?code|scan|handshake|device[_ ]?id|cast'
    'ВХОД: приём потока (ingest)'      = 'ingest|pull|srt://|whip|webrtc|ice|stun|turn|rtmp[_ ]?pull|pull[_ ]?url|source[_ ]?url|sourceurl|input[_ ]?url|udp://|rist'
    'ВХОД: камера / устройства'        = 'webcam|camera|video[_ ]?device|audio[_ ]?device|dshow|directshow|capture|enum.*device|device.*name|input[_ ]?device'
    'ЛОКАЛЬНЫЕ порты / слушает'        = 'listen|bind|0\.0\.0\.0|127\.0\.0\.1|localhost|port"?\s*[:=]\s*\d+|:\d{4,5}\b'
    'ВЫХОД: пуш в TikTok'              = 'push|publish|rtmps?://|push[_ ]?url|pushurl|stream[_ ]?url|live[_ ]?center|rtmp[_ ]?url'
    'Картина: разрешение / FPS / кодек'= 'resolution|width.*height|\d{3,4}x\d{3,4}|fps|framerate|bitrate|h264|hevc|x264|codec|encoder|MediaSDK|AISDK'
}

$papki = Najti-Papki
Write-Host ''
Write-Host '=== Логи TikTok Live Studio — что на входе и выходе (ключи скрыты) ===' -ForegroundColor Cyan
if (-not $papki -or $papki.Count -eq 0) {
    Write-Host 'Папок Live Studio не нашёл. Укажи вручную: -Papki "C:\путь\к\логам"' -ForegroundColor Yellow
    Write-Host 'Подсказка: обычно это %APPDATA%\TikTok LIVE Studio или %LOCALAPPDATA%\...\bytedance' -ForegroundColor DarkGray
    return
}
Write-Host ('Папки: ' + ($papki -join '  |  ')) -ForegroundColor DarkGray

# собрать файлы
$s = (Get-Date).AddHours(-$Chasov)
$fajly = @()
foreach ($p in $papki) {
    $fajly += @(Get-ChildItem -Path $p -Recurse -ErrorAction SilentlyContinue | Where-Object {
        -not $_.PSIsContainer -and $_.Length -lt $PREDEL_FAJL -and $_.Name -match $RASSH -and
        ($Vse -or $_.LastWriteTime -gt $s) })
}
$fajly = @($fajly | Sort-Object LastWriteTime -Descending | Select-Object -Unique)
if ($fajly.Count -eq 0) {
    Write-Host ("Свежих логов за $Chasov ч не нашёл. Запусти Live Studio (или добавь -Vse), потом повтори.") -ForegroundColor Yellow
    return
}
Write-Host ("Читаю файлов: " + $fajly.Count) -ForegroundColor DarkGray

# накопители по разделам
$sbor = [ordered]@{}
foreach ($k in $RAZDELY.Keys) { $sbor[$k] = New-Object System.Collections.Generic.List[string] }
$vseh = @{}
foreach ($k in $RAZDELY.Keys) { $vseh[$k] = New-Object 'System.Collections.Generic.HashSet[string]' }

foreach ($f in $fajly) {
    $t = $null; try { $t = [IO.File]::ReadAllText($f.FullName) } catch { continue }
    if (-not $t) { continue }
    $stroki = $t -split "`r?`n"
    foreach ($ln in $stroki) {
        if ($ln.Trim().Length -lt 3) { continue }
        foreach ($k in $RAZDELY.Keys) {
            if ($ln -match $RAZDELY[$k]) {
                $bez = Skryt $ln
                if ($bez -and $vseh[$k].Add($bez.ToLowerInvariant())) {
                    if ($sbor[$k].Count -lt ($NA_RAZDEL * 2)) {
                        $sbor[$k].Add(('[' + $f.Name + '] ' + $bez))
                    }
                }
            }
        }
    }
}

# печать
$svodka = [ordered]@{}
foreach ($k in $RAZDELY.Keys) {
    $spisok = $sbor[$k]
    $svodka[$k] = $spisok.Count
    Write-Host ''
    if ($spisok.Count -eq 0) {
        Write-Host ("— " + $k + ": не найдено") -ForegroundColor DarkGray
        continue
    }
    Write-Host ("### " + $k + "  (" + $spisok.Count + ")") -ForegroundColor Green
    $pok = if ($Polno) { $spisok.Count } else { [Math]::Min($NA_RAZDEL, $spisok.Count) }
    for ($i = 0; $i -lt $pok; $i++) { Write-Host ('   ' + $spisok[$i]) }
    if ($pok -lt $spisok.Count) { Write-Host ('   … ещё ' + ($spisok.Count - $pok) + ' (добавь -Polno)') -ForegroundColor DarkGray }
}

Write-Host ''
Write-Host '=== Коротко: что есть ===' -ForegroundColor Cyan
foreach ($k in $svodka.Keys) {
    $cvet = if ($svodka[$k] -gt 0) { 'Green' } else { 'DarkGray' }
    $znak = if ($svodka[$k] -gt 0) { 'да ' } else { 'нет' }
    Write-Host ("  [" + $znak + "] " + $k) -ForegroundColor $cvet
}
Write-Host ''
Write-Host 'Ключи и токены в отчёте скрыты — его можно присылать целиком.' -ForegroundColor DarkGray
