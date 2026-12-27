@echo off
title Inicio automatico - Puente de impresora
powershell -NoProfile -ExecutionPolicy Bypass -Command "$ws = New-Object -ComObject WScript.Shell; $ruta = Join-Path ([Environment]::GetFolderPath('Startup')) 'Puente impresora Obrador Belis.lnk'; $acceso = $ws.CreateShortcut($ruta); $acceso.TargetPath = Join-Path '%~dp0' 'Abrir puente de impresora.bat'; $acceso.WorkingDirectory = '%~dp0'; $acceso.Save(); Write-Host 'Listo: el puente se abrira solo al encender el ordenador.'"
pause
