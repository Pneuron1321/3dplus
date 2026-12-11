# klyuch-poisk.ps1 — есть ли адрес эфира TikTok (rtmp://…) в логах LIVE Studio (Александр 11.12: «может, ты сможешь
# увидеть его в логах, когда я запущу трансляцию через LIVE Studio»). Ключ — секрет: на экран идут только сервер, первая
# часть пути и длина ключа; сам ключ не печатается, никуда не отправляется и не сохраняется.
# Запуск — после «Начать эфир» в LIVE Studio. -Papki — свои папки (проверка).
param([string[]]$Papki, [double]$Chasov = 3)

if (-not $Papki) {
    $Papki = @()
    foreach ($b in @($env:APPDATA, $env:LOCALAPPDATA, $env:ProgramFiles, ${env:ProgramFiles(x86)}, $env:TEMP)) {
        if ($b) { $Papki += @(Get-ChildItem -Path $b -Directory -ErrorAction SilentlyContinue | Where-Object { $_.Name -match 'tiktok|live ?studio|bytedance' } | ForEach-Object FullName) }
    }
}

function Maska($url) {
    # «rtmp://push-rtmp-l11-sg01.tiktokcdn.com/stage/stream-1234…?expire=…» → сервер, первая часть пути, длина остального
    $m = [regex]::Match($url, '^(rtmps?)://([^/:\s]+)(:\d+)?/([^/?\s]*)(.*)$')
    if (-not $m.Success) { return $null }
    return [pscustomobject]@{ Shema = $m.Groups[1].Value; Server = $m.Groups[2].Value.ToLowerInvariant(); Port = $m.Groups[3].Value
        Prilozhenie = $m.Groups[4].Value; DlinaKlyucha = $m.Groups[5].Value.Length }
}

function Najti($papki, [double]$chasov) {
    $s = (Get-Date).AddHours(-$chasov)
    $r = @{}
    foreach ($p in $papki) {
        $faily = @(Get-ChildItem -Path $p -Recurse -ErrorAction SilentlyContinue | Where-Object { -not $_.PSIsContainer -and $_.LastWriteTime -gt $s -and $_.Length -lt 100MB })
        foreach ($f in $faily) {
            $t = $null
            try { $t = [IO.File]::ReadAllText($f.FullName) } catch { continue }
            foreach ($m in [regex]::Matches($t, 'rtmps?://[A-Za-z0-9.\-]+(:\d+)?/[^\s"''<>\\,;]+')) {
                $x = Maska $m.Value
                if ($x -and $x.DlinaKlyucha -ge 8) {
                    $k = $x.Server + '/' + $x.Prilozhenie
                    if (-not $r.ContainsKey($k) -or $r[$k].Kogda -lt $f.LastWriteTime) {
                        $x | Add-Member -NotePropertyName Fayl -NotePropertyValue $f.Name -Force
                        $x | Add-Member -NotePropertyName Kogda -NotePropertyValue $f.LastWriteTime -Force
                        $r[$k] = $x
                    }
                }
            }
        }
    }
    return @($r.Values | Sort-Object Kogda -Descending)
}

if ($env:KLYUCH_POISK_TOLKO_FUNKCII) { return }

Write-Host ''
Write-Host '=== Адрес эфира TikTok в логах LIVE Studio ===' -ForegroundColor Cyan
if (-not $Papki.Count) { Write-Host 'Папок LIVE Studio не нашёл.' -ForegroundColor Yellow; return }
Write-Host ('Смотрю: {0}' -f ($Papki -join '; ')) -ForegroundColor DarkGray
$nashel = Najti $Papki $Chasov
if (-not $nashel.Count) {
    Write-Host ('За последние {0} ч адресов rtmp:// в логах нет. Либо эфир ещё не начинали, либо LIVE Studio адрес не пишет (или шифрует логи).' -f $Chasov) -ForegroundColor Yellow
    return
}
foreach ($x in $nashel) {
    Write-Host ('Есть: {0}://{1}{2}/{3}/… — ключ {4} знаков (скрыт); файл {5}, {6:HH:mm}' -f $x.Shema, $x.Server, $x.Port, $x.Prilozhenie,
        $x.DlinaKlyucha, $x.Fayl, $x.Kogda) -ForegroundColor Green
}
Write-Host 'Ключ не показываю и никуда не отправляю. Пришли фото этих строк Claude Code — решим, что с этим делать.'
