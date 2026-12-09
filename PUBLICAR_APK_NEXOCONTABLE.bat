

@echo off
setlocal EnableExtensions
title PUBLICADOR APK - NEXOCONTABLE

color 0B

REM REPOSITORIO: SOLO USUARIO/REPOSITORIO, SIN HTTPS
set "REPO=danielgarciapino98/NEXOCONTABLE_PRO_DESCARGAS"
set "APK=%~dp0app\build\outputs\apk\debug\app-debug.apk"
set "GRADLE=%~dp0app\build.gradle.kts"
set "FINAL_NAME=app-debug.apk"
set "ASSETS_JSON=%TEMP%\nexo_assets.json"

echo.
echo ================================================
echo          PUBLICADOR APK - NEXOCONTABLE
echo ================================================
echo.

echo [1/10] Comprobando APK...

if not exist "%APK%" (
    echo ERROR: No se encuentra el APK:
    echo %APK%
    pause
    exit /b 1
)

for /f %%S in ('powershell -NoProfile -Command "(Get-Item -LiteralPath '%APK%').Length"') do set "APK_SIZE=%%S"

echo APK encontrado: %APK_SIZE% bytes.
echo.

echo [2/10] Detectando versionCode...

if not exist "%GRADLE%" (
    echo ERROR: No se encuentra app\build.gradle.kts
    pause
    exit /b 1
)

for /f "delims=" %%V in ('powershell -NoProfile -Command "$c=Get-Content -Raw -LiteralPath '%GRADLE%'; if($c -match 'versionCode\s*=\s*(\d+)'){ $Matches[1] }"') do set "VERSION=%%V"

if not defined VERSION (
    echo ERROR: No se pudo detectar versionCode.
    pause
    exit /b 1
)

set "TAG=v%VERSION%"
set "TEMP_NAME=app-debug-upload-v%VERSION%.apk"

echo Version: %VERSION%
echo Release: %TAG%
echo.

echo [3/10] Comprobando GitHub CLI...

where gh >nul 2>&1
if errorlevel 1 (
    echo ERROR: GitHub CLI no esta instalado.
    pause
    exit /b 1
)

gh auth status >nul 2>&1
if errorlevel 1 (
    echo ERROR: No estas autenticado en GitHub.
    echo Ejecuta: gh auth login
    pause
    exit /b 1
)

echo Autenticacion correcta.
echo.

echo [4/10] Comprobando repositorio...

gh repo view "%REPO%" --json name >nul 2>&1
if errorlevel 1 (
    echo ERROR: No se puede acceder al repositorio.
    pause
    exit /b 1
)

echo Repositorio disponible.
echo.

echo [5/10] Comprobando Release...

gh release view "%TAG%" --repo "%REPO%" >nul 2>&1

if errorlevel 1 (
    echo El Release no existe. Creandolo...

    gh release create "%TAG%" --repo "%REPO%" --title "NEXOCONTABLE %TAG%" --notes "Actualizacion de NEXOCONTABLE."

    if errorlevel 1 (
        echo ERROR: No se pudo crear el Release.
        pause
        exit /b 1
    )
) else (
    echo Release existente: %TAG%
)

for /f "delims=" %%I in ('gh release view "%TAG%" --repo "%REPO%" --json databaseId --jq ".databaseId"') do set "RELEASE_ID=%%I"

if not defined RELEASE_ID (
    echo ERROR: No se pudo obtener el ID del Release.
    pause
    exit /b 1
)

echo ID del Release: %RELEASE_ID%
echo.

echo [6/10] Obteniendo token de GitHub...

for /f "delims=" %%T in ('gh auth token') do set "TOKEN=%%T"

if not defined TOKEN (
    echo ERROR: No se pudo obtener el token.
    pause
    exit /b 1
)

echo Token obtenido.
echo.

echo [7/10] Comprobando archivo temporal anterior...

call :GET_ASSET "%TEMP_NAME%"

if errorlevel 1 (
    echo ERROR: No se pudieron consultar los archivos del Release.
    pause
    exit /b 1
)

if defined ASSET_ID (
    echo Se encontro un archivo temporal anterior.
    echo Eliminando archivo anterior...

    gh api --method DELETE "repos/%REPO%/releases/assets/%ASSET_ID%"

    if errorlevel 1 (
        echo ERROR: No se pudo eliminar el archivo temporal.
        pause
        exit /b 1
    )

    echo Archivo temporal eliminado.
) else (
    echo No existe archivo temporal anterior.
    echo Continuando sin intentar borrar nada.
)

