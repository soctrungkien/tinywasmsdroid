# TinyWasmDroid (c) 2027 Hihi — MIT.
# One-command helper launcher for Windows PowerShell. Downloads the helper
# from GitHub into a local cache and runs it, fetching portable Python if
# Python is not installed. No project checkout needed.
$ErrorActionPreference = 'Stop'
$base = 'https://raw.githubusercontent.com/soctrungkien/tinywasmsdroid/main/helper'
$dir = Join-Path $env:LOCALAPPDATA 'TinyWasmDroid\helper'
New-Item -ItemType Directory -Force -Path $dir | Out-Null
$script = Join-Path $dir 'tinywasm-helper.py'
Invoke-WebRequest -UseBasicParsing -Uri "$base/tinywasm-helper.py" -OutFile $script

$cmd = Get-Command py, python, python3 -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $cmd) {
    $ver = '3.12.9'
    $pydir = Join-Path $dir "python-$ver"
    $exe = Join-Path $pydir 'python.exe'
    if (-not (Test-Path $exe)) {
        Write-Host 'Python not found; downloading portable Python...'
        $zip = Join-Path $dir "python-$ver-embed-amd64.zip"
        Invoke-WebRequest -UseBasicParsing -Uri "https://www.python.org/ftp/python/$ver/python-$ver-embed-amd64.zip" -OutFile $zip
        New-Item -ItemType Directory -Force -Path $pydir | Out-Null
        Expand-Archive -Force -Path $zip -DestinationPath $pydir
        Remove-Item $zip -Force
    }
    & $exe $script @args
    exit $LASTEXITCODE
}
Write-Host 'TinyWasmDroid helper: http://127.0.0.1:8765/health'
& $cmd.Source $script @args
exit $LASTEXITCODE
