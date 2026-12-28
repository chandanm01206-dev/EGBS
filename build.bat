@echo off
setlocal
cd /d "%~dp0"

if not exist "out" mkdir "out"
if exist "sources.txt" del "sources.txt"

echo Compiling EBGS Java sources...
for /f "delims=" %%f in ('dir /s /b src\*.java') do (
    set "p=%%f"
    setlocal enabledelayedexpansion
    set "p=!p:\=/!"
    echo "!p!">> sources.txt
    endlocal
)

javac -encoding UTF-8 -cp "lib\*" -d out @sources.txt
set "ERR=%ERRORLEVEL%"
if exist "sources.txt" del "sources.txt"

if not "%ERR%"=="0" (
    echo Compilation failed!
    exit /b %ERR%
)

echo Compilation succeeded. Output written to out\
exit /b 0
