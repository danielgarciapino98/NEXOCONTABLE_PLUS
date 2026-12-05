@echo off
:: Asegurar que estamos en la rama main (usada por Google AI Studio)
git checkout main 2>nul || git checkout -b main origin/main 2>nul

:: Configurar idioma español para Git
git config --global i18n.commit.encoding utf-8
git config --global i18n.log.encoding utf-8
set LANG=es_ES.UTF-8

cd /d C:\Users\DANIEL\Documents\Programacion\nexocontablepro\nexo-contable-pro
git add .
git commit -m "Actualización de archivos desde Google AI Studio"
git push origin main
pause