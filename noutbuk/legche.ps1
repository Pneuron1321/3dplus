# legche.ps1 — ноутбук легче перед эфиром TikTok через Live Studio (Александр 11.12: «закрыть все ненужные процессы…
# что для работы ноутбука нужно — не закрывать, остальное ненужное закрываем, чтобы облегчить работу ноутбука, но
# сохранить его эффективность»). Ноутбук: HP dv7, AMD A8-3510MX (4 ядра 1,8 ГГц), Radeon HD 6620G, 8 ГБ, Windows 10.
#
# Что делает (сначала показывает план и спрашивает):
#   1. Запоминает ссылку на эфир из буфера (YouTube/Kick/Twitch), пока браузер ещё открыт.
#   2. Закрывает известные лишние программы: браузеры, мессенджеры, облака (OneDrive…), торренты, лаунчеры игр,
#      обновлялки, виджеты, Xbox Game Bar. Другие окна — только если скажешь «Д» (закрываются вежливо: несохранённое
#      спросят). Системное, звук, Wi-Fi, тачпад, видеодрайвер, антивирус, Live Studio, mpv — не трогает никогда.
#      Неизвестные фоновые процессы — не трогает (только показывает самые тяжёлые).
#   3. На время эфира останавливает службы, которые грузят диск и сеть: обновления Windows, доставку обновлений,
#      фоновую передачу (BITS), индексатор поиска, SysMain, телеметрию. После перезагрузки или `-Vernut` — снова как были.
#   4. Схема питания «Высокая производительность», прозрачность окон и запись Xbox Game Bar — выключены.
#   5. Ждёт Live Studio и ставит ей высокий приоритет; mpv — выше обычного. Если в буфере была ссылка на эфир —
#      предлагает открыть её в mpv (720p, видео разжимает видеокарта).
#
# Запуск: из PowerShell (строку дал Claude Code). Флаги: -Proba — только показать, ничего не менять; -Da — без вопросов;
# -Vernut — вернуть службы, питание, прозрачность и Game Bar как были.
param([switch]$Vernut, [switch]$Proba, [switch]$Da)

$SOST = Join-Path $(if ($env:LOCALAPPDATA) { $env:LOCALAPPDATA } else { [IO.Path]::GetTempPath() }) 'plus-legche.json'
$VYSOKAYA = '8c5e7fda-e8bf-4a96-9a85-a6e23a8c635c'          # «Высокая производительность» (есть в каждой Windows)

# ---------- кого не трогать никогда ----------
$OSTAVIT = @('system', 'idle', 'registry', 'smss', 'csrss', 'wininit', 'winlogon', 'services', 'lsass', 'lsaiso',
    'svchost', 'fontdrvhost', 'dwm', 'memory compression', 'secure system', 'sihost', 'taskhostw', 'ctfmon', 'conhost',
    'explorer', 'shellexperiencehost', 'startmenuexperiencehost', 'searchhost', 'searchapp', 'searchui', 'runtimebroker',
    'dllhost', 'wmiprvse', 'spoolsv', 'audiodg', 'msmpeng', 'nissrv', 'mpdefendercoreservice', 'securityhealthservice',
    'securityhealthsystray', 'smartscreen', 'sgrmbroker', 'wudfhost', 'dashost', 'logonui', 'userinit', 'textinputhost',
    'applicationframehost', 'lockapp', 'powershell', 'powershell_ise', 'pwsh', 'windowsterminal', 'openconsole', 'cmd',
    'taskmgr', 'msedgewebview2', 'backgroundtaskhost', 'smss', 'csrss', 'unsecapp', 'wlanext', 'dwwin', 'werfault',
    'consent', 'tabtip', 'inputpersonalization', 'systemsettings', 'systemsettingsbroker', 'mmc', 'regedit', 'notepad',
    'winword', 'excel', 'powerpnt', 'outlook', 'onenote', 'wordpad', 'mspaint', 'calc')
