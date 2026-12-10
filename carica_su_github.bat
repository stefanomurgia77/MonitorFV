@echo off
chcp 65001 >nul
setlocal enabledelayedexpansion
title MonitorFV - Caricamento automatico su GitHub e Build APK
cd /d "%~dp0"

if not exist "settings.gradle" (
    echo [ERRORE] File settings.gradle non trovato in questa cartella.
    pause
    exit /b 1
)

where git >nul 2>&1
if errorlevel 1 (
    echo [INFO] Git non installato. Installalo con: winget install --id Git.Git -e --source winget
    echo oppure da https://git-scm.com/download/win e poi rilancia questo file.
    pause
    exit /b 1
)

if not exist ".git" (
    git init -b main >nul 2>&1 || (git init && git checkout -b main)
)
git config user.name >nul 2>&1 || git config user.name "MonitorFV"
git config user.email >nul 2>&1 || git config user.email "monitorfv@local"

set "REPO_URL="
for /f "delims=" %%i in ('git remote get-url origin 2^>nul') do set "REPO_URL=%%i"
if "!REPO_URL!"=="" (
    echo Crea un repository VUOTO su https://github.com/new senza README e incolla qui l'URL:
    set /p REPO_URL="URL repository GitHub: "
    if "!REPO_URL!"=="" exit /b 1
    git remote add origin "!REPO_URL!"
)

git add -A
git diff --cached --quiet || git commit -m "Aggiornamento MonitorFV"
git push -u origin main
if errorlevel 1 (
    echo [ERRORE] Push non riuscito. Verifica URL e login GitHub.
    pause
    exit /b 1
)

set "ACTIONS_URL=!REPO_URL!"
if /i "!ACTIONS_URL:~-4!"==".git" set "ACTIONS_URL=!ACTIONS_URL:~0,-4!"
echo Caricamento completato! Apro la pagina Actions...
start "" "!ACTIONS_URL!/actions"
pause
