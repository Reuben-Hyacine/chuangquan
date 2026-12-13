@echo off
rem ASCII only on purpose: cmd.exe misreads UTF-8 Chinese in .cmd files.
chcp 65001 >nul
echo Stopping backend on port 8080 ...
powershell -NoProfile -Command "$c = Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue; if ($c) { $c | ForEach-Object { Stop-Process -Id $_.OwningProcess -Force -ErrorAction SilentlyContinue }; Write-Host 'Stopped.' -ForegroundColor Green } else { Write-Host 'Nothing is listening on 8080.' -ForegroundColor Yellow }"
echo.
pause