# по шаблону: драйверы и железо ноутбука, звук, сеть, защита, сам эфир
$OSTAVIT_SHABLON = @('*tiktok*', '*live studio*', '*livestudio*', 'vlc*', 'mpv*', 'yt-dlp*', 'ffmpeg*', 'streamlink*', 'obs*',
    'syntp*', '*synaptics*', 'rtk*', 'rav*', '*realtek*', 'stac*', 'sttray*', 'idt*', 'ati*', 'amd*', 'radeon*', 'ccc*',
    'mom*', '*audio*', '*wlan*', '*wifi*', '*wireless*', '*bluetooth*', 'hpwmisvc', 'hpqwmiex', 'hpmsgsvc', '*hotkey*',
    '*quicklaunch*', '*battery*', '*vpn*', '*punto*', '*keyboard*', '*defender*', '*kaspersky*', 'avp*', 'avast*', 'avg*',
    '*eset*', 'ekrn', 'egui', '*antivirus*', '*security*', '*driver*', '*igfx*', 'nvidia*', 'nv*')

# ---------- кого закрыть (известное лишнее во время эфира) ----------
$LISHNEE = @('chrome', 'firefox', 'opera', 'opera_gx', 'brave', 'vivaldi', 'msedge', 'iexplore', 'telegram', 'whatsapp',
    'discord', 'viber', 'skype', 'skypeapp', 'skypebackgroundhost', 'teams', 'ms-teams', 'msteams', 'zoom', 'slack',
    'onedrive', 'dropbox', 'googledrivefs', 'yandexdisk2', 'megasync', 'steam', 'steamwebhelper', 'epicgameslauncher',
    'epicwebhelper', 'battle.net', 'eadesktop', 'origin', 'upc', 'ubisoftconnect', 'galaxyclient', 'riotclientservices',
    'utorrent', 'qbittorrent', 'bittorrent', 'transmission-qt', 'mediaget', 'spotify', 'itunes', 'music.ui', 'video.ui',
    'microsoft.photos', 'hxoutlook', 'hxtsr', 'winstore.app', 'googleupdate', 'microsoftedgeupdate', 'adobearm',
    'acrotray', 'jusched', 'ccleaner', 'ccleaner64', 'widgets', 'widgetservice', 'phoneexperiencehost', 'yourphone',
    'gamebar', 'gamebarftserver', 'xboxappservices', 'xboxpcapp', 'cortana', 'searchprotocolhost', 'searchfilterhost',
    'perplexity', 'chatgpt', 'copilot',
    'mediasdk_server', 'filecoauth', 'onedrive.sync.service', 'ccxprocess', 'cclibrary', 'adobeipcbroker',
    'adobe desktop service', 'coresync', 'creative cloud', 'adobeupdateservice', 'adobecollabsync')           # 11.12: его сервер для очков Meta (не из папки Live Studio — та проверка раньше)
# службы на время эфира (диск и сеть): после перезагрузки или -Vernut — снова
$SLUZHBY = @('wuauserv', 'UsoSvc', 'BITS', 'DoSvc', 'WSearch', 'SysMain', 'DiagTrack')

function Imya($p) { return ([string]$p.ProcessName).ToLowerInvariant() }

function ChastLiveStudio($p) {
    # Live Studio — её окно и всё, что запущено из её папки (видео-движок и помощники): им — высокий приоритет
    $n = Imya $p
    $put = ''
    try { $put = ([string]$p.Path).ToLowerInvariant() } catch { }
    return ($n -like '*tiktok*' -or $n -like '*live studio*' -or $put -like '*\tiktok live studio\*' -or $put -like '*\tiktok*\*')
}

function Papka($put) {
    # «C:\Program Files\TikTok LIVE Studio\x\a.exe» → «TikTok LIVE Studio»: первая папка после Program Files/AppData
    if (-not $put) { return '' }
    $ch = @(([string]$put) -split '[\\/]' | Where-Object { $_ })
    for ($i = 0; $i -lt $ch.Count - 1; $i++) {
        if ($ch[$i] -match '^(program files( \(x86\))?|local|roaming|programdata)$' -and $i + 1 -lt $ch.Count - 1) {
            $sl = $ch[$i + 1]
            if ($sl -match '^(programs|microsoft)$' -and $i + 2 -lt $ch.Count - 1) { $sl = $ch[$i + 2] }
            return $sl
        }
    }
    if ($ch.Count -ge 2) { return $ch[$ch.Count - 2] }
    return ''
}

