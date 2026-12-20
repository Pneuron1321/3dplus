# kamera-pereimenovat.ps1 (ТЕСТ) — переименовать виртуальную камеру OBS в списке камер на «OBS VCamera».
# Имя камеры хранится в реестре у DirectShow-фильтра OBS (FriendlyName). Запускать ПОСЛЕ того, как в OBS нажата
# кнопка «Запустить виртуальную камеру» хотя бы раз — тогда камера точно зарегистрирована в системе.
# Если после обновления/переустановки OBS имя вернётся к «OBS Virtual Camera» — просто запусти этот скрипт снова.
# Запуск: powershell -ExecutionPolicy Bypass -File "...\kamera-pereimenovat.ps1"
#   -Novoe "OBS VCamera"   другое имя
#   -Staroe "точное имя"   переименовать конкретную камеру по точному имени (если авто-поиск не нашёл)
param([string]$Novoe = 'OBS VCamera', [string]$Staroe)

$ErrorActionPreference = 'Stop'

function Est-Admin {
    try { $id=[Security.Principal.WindowsIdentity]::GetCurrent(); return ([Security.Principal.WindowsPrincipal]$id).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator) } catch { return $false }
}
function Eto-OBS-kamera([string]$fn) {
    if (-not $fn) { return $false }
    if ($Staroe) { return ($fn -eq $Staroe) }
    return ($fn -match '(?i)^obs[\s\-]*(virtual\s*)?cam(era)?$')
}

Write-Host ''
Write-Host '=== Переименовать камеру OBS в списке ===' -ForegroundColor Cyan

if (-not (Est-Admin)) {
    Write-Host 'Нужны права администратора — перезапускаю с повышением (нажми «Да»)...' -ForegroundColor Yellow
    $a = @('-NoProfile','-ExecutionPolicy','Bypass','-File',('"'+$PSCommandPath+'"'),'-Novoe',('"'+$Novoe+'"'))
    if ($Staroe) { $a += @('-Staroe',('"'+$Staroe+'"')) }
    try { Start-Process powershell -Verb RunAs -ArgumentList $a } catch { Write-Host 'Прав не дали — переименование невозможно.' -ForegroundColor Red }
    return
}

# категория «устройства ввода видео» (DirectShow) — в 64- и 32-битном видах реестра
$kat = 'CLSID\{860BB310-5D01-11d0-BD3B-00A0C911CE86}\Instance'
$bazy = @("HKLM:\SOFTWARE\Classes\$kat", "HKLM:\SOFTWARE\Classes\WOW6432Node\$kat")

$pereim = 0; $uzhe = 0; $vseh = 0; $imena = @()
foreach ($b in $bazy) {
    if (-not (Test-Path $b)) { continue }
    foreach ($k in Get-ChildItem $b -ErrorAction SilentlyContinue) {
        $fn = $null
        try { $fn = (Get-ItemProperty -Path $k.PSPath -Name FriendlyName -ErrorAction SilentlyContinue).FriendlyName } catch {}
        if (-not $fn) { continue }
        $vseh++; $imena += $fn
        if ($fn -eq $Novoe) { $uzhe++; continue }
        if (Eto-OBS-kamera $fn) {
            try {
                Set-ItemProperty -Path $k.PSPath -Name FriendlyName -Value $Novoe
                Write-Host ("  переименовал: «" + $fn + "»  →  «" + $Novoe + "»") -ForegroundColor Green
                $pereim++
            } catch { Write-Host ("  не смог переименовать «" + $fn + "»: " + $_.Exception.Message) -ForegroundColor Red }
        }
    }
}

Write-Host ''
if ($pereim -gt 0) {
    Write-Host ("Готово. Переименовано камер: " + $pereim + ". В списке Live Studio теперь — «" + $Novoe + "».") -ForegroundColor Green
    Write-Host 'Если список уже был открыт — закрой и открой его заново (или перезапусти Live Studio).' -ForegroundColor DarkGray
} elseif ($uzhe -gt 0) {
    Write-Host ("Камера уже называется «" + $Novoe + "» — менять нечего.") -ForegroundColor Green
} else {
    Write-Host 'Камеру OBS в системе не нашёл.' -ForegroundColor Yellow
    Write-Host 'Сначала открой OBS и нажми «Запустить виртуальную камеру», потом запусти этот скрипт снова.' -ForegroundColor Yellow
    if ($vseh -gt 0) {
        Write-Host ('Сейчас в системе есть такие камеры: ' + ($imena -join ' | ')) -ForegroundColor DarkGray
        Write-Host 'Если среди них есть нужная, запусти с точным именем: -Staroe "ТОЧНОЕ ИМЯ"' -ForegroundColor DarkGray
    }
}
Write-Host ''
try { Read-Host 'Нажми Enter, чтобы закрыть это окно' | Out-Null } catch {}
