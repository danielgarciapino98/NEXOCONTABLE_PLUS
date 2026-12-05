@echo off
rem Ejecutar como administrador una sola vez.
netsh advfirewall firewall add rule name="Nexo Pro TCP" dir=in action=allow protocol=TCP localport=8787 profile=private
netsh advfirewall firewall add rule name="Nexo Pro UDP" dir=in action=allow protocol=UDP localport=8788 profile=private
netsh advfirewall firewall add rule name="Nexo Pro mDNS" dir=in action=allow protocol=UDP localport=5353 profile=private
pause