function Opisanie($p) {
    # неизвестная программа: имя, память, папка, чья подпись — чтобы решить, нужна ли
    $put = ''
    try { $put = [string]$p.Path } catch { }
    $chya = ''
    try { $c = (Get-AuthenticodeSignature -FilePath $put -ErrorAction Stop).SignerCertificate
        if ($c) { $chya = ($c.Subject -replace '^.*?CN="?([^,"]+)"?.*$', '$1') } } catch { }
    $d = @('{0} МБ' -f [math]::Round($p.WorkingSet64 / 1MB))
    $pk = Papka $put
    if ($pk) { $d += 'папка «' + $pk + '»' }
    if ($chya) { $d += 'подпись: ' + $chya }
    return '{0} ({1})' -f $p.ProcessName, ($d -join ', ')
}

function KtoEst([double]$sek = 3) {
    # кто сейчас ест процессор: доля всех ядер за [sek] секунд (как «ЦП» в диспетчере задач)
    $yader = [Environment]::ProcessorCount
    $bylo = @{}
    foreach ($p in Get-Process) { try { $bylo[$p.Id] = $p.TotalProcessorTime.TotalSeconds } catch { } }
    Start-Sleep -Milliseconds ([int]($sek * 1000))
    $r = @()
    foreach ($p in Get-Process) {
        try {
            if ($bylo.ContainsKey($p.Id)) {
                $proc = ($p.TotalProcessorTime.TotalSeconds - $bylo[$p.Id]) / $sek / $yader * 100
                if ($proc -ge 1) { $r += [pscustomobject]@{ Imya = $p.ProcessName; Proc = $proc } }
            }
        } catch { }
    }
    return @($r | Group-Object Imya | ForEach-Object { [pscustomobject]@{ Imya = $_.Name; Proc = [math]::Round(($_.Group | Measure-Object Proc -Sum).Sum) } } |
        Sort-Object Proc -Descending | Select-Object -First 6)
}

function Klass($p) {
    # ostavit — не трогать; lishnee — закрыть; okno — чужое окно (спросить); fon — неизвестный фон (не трогать)
    $n = Imya $p
    $put = ''
    try { $put = ([string]$p.Path).ToLowerInvariant() } catch { }
    if (ChastLiveStudio $p) { return 'ostavit' }                                  # 11.12: и MediaSDK_Server из её папки
    if ($n -eq 'browser' -and $put -like '*yandex*') { return 'lishnee' }          # Яндекс Браузер
    if ($n -eq 'node' -and $put -like '*\adobe\*') { return 'lishnee' }            # фон Adobe Creative Cloud
    if ($OSTAVIT -contains $n) { return 'ostavit' }
    foreach ($s in $OSTAVIT_SHABLON) { if ($n -like $s) { return 'ostavit' } }
    if ($put -like '*\windows\*' -or $put -like '*windowsapps\microsoft.windows*') { return 'ostavit' }   # часть Windows
    if ($LISHNEE -contains $n) { return 'lishnee' }
    if ($p.MainWindowHandle -and [int64]$p.MainWindowHandle -ne 0) { return 'okno' }
    return 'fon'
}

function Plan($spisok, [int]$sessiya, [int]$ya) {
    # только процессы этого пользователя (службы Windows — в сеансе 0 — не трогаем) и не сам скрипт
    $moi = @($spisok | Where-Object { $_.SessionId -eq $sessiya -and $_.Id -ne $ya })
    $r = [ordered]@{ lishnee = @(); okno = @(); fon = @() }
    foreach ($p in $moi) {
        $k = Klass $p
        if ($k -ne 'ostavit') { $r[$k] += $p }
    }
    return $r
}

function SsylkaEfira($t) {
    if (-not $t) { return $null }
    $s = ([string]($t | Select-Object -First 1)).Trim()
    if ($s -match '^https?://(www\.|m\.)?(youtube\.com/(watch\?v=|live/|@)|youtu\.be/|kick\.com/|twitch\.tv/)\S+$') { return $s }
    return $null
}

function SkhemaGuid($t) {
    $m = [regex]::Match([string]$t, '[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}')
    if ($m.Success) { return $m.Value.ToLowerInvariant() }
    return $null
}

function SkhemaVysokaya($spisok) {
    # уже есть «Высокая производительность» (или копия, что сделал прошлый запуск) — её GUID, иначе null; сама схема
    # Windows — по номеру (название может прийти в чужой кодировке), копия — по названию
    foreach ($l in @($spisok)) { if ((SkhemaGuid $l) -eq $VYSOKAYA) { return $VYSOKAYA } }
    foreach ($l in @($spisok)) {
        if ([string]$l -match '(Высокая производительность|Максимальная производительность|High performance|Ultimate Performance)') {
            $g = SkhemaGuid $l; if ($g) { return $g }
        }
    }
    return $null
}

