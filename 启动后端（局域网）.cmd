@echo off
rem ASCII only on purpose: cmd.exe misreads UTF-8 Chinese in .cmd files.
chcp 65001 >nul
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File ".tools\start-backend.ps1" -Lan
