@echo off
cd /d "%~dp0"
if not exist .venv\Scripts\python.exe py -3 -m venv .venv
.venv\Scripts\python.exe -m pip install -r requirements-dev.txt || exit /b 1
.venv\Scripts\python.exe -m PyInstaller --noconfirm --onefile --name NexoServidor --collect-submodules uvicorn --collect-submodules zeroconf --collect-submodules websockets run_server.py || exit /b 1
echo Listo: dist\NexoServidor.exe