function Gruppa($ps) {
    # «Chrome ×12 (850 МБ)» — по имени, память вместе
    $ps | Group-Object ProcessName | ForEach-Object {
        $mb = [math]::Round((($_.Group | Measure-Object WorkingSet64 -Sum).Sum) / 1MB)
        '{0}{1} ({2} МБ)' -f $_.Name, $(if ($_.Count -gt 1) { ' ×' + $_.Count } else { '' }), $mb
    }
}

function Svobodno() {
    try { $o = Get-CimInstance Win32_OperatingSystem; return [math]::Round($o.FreePhysicalMemory / 1024) } catch { return -1 }
}

function Zagruzka() {
    try {
        $z = @(); for ($i = 0; $i -lt 3; $i++) { $z += (Get-CimInstance Win32_Processor -ErrorAction Stop | Measure-Object LoadPercentage -Average).Average; Start-Sleep -Milliseconds 700 }
        return [math]::Round(($z | Measure-Object -Average).Average)
    } catch { return -1 }
}

function Reg($put, $imya) {
    try { return (Get-ItemProperty -Path $put -Name $imya -ErrorAction Stop).$imya } catch { return $null }
}

function RegPostavit($put, $imya, $v) {
    try {
        if ($null -eq $v) { Remove-ItemProperty -Path $put -Name $imya -ErrorAction Stop }
        else {
            if (-not (Test-Path $put)) { New-Item -Path $put -Force -ErrorAction Stop | Out-Null }
            Set-ItemProperty -Path $put -Name $imya -Value $v -Type DWord -ErrorAction Stop
        }
    } catch { }
}

$REG = @(
    @('HKCU:\Software\Microsoft\Windows\CurrentVersion\Themes\Personalize', 'EnableTransparency'),
    @('HKCU:\System\GameConfigStore', 'GameDVR_Enabled'),
    @('HKCU:\Software\Microsoft\Windows\CurrentVersion\GameDVR', 'AppCaptureEnabled'))

if ($env:LEGCHE_TOLKO_FUNKCII) { return }                    # проверка (legche_test.ps1): только функции

# ---------- права администратора (службы, приоритет) ----------
$admin = $false
try {
    $admin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole(
        [Security.Principal.WindowsBuiltInRole]::Administrator)
} catch { }
if (-not $admin -and -not $Proba -and $PSCommandPath) {
    $arg = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-NoExit', '-File', ('"{0}"' -f $PSCommandPath))
    if ($Vernut) { $arg += '-Vernut' }
    if ($Da) { $arg += '-Da' }
    try {
        Start-Process powershell -Verb RunAs -ArgumentList $arg -ErrorAction Stop
        Write-Host 'Открываю окно с правами администратора (нажми «Да» в окне Windows). Дальше — там.'
        return
    } catch {
        Write-Host 'Без прав администратора: службы и приоритет не трогаю (остальное — делаю).' -ForegroundColor Yellow
    }
}

# ---------- вернуть как было ----------
if ($Vernut) {
    if (-not (Test-Path $SOST)) { Write-Host 'Нечего возвращать: скрипт ещё не запускался (или уже вернул).'; return }
    $s = Get-Content $SOST -Raw | ConvertFrom-Json
    if ($s.skhema) { powercfg /setactive $s.skhema | Out-Null; Write-Host "Питание — как было ($($s.skhema))." }
    foreach ($r in $s.reg) { RegPostavit $r.put $r.imya $r.v }
    Write-Host 'Прозрачность окон и Game Bar — как были.'
    foreach ($sl in @($s.sluzhby | Where-Object { $_ })) {
        try { Start-Service -Name $sl -ErrorAction Stop; Write-Host "Служба $sl — снова работает." } catch { Write-Host "Служба $sl не запустилась сама — запустится после перезагрузки." }
    }
    Remove-Item $SOST -ErrorAction SilentlyContinue
    Write-Host 'Готово. Закрытые программы открой сам, если нужны.' -ForegroundColor Green
    return
}

