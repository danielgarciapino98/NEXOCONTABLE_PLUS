@echo off
:: Configurar idioma español para Git
git config --global i18n.commit.encoding utf-8
git config --global i18n.log.encoding utf-8
set LANG=es_ES.UTF-8

cd /d C:\Users\DANIEL\Documents\Programacion\nexocontablepro\nexo-contable-pro
git remote set-url origin https://github.com/danielgarciapino98/NEXOCONTABLE_PLUS.git
git pull origin master
pause