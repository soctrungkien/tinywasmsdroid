#requires -Version 5.1
<#
.SYNOPSIS
Build the TinyWasmDroid static site (dist/) from Windows through WSL2.

.DESCRIPTION
Runs scripts/build-web.sh inside the chosen WSL distribution. The Linux
toolchain and system image are expected to be set up as described in
README.md ("Building from source").

.PARAMETER Distro
Name of the WSL distribution to use. Defaults to $env:TINYWASM_WSL_DISTRO or
"archlinux".

.EXAMPLE
.\scripts\build.ps1
#>
param(
    [string]$Distro = $(if ($env:TINYWASM_WSL_DISTRO) { $env:TINYWASM_WSL_DISTRO } else { "archlinux" })
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

if (-not (Get-Command wsl.exe -ErrorAction SilentlyContinue)) {
    throw "wsl.exe was not found. Install WSL2 and a Linux distribution first."
}

$wslRoot = (& wsl.exe -d $Distro -- wslpath -a ($root -replace '\\', '/') 2>$null | Out-String).Trim()
if ($LASTEXITCODE -ne 0 -or -not $wslRoot) {
    throw "Could not reach WSL distribution '$Distro'. Check 'wsl -l -v' or pass -Distro <name>."
}

& wsl.exe -d $Distro -- bash -c "cd '$wslRoot' && bash scripts/build-web.sh"
if ($LASTEXITCODE -ne 0) {
    throw "Build failed with exit code $LASTEXITCODE."
}
Write-Host "Site built in $root\dist" -ForegroundColor Green
