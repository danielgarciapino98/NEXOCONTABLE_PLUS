@echo off
setlocal EnableExtensions
cd /d "%~dp0"
if not exist "app\build.gradle.kts" (
    cd /d "C:\Users\DANIEL\Documents\Programacion\nexocontablepro\nexo-contable-pro"
)

:: Cambiar a la rama main (la que usa Google AI Studio)
git checkout main 2>nul || git checkout -b main origin/main 2>nul

:: Configurar idioma español para Git
git config --global i18n.commit.encoding utf-8
git config --global i18n.log.encoding utf-8
set LANG=es_ES.UTF-8

git remote set-url origin https://github.com/danielgarciapino98/NEXOCONTABLE_PLUS.git
git pull origin main

:: Restaurar debug.keystore en la PC si no existe (es requerido por app\build.gradle.kts y esta ignorado en Git)
if not exist "debug.keystore" (
    if exist "debug.keystore.base64" (
        echo Generando debug.keystore desde debug.keystore.base64...
        powershell -NoProfile -Command "$b64 = (Get-Content -Raw -LiteralPath 'debug.keystore.base64').Trim(); [IO.File]::WriteAllBytes('debug.keystore', [Convert]::FromBase64String($b64))"
    )
)

pause