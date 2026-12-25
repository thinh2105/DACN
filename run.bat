@echo off
cd /d "%~dp0"
call build.bat
if errorlevel 1 exit /b 1
java -jar "dist\DACN.jar"
if errorlevel 1 pause
