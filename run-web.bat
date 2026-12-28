@echo off
setlocal
cd /d "%~dp0"

call "%~dp0build.bat"
if errorlevel 1 exit /b 1

echo.
echo Starting EBGS Web Server on http://localhost:8080 ...
java -cp "out;lib\*" web.WebServer %*
