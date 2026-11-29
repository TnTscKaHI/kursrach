$ErrorActionPreference = "Stop"

$python = Join-Path $env:LOCALAPPDATA "Programs\Python\Python313\python.exe"
if (Test-Path -LiteralPath $python) {
    Set-Location $PSScriptRoot
    & $python -m uvicorn backend.main:app --host 0.0.0.0 --port 8000 --reload
    exit $LASTEXITCODE
}

$pythonCommand = Get-Command py -ErrorAction SilentlyContinue
if ($pythonCommand) {
    Set-Location $PSScriptRoot
    & $pythonCommand.Source -3 -m uvicorn backend.main:app --host 0.0.0.0 --port 8000 --reload
    exit $LASTEXITCODE
}

throw "Python 3 не найден. Установите Python и повторите запуск."
