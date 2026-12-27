@echo off
set APP_HOME=%~dp0
where gradle >nul 2>nul
if %ERRORLEVEL% EQU 0 (
    gradle %*
    exit /b %ERRORLEVEL%
)
echo Instala Gradle 8.9 o abre el proyecto en Android Studio.
exit /b 1
