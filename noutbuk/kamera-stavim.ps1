# kamera-stavim.ps1 (ТЕСТ) — поставить виртуальную камеру, которую можно выбрать в списке камер Live Studio.
# Ставит OBS Studio 27.2.4 (старая версия под процессор 2011 года) — в ней есть «OBS Virtual Camera».
# Шаг 1 нашей задачи: проверить, ВИДИТ и ВЫБИРАЕТ ли Live Studio эту камеру. Потом заведём в неё картинку со шлема.
# Запуск: powershell -ExecutionPolicy Bypass -File "...\kamera-stavim.ps1"
#   -Versiya "27.2.4"   другая версия OBS (если эта не запустится — попросим постарше/другую камеру)
#   -Pereustanovit      поставить заново, даже если OBS уже есть
param([string]$Versiya = '27.2.4', [switch]$Pereustanovit)

$ErrorActionPreference = 'Stop'

function Est-Admin {
    try {
        $id = [Security.Principal.WindowsIdentity]::GetCurrent()
        return ([Security.Principal.WindowsPrincipal]$id).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
    } catch { return $false }
}

# путь к obs64.exe (стандартные места установки)
function Put-OBS {
    $kand = @(
        (Join-Path $env:ProgramFiles 'obs-studio\bin\64bit\obs64.exe'),
        (Join-Path ${env:ProgramFiles(x86)} 'obs-studio\bin\64bit\obs64.exe')
    )
    foreach ($p in $kand) { if ($p -and (Test-Path $p)) { return $p } }
    return $null
}

function Ssylka-OBS([string]$v) {
    return ('https://github.com/obsproject/obs-studio/releases/download/{0}/OBS-Studio-{0}-Full-Installer-x64.exe' -f $v)
}

Write-Host ''
Write-Host '=== Виртуальная камера для Live Studio (OBS Virtual Camera) ===' -ForegroundColor Cyan

# уже стоит?
$obs = Put-OBS
if ($obs -and -not $Pereustanovit) {
    Write-Host ("OBS уже стоит: " + $obs) -ForegroundColor Green
    Write-Host 'Виртуальная камера уже должна быть в системе. Переходи к проверке ниже.' -ForegroundColor Green
} else {
    # нужен админ для установки
    if (-not (Est-Admin)) {
        Write-Host 'Нужны права администратора — перезапускаю с повышением (нажми «Да» в окне UAC)...' -ForegroundColor Yellow
        $args = @('-NoProfile','-ExecutionPolicy','Bypass','-File',('"' + $PSCommandPath + '"'),'-Versiya',$Versiya)
        if ($Pereustanovit) { $args += '-Pereustanovit' }
        try { Start-Process powershell -Verb RunAs -ArgumentList $args } catch { Write-Host 'Не дали прав администратора — установка невозможна.' -ForegroundColor Red }
        return
    }

    $url = Ssylka-OBS $Versiya
    $tmp = Join-Path $env:TEMP ('obs-' + $Versiya + '-setup.exe')
    Write-Host ("Качаю OBS " + $Versiya + " …") -ForegroundColor Cyan
    Write-Host ("  " + $url) -ForegroundColor DarkGray
    try { [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12 } catch {}
    $ok = $false
    for ($i = 1; $i -le 3 -and -not $ok; $i++) {
        try {
            Invoke-WebRequest -Uri $url -OutFile $tmp -UseBasicParsing -TimeoutSec 600
            if ((Test-Path $tmp) -and ((Get-Item $tmp).Length -gt 20MB)) { $ok = $true }
        } catch { Write-Host ("  попытка " + $i + " не удалась: " + $_.Exception.Message) -ForegroundColor DarkYellow; Start-Sleep -Seconds ($i * 3) }
    }
    if (-not $ok) {
        Write-Host 'Скачать не вышло. Проверь интернет, или скачай установщик руками со страницы obsproject.com и запусти.' -ForegroundColor Red
        return
    }
    Write-Host ("Скачал: " + [Math]::Round((Get-Item $tmp).Length/1MB,1) + " МБ. Ставлю тихо…") -ForegroundColor Cyan
    try {
        $p = Start-Process $tmp -ArgumentList '/S' -Wait -PassThru
        Start-Sleep -Seconds 2
    } catch { Write-Host ('Установщик не запустился: ' + $_.Exception.Message) -ForegroundColor Red; return }

    $obs = Put-OBS
    if ($obs) { Write-Host ("Поставил: " + $obs) -ForegroundColor Green }
    else {
        Write-Host 'После установки obs64.exe не нашёл. Возможно, окно установщика ещё открыто — доведи установку и запусти скрипт снова.' -ForegroundColor Yellow
        return
    }
    try { Remove-Item $tmp -ErrorAction SilentlyContinue } catch {}
}

Write-Host ''
Write-Host '=== Что делать дальше (проверка — та самая, решающая) ===' -ForegroundColor Cyan
Write-Host '1) Открой OBS Studio (ярлык на рабочем столе). Если спросит мастер настройки — выбери'
Write-Host '   «Оптимизировать для виртуальной камеры» или просто закрой мастер.'
Write-Host '2) Справа внизу нажми кнопку «Запустить виртуальную камеру» (Start Virtual Camera).'
Write-Host '   OBS можно свернуть — камера работает, пока OBS открыт.'
Write-Host '3) Переименуй камеру в «OBS VCamera» — запусти рядом лежащий скрипт:'
Write-Host '      powershell -ExecutionPolicy Bypass -File "%USERPROFILE%\Desktop\kamera-pereimenovat.ps1"'
Write-Host '4) В TikTok Live Studio открой список камер — в нём должна появиться «OBS VCamera». ВЫБЕРИ её.'
Write-Host ''
Write-Host '   • Если «OBS VCamera» ЕСТЬ в списке и ВЫБИРАЕТСЯ — путь живой, напиши мне: заведу в неё картинку со шлема.'
Write-Host '   • Если Live Studio снова пишет «Не удалось добавить источник» на камеру — скажи мне, свернём на другой путь.'
Write-Host '   • Если сам OBS не открывается (вылетает сразу) — скажи: процессор старый, поставлю OBS постарее или другую камеру.'
Write-Host ''
try { Read-Host 'Нажми Enter, чтобы закрыть это окно' | Out-Null } catch {}