# ---------- что сейчас ----------
$ram0 = Svobodno; $cpu0 = Zagruzka
$ssylka = $null
try { $ssylka = SsylkaEfira (Get-Clipboard -ErrorAction Stop) } catch { }
$sessiya = (Get-Process -Id $PID).SessionId
$plan = Plan (Get-Process) $sessiya $PID
$sluzhby = @(foreach ($sl in $SLUZHBY) {
    try { $x = Get-Service -Name $sl -ErrorAction Stop; if ($x.Status -eq 'Running') { $sl } } catch { } })

Write-Host ''
Write-Host '=== Ноутбук перед эфиром ===' -ForegroundColor Cyan
if ($ram0 -ge 0) { Write-Host ("Свободно памяти: {0} МБ, процессор занят: {1} %." -f $ram0, $cpu0) }
try {
    $bat = Get-CimInstance Win32_Battery -ErrorAction Stop | Select-Object -First 1
    if ($bat -and $bat.BatteryStatus -eq 1) { Write-Host 'ВНИМАНИЕ: ноутбук на батарее — подключи зарядку, иначе процессор режет скорость.' -ForegroundColor Red }
} catch { }
if ($ssylka) { Write-Host "Ссылка на эфир в буфере: $ssylka" }
Write-Host ''
Write-Host 'Закрою (лишнее во время эфира):' -ForegroundColor Yellow
if ($plan.lishnee.Count) { Gruppa $plan.lishnee | ForEach-Object { Write-Host "  - $_" } } else { Write-Host '  (ничего такого не открыто)' }
if ($plan.okno.Count) {
    Write-Host 'Другие открытые окна (закрою, только если скажешь «Д»; несохранённое спросят):' -ForegroundColor Yellow
    Gruppa $plan.okno | ForEach-Object { Write-Host "  - $_" }
}
if ($admin -and $sluzhby.Count) { Write-Host ("Службы на время эфира: {0}." -f ($sluzhby -join ', ')) -ForegroundColor Yellow }
Write-Host 'Питание — «Высокая производительность», прозрачность окон и запись Game Bar — выкл.' -ForegroundColor Yellow
$tyazh = @($plan.fon | Sort-Object WorkingSet64 -Descending | Select-Object -First 5)
if ($tyazh.Count) {
    Write-Host 'Не трогаю (не знаю, что это — скажи Claude Code, если что-то лишнее):' -ForegroundColor DarkGray
    $tyazh | Group-Object ProcessName | ForEach-Object { Write-Host ('  - ' + (Opisanie $_.Group[0]) + $(if ($_.Count -gt 1) { ' ×' + $_.Count } else { '' })) -ForegroundColor DarkGray }
}
Write-Host 'Не трогаю никогда: Windows, звук, Wi-Fi, тачпад, видеодрайвер, антивирус, Live Studio, mpv.' -ForegroundColor DarkGray

if ($Proba) { Write-Host ''; Write-Host 'Проба: ничего не менял.' -ForegroundColor Green; return }
if (-not $Da) {
    $o = Read-Host 'Enter — делаю, Н — выйти'
    if ($o -match '^[нnНN]') { Write-Host 'Ничего не менял.'; return }
}
$okna = $false
if ($plan.okno.Count -and -not $Da) { $okna = (Read-Host 'Закрыть и другие окна? Д/Н') -match '^[дdДDyY]' }

# ---------- запомнить, чтобы вернуть ----------
$staraya = SkhemaGuid (powercfg /getactivescheme)
$regBylo = @(foreach ($r in $REG) { @{ put = $r[0]; imya = $r[1]; v = (Reg $r[0] $r[1]) } })
if (-not (Test-Path $SOST)) {                                 # второй запуск подряд — «как было» не перезаписываем
    $sl0 = @(); if ($admin) { $sl0 = @($sluzhby) }
    @{ skhema = $staraya; reg = $regBylo; sluzhby = $sl0; kogda = (Get-Date).ToString('s') } |
        ConvertTo-Json -Depth 4 | Set-Content -Path $SOST -Encoding UTF8
}

# ---------- закрыть ----------
$zakryl = 0
foreach ($p in $plan.lishnee) {
    try { $p.CloseMainWindow() | Out-Null } catch { }
}
Start-Sleep -Seconds 3
foreach ($p in $plan.lishnee) {
    try { if (-not $p.HasExited) { Stop-Process -Id $p.Id -Force -ErrorAction Stop }; $zakryl++ } catch { }
}
if ($okna) { foreach ($p in $plan.okno) { try { if ($p.CloseMainWindow()) { $zakryl++ } } catch { } } }
Write-Host "Закрыл процессов: $zakryl."

