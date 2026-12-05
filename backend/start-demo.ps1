$ErrorActionPreference = 'Stop'
$previousLocation = Get-Location

try {
    Set-Location $PSScriptRoot

    if (-not (Test-Path '.\.env')) {
        throw 'Thiếu backend/.env. Hãy tạo cấu hình backend trước khi chạy demo.'
    }
    if (-not (Test-Path '.\service-account.json')) {
        throw 'Thiếu backend/service-account.json để xác thực Firebase.'
    }
    if (-not (Test-Path '.\.venv\Scripts\python.exe')) {
        throw 'Thiếu backend/.venv. Hãy cài thư viện từ requirements.lock.'
    }

    docker compose -f .\compose.yaml up -d --wait
    if ($LASTEXITCODE -ne 0) { throw 'Không khởi động được PostgreSQL trong Docker.' }

    .\.venv\Scripts\python.exe -m alembic upgrade head
    if ($LASTEXITCODE -ne 0) { throw 'Migration cơ sở dữ liệu thất bại.' }

    $env:GOOGLE_APPLICATION_CREDENTIALS = (Resolve-Path '.\service-account.json').Path
    Write-Host 'Backend demo: http://127.0.0.1:8001/readyz (keep this window open)'
    .\.venv\Scripts\python.exe -m uvicorn app.main:app --host 0.0.0.0 --port 8001
    if ($LASTEXITCODE -ne 0) { throw 'Backend không khởi động được trên cổng 8001.' }
}
finally {
    Set-Location $previousLocation
}
