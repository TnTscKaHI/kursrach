@echo off
setlocal
cd /d "%~dp0"

if exist "%LOCALAPPDATA%\Programs\Python\Python313\python.exe" (
    "%LOCALAPPDATA%\Programs\Python\Python313\python.exe" -m uvicorn backend.main:app --host 0.0.0.0 --port 8000 --reload
    exit /b %errorlevel%
)

py -3 -m uvicorn backend.main:app --host 0.0.0.0 --port 8000 --reload
