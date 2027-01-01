@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0run-helper.ps1" %*
exit /b %errorlevel%
