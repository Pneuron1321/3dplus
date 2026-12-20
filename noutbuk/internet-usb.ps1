# internet-usb.ps1 — настроить раздачу интернета с айфона ПО КАБЕЛЮ (USB), в обход слабого Wi-Fi ноута.
# Проверит драйвер Apple, при наличии winget поставит его, запустит службу, включит высокую производительность
# и подскажет шаги на телефоне. Запускать с правами администратора (скрипт попросит сам).
# Запуск: powershell -ExecutionPolicy Bypass -File "...\internet-usb.ps1"
#   -Stavit   — поставить драйвер Apple через winget (iTunes, ~200 МБ; качается один раз)
param([switch]$Stavit)

$ErrorActionPreference = 'Continue'

function Est-Admin {
    try { $id=[Security.Principal.WindowsIdentity]::GetCurrent(); return ([Security.Principal.WindowsPrincipal]$id).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator) } catch { return $false }
}

Write-Host ''
Write-Host '=== Интернет с айфона по кабелю (USB) ===' -ForegroundColor Cyan

if (-not (Est-Admin)) {
    Write-Host 'Нужны права администратора — перезапускаю (нажми «Да»)...' -ForegroundColor Yellow
    $a = @('-NoProfile','-ExecutionPolicy','Bypass','-File',('"'+$PSCommandPath+'"'))
    if ($Stavit) { $a += '-Stavit' }
    try { Start-Process powershell -Verb RunAs -ArgumentList $a } catch { Write-Host 'Прав не дали.' -ForegroundColor Red }
    return
}

# 1) высокая производительность питания
try { powercfg -setactive SCHEME_MIN 2>$null; Write-Host '1) Питание: высокая производительность.' -ForegroundColor Green } catch {}

# 2) драйвер Apple (служба Apple Mobile Device Service ставится вместе с iTunes / Apple Devices)
$sluzhba = Get-Service -Name 'Apple Mobile Device Service' -ErrorAction SilentlyContinue
if ($sluzhba) {
    Write-Host '2) Драйвер Apple уже стоит.' -ForegroundColor Green
    if ($sluzhba.Status -ne 'Running') { try { Start-Service $sluzhba; Write-Host '   Запустил службу Apple.' -ForegroundColor Green } catch { Write-Host '   Службу запустить не вышло: ' $_.Exception.Message -ForegroundColor DarkYellow } }
} else {
    Write-Host '2) Драйвера Apple нет (без него Windows не увидит айфон как модем).' -ForegroundColor Yellow
    $winget = Get-Command winget -ErrorAction SilentlyContinue
    if ($Stavit -and $winget) {
        Write-Host '   Ставлю iTunes через winget (~200 МБ, это один раз)...' -ForegroundColor Cyan
        winget install -e --id Apple.iTunes --accept-source-agreements --accept-package-agreements
        $sluzhba = Get-Service -Name 'Apple Mobile Device Service' -ErrorAction SilentlyContinue
        if ($sluzhba) { try { Start-Service $sluzhba -ErrorAction SilentlyContinue } catch {}; Write-Host '   Готово, драйвер Apple появился.' -ForegroundColor Green }
        else { Write-Host '   После установки службу не вижу — возможно, нужен перезапуск ноутбука.' -ForegroundColor Yellow }
    } elseif ($winget) {
        Write-Host '   Поставить автоматически: запусти этот скрипт с ключом -Stavit' -ForegroundColor Cyan
        Write-Host '   (или вручную: установи iTunes / приложение «Apple Devices» из Microsoft Store).' -ForegroundColor DarkGray
    } else {
        Write-Host '   winget не найден — установи iTunes или «Apple Devices» (Microsoft Store) вручную.' -ForegroundColor DarkGray
    }
}

# 3) есть ли уже сетевой адаптер Apple (USB-модем)
$apple = $null
try { $apple = Get-NetAdapter -ErrorAction SilentlyContinue | Where-Object { $_.InterfaceDescription -match 'Apple|iPhone' } } catch {}
Write-Host ''
if ($apple) {
    foreach ($a in $apple) { Write-Host ('3) Вижу адаптер айфона: ' + $a.Name + ' — ' + $a.Status) -ForegroundColor Green }
} else {
    Write-Host '3) Адаптер айфона пока не вижу — подключи телефон и выполни шаги ниже.' -ForegroundColor Yellow
}

Write-Host ''
Write-Host '=== Что сделать на телефоне ===' -ForegroundColor Cyan
Write-Host '1) Воткни айфон в ноут кабелем.'
Write-Host '2) На айфоне: Настройки → Режим модема → включить.'
Write-Host '3) На вопрос «Доверять этому компьютеру?» — нажми ДОВЕРЯТЬ (и код-пароль, если спросит).'
Write-Host '4) В Windows появится подключение «Apple Mobile Device Ethernet» — интернет пойдёт по кабелю.'
Write-Host '5) Проверь скорость: запусти рядом skorost.ps1 — отдача должна вырасти.'
Write-Host ''
Write-Host 'Wi-Fi «режим совместимости» на айфоне по кабелю не нужен — можно выключить.' -ForegroundColor DarkGray
try { Read-Host 'Нажми Enter, чтобы закрыть' | Out-Null } catch {}
