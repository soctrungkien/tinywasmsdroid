@echo off
setlocal
where py >nul 2>nul
if not errorlevel 1 goto use_py
where python >nul 2>nul
if not errorlevel 1 goto use_python
echo Python 3 is needed to run the TinyWasmDroid host helper.
echo Install Python 3 from https://www.python.org/downloads/ and run this file again.
pause
exit /b 1

:use_py
py -3 "%~dp0tinywasm-helper.py" %*
exit /b %errorlevel%

:use_python
python "%~dp0tinywasm-helper.py" %*
exit /b %errorlevel%