echo.

echo [8/10] Subiendo APK a GitHub...
echo.
echo No cierres esta ventana durante la subida.
echo.

curl.exe --progress-bar --fail --show-error ^
--connect-timeout 30 --max-time 1800 ^
--speed-time 120 --speed-limit 1 ^
-X POST ^
-H "Authorization: Bearer %TOKEN%" ^
-H "Accept: application/vnd.github+json" ^
-H "Content-Type: application/octet-stream" ^
--data-binary "@%APK%" ^
"https://uploads.github.com/repos/%REPO%/releases/%RELEASE_ID%/assets?name=%TEMP_NAME%"

if errorlevel 1 (
    echo.
    echo ERROR: La subida no se completo.
    echo El Release se conserva para volver a intentarlo.
    pause
    exit /b 1
)

echo.
echo Subida finalizada.
echo.

echo [9/10] Verificando archivo subido...

call :GET_ASSET "%TEMP_NAME%"

if errorlevel 1 (
    echo ERROR: No se pudieron verificar los archivos.
    pause
    exit /b 1
)

if not defined ASSET_ID (
    echo ERROR: GitHub no muestra el APK subido.
    pause
    exit /b 1
)

if not "%ASSET_SIZE%"=="%APK_SIZE%" (
    echo ERROR: El tamano del archivo no coincide.
    echo APK local: %APK_SIZE%
    echo GitHub: %ASSET_SIZE%
    pause
    exit /b 1
)

echo Verificacion correcta.
echo Tamano confirmado: %ASSET_SIZE% bytes.
echo.

echo Eliminando version anterior publicada, si existe...

call :GET_ASSET "%FINAL_NAME%"

if errorlevel 1 (
    echo ERROR: No se pudo consultar el archivo definitivo.
    pause
    exit /b 1
)

if defined ASSET_ID (
    gh api --method DELETE "repos/%REPO%/releases/assets/%ASSET_ID%"

    if errorlevel 1 (
        echo ERROR: No se pudo eliminar el APK anterior.
        echo El APK nuevo permanece subido con nombre temporal.
        pause
        exit /b 1
    )
)

echo Publicando APK con nombre definitivo...

call :GET_ASSET "%TEMP_NAME%"

if errorlevel 1 (
    echo ERROR: No se pudo localizar el APK temporal.
    pause
    exit /b 1
)

if not defined ASSET_ID (
    echo ERROR: No se encontro el APK temporal.
    pause
    exit /b 1
)

gh api --method PATCH "repos/%REPO%/releases/assets/%ASSET_ID%" -f name="%FINAL_NAME%"

if errorlevel 1 (
    echo ERROR: No se pudo cambiar el nombre del APK.
    pause
    exit /b 1
)

echo.

echo [10/10] Publicando Release...

gh api --method PATCH "repos/%REPO%/releases/%RELEASE_ID%" -F draft=false

if errorlevel 1 (
    echo ERROR: No se pudo publicar el Release.
    pause
    exit /b 1
)

echo.
echo ================================================
echo          PUBLICACION COMPLETADA
echo ================================================
echo.
echo Version: %TAG%
echo Archivo: %FINAL_NAME%
echo.
echo Puedes descargarlo desde:
echo https://github.com/%REPO%/releases/tag/%TAG%
echo.
echo ================================================
pause
exit /b 0


:GET_ASSET
set "ASSET_ID="
set "ASSET_SIZE="

gh api "repos/%REPO%/releases/%RELEASE_ID%/assets" > "%ASSETS_JSON%"

if errorlevel 1 exit /b 1

for /f "tokens=1,2 delims=|" %%A in ('powershell -NoProfile -Command "$a=Get-Content -Raw -LiteralPath '%ASSETS_JSON%' | ConvertFrom-Json; $x=$a | Where-Object { $_.name -eq '%~1' } | Select-Object -First 1; if($x){Write-Output ($x.id.ToString() + '|' + $x.size.ToString())}"') do (
    set "ASSET_ID=%%A"
    set "ASSET_SIZE=%%B"
)

exit /b 0