# ---------- службы, питание, оформление ----------
if ($admin) {
    foreach ($sl in $sluzhby) { try { Stop-Service -Name $sl -Force -ErrorAction Stop; Write-Host "Служба $sl — остановлена до перезагрузки." } catch { Write-Host "Служба $sl не останавливается — пусть." } }
}
$cel = SkhemaVysokaya (powercfg /list)
if (-not $cel) { $cel = SkhemaGuid (powercfg -duplicatescheme $VYSOKAYA) }   # у HP бывает скрыта — копия, один раз
if ($cel) { powercfg /setactive $cel | Out-Null }
Write-Host ("Питание: {0}." -f ((powercfg /getactivescheme) -replace '^[^(]*\(|\)\s*$', ''))
foreach ($r in $REG) { RegPostavit $r[0] $r[1] 0 }
Write-Host 'Прозрачность окон и запись Game Bar — выключены.'

# ---------- эфир: плеер и Live Studio ----------
$mpv = $null      # 11.12: сборка mpv падает на A8-3510MX (код -1073741795) — плеер теперь VLC, его запускает Александр
if ($ssylka -and $mpv -and -not (Get-Process mpv -ErrorAction SilentlyContinue)) {
    $o = if ($Da) { 'д' } else { Read-Host "Открыть эфир в плеере ($ssylka)? Д/Н" }
    if ($o -match '^[дdДDyY]') {
        Start-Process $mpv.Source -ArgumentList @('--hwdec=auto', '--profile=fast', '"--ytdl-format=best[height<=720]/best"',
            '--geometry=1280x720', '--title=PLUS-EFIR', $ssylka)
        Write-Host 'Плеер открыт (окно PLUS-EFIR): в Live Studio — «Захват окна» → PLUS-EFIR.'
    }
}
Write-Host ('Жду Live Studio, чтобы дать ей высокий приоритет (до {0} мин; Ctrl+C — не ждать)...' -f $(if ($env:LEGCHE_ZHDAT_MIN) { $env:LEGCHE_ZHDAT_MIN } else { 5 }))
$zhdat = 5; if ($env:LEGCHE_ZHDAT_MIN) { $zhdat = [double]$env:LEGCHE_ZHDAT_MIN }   # проверка — без ожидания
$do = (Get-Date).AddMinutes($zhdat)
$ls = $null
while ((Get-Date) -lt $do) {
    $ls = @(Get-Process | Where-Object { ChastLiveStudio $_ })
    if ($ls.Count) { break }
    Start-Sleep -Seconds 5
}
if ($ls -and $ls.Count) {
    Start-Sleep -Seconds 2                                                     # её помощники стартуют чуть позже
    $ls = @(Get-Process | Where-Object { ChastLiveStudio $_ })
    foreach ($p in $ls) { try { $p.PriorityClass = 'High' } catch { } }
    Write-Host ('Live Studio — высокий приоритет: {0}.' -f ((@($ls | ForEach-Object ProcessName | Select-Object -Unique)) -join ', ')) -ForegroundColor Green
} else { Write-Host 'Live Studio не появилась — запусти её и запусти скрипт ещё раз (он только поднимет приоритет).' }
foreach ($p in @(Get-Process mpv, vlc -ErrorAction SilentlyContinue)) { try { $p.PriorityClass = 'AboveNormal' } catch { } }

Start-Sleep -Seconds 2
Write-Host ''
if ($ram0 -ge 0) { Write-Host ("Было свободно {0} МБ, стало {1} МБ; процессор был занят {2} %, сейчас {3} %." -f $ram0, (Svobodno), $cpu0, (Zagruzka)) -ForegroundColor Green }
$kto = KtoEst 3
if ($kto.Count) { Write-Host ('Больше всего процессора сейчас берут: {0}.' -f (($kto | ForEach-Object { '{0} {1} %' -f $_.Imya, $_.Proc }) -join ', ')) -ForegroundColor Cyan }
Write-Host 'Вернуть всё как было (службы, питание, прозрачность) — та же строка с -Vernut или перезагрузка.'
