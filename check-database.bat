@echo off
cd /d "%~dp0"
if not exist "dist\DACN.jar" (
    call build.bat
    if errorlevel 1 exit /b 1
)
java -cp "dist\DACN.jar;dist\lib\*" dacn.DatabaseCheck
pause
