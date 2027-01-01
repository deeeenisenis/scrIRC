@echo off
setlocal EnableExtensions
cd /d "%~dp0"

rem Windows forbids "/" and ":" in folder names, so DD/MM/YY HH:MinMin is
rem stored as DD-MM-YY HH.MinMin.
for /f "usebackq delims=" %%I in (`powershell -NoProfile -Command "Get-Date -Format 'dd-MM-yy HH.mm'"`) do set "STAMP=%%I"
if not defined STAMP (
    echo Failed to get date and time.
    exit /b 1
)

set "DEST=%USERPROFILE%\%STAMP%"
echo Backing up project to "%DEST%" ...
if not exist "%DEST%" mkdir "%DEST%"

robocopy "%~dp0." "%DEST%" /E /NFL /NDL /NJH /NJS /NP /R:1 /W:1 /XD build .gradle .kotlin captures .cxx /XF *.log *.tmp *.bak *.iml Thumbs.db desktop.ini local.properties >nul
if errorlevel 8 (
    echo Backup failed ^(robocopy error %errorlevel%^).
    pause
    exit /b 1
)

rem Clean junk from the backup: stray root-level .txt notes and temp files anywhere.
del /q "%DEST%\*.txt" >nul 2>&1
for /r "%DEST%" %%F in (*.tmp *.bak *.log Thumbs.db desktop.ini) do del /q "%%F" >nul 2>&1

echo Backup complete: "%DEST%"
pause
endlocal
