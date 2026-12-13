@echo off
setlocal

set "PROJECT_DIR=D:\work\craft\git\mes"
set "WHEEL=%PROJECT_DIR%\craftstudio_compbus-0.0.1.dev0-py3-none-any.whl"
set "VENV_DIR=%PROJECT_DIR%\.venv"
set "VENV_PYTHON=%VENV_DIR%\Scripts\python.exe"

call :install
set "RESULT=%ERRORLEVEL%"

echo.
if "%RESULT%"=="0" (
    echo [OK] compbus installed and imports verified.
    echo Python: "%VENV_PYTHON%"
) else (
    echo [ERROR] Installation or import check failed. See the output above.
)
echo.
pause
exit /b %RESULT%

:install
if not exist "%WHEEL%" (
    echo [ERROR] Wheel file not found: "%WHEEL%"
    exit /b 1
)

if not exist "%VENV_PYTHON%" (
    where py >nul 2>&1
    if errorlevel 1 (
        python -m venv "%VENV_DIR%"
    ) else (
        py -3 -m venv "%VENV_DIR%"
    )
    if errorlevel 1 exit /b 1
)

"%VENV_PYTHON%" -m pip install "%WHEEL%"
if errorlevel 1 exit /b 1

"%VENV_PYTHON%" -c "from compbus.component.bus import GangingStepDirection; from compbus.parser.svg.bus_svg_parser import BusSvgParser; from compbus.parser.svg.svg_bus_parser import SvgBusParser; print('Import OK:', GangingStepDirection.VERTICAL)"
exit /b %ERRORLEVEL%