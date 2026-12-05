@echo off
cd /d "%~dp0"
where py >nul 2>nul && (set PY=py -3) || (set PY=python)
if not exist .venv\Scripts\python.exe (
  %PY% -m venv .venv || goto :error
)
if not exist .venv\instalado.ok (
  .venv\Scripts\python.exe -m pip install -r requirements.txt || goto :error
  echo ok> .venv\instalado.ok
)
.venv\Scripts\python.exe run_server.py %*
if errorlevel 1 goto :error
exit /b 0
:error
echo.
echo No se pudo iniciar. Revisa que Python 3.11 o superior este instalado.
pause
exit /b 1
