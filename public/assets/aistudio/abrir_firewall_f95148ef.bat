@echo off
setlocal EnableExtensions
title Nexo Contable Pro - Firewall
color 0B

rem Se auto-eleva a administrador si hace falta (UAC de Windows).
net session >nul 2>&1
if not "%errorlevel%"=="0" (
    echo Solicitando permisos de administrador...
    powershell -NoProfile -ExecutionPolicy Bypass -Command "Start-Process -FilePath '%~f0' -Verb RunAs"
    exit /b
)

echo ================================================
echo    NEXO CONTABLE PRO - PUERTOS EN EL FIREWALL
echo ================================================
echo.
echo Eliminando reglas antiguas (puerto 8787 y nombres previos)...
netsh advfirewall firewall delete rule name="Nexo Pro TCP" >nul 2>&1
netsh advfirewall firewall delete rule name="Nexo Pro UDP" >nul 2>&1
netsh advfirewall firewall delete rule name="Nexo Pro mDNS" >nul 2>&1
netsh advfirewall firewall delete rule name="Nexo Pro HTTP 8765" >nul 2>&1
netsh advfirewall firewall delete rule name="Nexo Pro Descubrimiento 8788" >nul 2>&1
netsh advfirewall firewall delete rule name=all protocol=TCP localport=8787 >nul 2>&1

echo Creando reglas para la API (TCP 8765) y el descubrimiento (UDP 8788)...
netsh advfirewall firewall add rule name="Nexo Pro HTTP 8765" dir=in action=allow protocol=TCP localport=8765 profile=any
netsh advfirewall firewall add rule name="Nexo Pro Descubrimiento 8788" dir=in action=allow protocol=UDP localport=8788 profile=any

echo.
echo Reglas activas:
netsh advfirewall firewall show rule name="Nexo Pro HTTP 8765"
netsh advfirewall firewall show rule name="Nexo Pro Descubrimiento 8788"

echo.
echo Listo. La APK puede conectar desde la red local (Wi-Fi) usando la
echo direccion IP:puerto que muestra el panel de Nexo Contable Pro.
echo.
pause
