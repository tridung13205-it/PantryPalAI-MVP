# PantryPal AI MVP

Ứng dụng Android gợi ý món ăn từ nguyên liệu người dùng nhập hoặc chụp ảnh. Hệ thống dùng AI qua backend, lưu lịch sử và có thể gợi ý lại từ các công thức cũ khi mất Internet.

> Trạng thái hiện tại: Android đã có Firebase Auth, SQLite/offline engine và luồng nhập tay online; backend đã có auth, quota/idempotency và adapter Gemini trên các PR phụ thuộc.

## Phạm vi MVP

- Android native Java 17, XML, ViewModel/LiveData.
- Đăng ký và đăng nhập bằng Firebase Authentication.
- Nhập tay hoặc chọn/chụp một ảnh nguyên liệu.
- Backend FastAPI xác thực token, áp quota và gọi Gemini qua adapter.
- Lưu lịch sử, yêu thích và snapshot công thức bằng SQLite.
- Khi offline, xếp hạng lại lịch sử cục bộ; không tuyên bố là AI tạo mới.

## Tài liệu chính

1. [Kiến trúc hệ thống và UI](docs/ARCHITECTURE.md)
2. [Database schema](docs/DATABASE.md)
3. [API contract v1](docs/API.md)
4. [Kế hoạch triển khai](docs/IMPLEMENTATION_PLAN.md)
5. [Gợi ý offline từ lịch sử](docs/OFFLINE_RECOMMENDATIONS.md)
6. [Phân chia công việc nhóm](docs/TEAM_TASKS.md)

## Cấu trúc repository

```text
PantryPalAI_MVP/
├─ android/                  # Ứng dụng Android Java
├─ backend/                  # FastAPI, AI adapter, quota
├─ docs/                     # Kiến trúc, API, CSDL, kế hoạch
├─ .github/                  # Issue và pull request templates
├─ CONTRIBUTING.md
└─ README.md
```

## Chạy Android skeleton

Yêu cầu Java 17 và Android SDK 36. Mở thư mục `android/` bằng Android Studio để IDE tự tạo `local.properties`, hoặc cấu hình `sdk.dir` thủ công trên máy cá nhân.

Để bật đăng nhập thật, tạo Android app `vn.edu.pantrypal.mvp` trong Firebase Console, bật Email/Password và đặt `google-services.json` vào `android/app/`. File cấu hình này được `.gitignore` loại khỏi repository.

Debug mặc định gọi `http://10.0.2.2:8000/` trên Android Emulator. Để dùng backend khác, truyền cấu hình build (URL phải kết thúc bằng `/`):

```powershell
.\gradlew.bat :app:assembleDebug -PPANTRYPAL_API_BASE_URL=https://staging.example.com/
```

Đăng ký App Check debug token cho bản debug; bản release dùng Play Integrity và cần URL HTTPS được truyền qua `PANTRYPAL_API_BASE_URL`. Không đặt token, API key hoặc URL bí mật trong source code.

```powershell
cd android
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

APK debug được tạo tại `android/app/build/outputs/apk/debug/`.

## Chạy backend skeleton

Yêu cầu Python 3.11.

```powershell
cd backend
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install --require-hashes -r requirements.lock
Copy-Item .env.example .env
.\.venv\Scripts\python.exe -m uvicorn app.main:app --reload
```

Kiểm tra:

- `GET http://127.0.0.1:8000/healthz`
- Swagger ở `http://127.0.0.1:8000/docs` trong môi trường không phải production.

Chạy kiểm thử backend:

```powershell
.\.venv\Scripts\python.exe -m ruff check .
.\.venv\Scripts\python.exe -m pytest -q
```

## Cách làm việc

1. Chọn issue chưa có người nhận và tự gán assignee.
2. Tạo branch từ `main`: `feature/<issue-number>-ten-ngan`.
3. Mỗi pull request chỉ giải quyết một issue.
4. Không commit API key, `google-services.json`, file `.env` hoặc service-account key.
5. Phải có ít nhất một thành viên khác review trước khi merge.

Chi tiết xem [CONTRIBUTING.md](CONTRIBUTING.md).

## Quy ước trả lời tình huống offline

Không có Internet thì ứng dụng **không thể gọi Gemini để tạo công thức mới**. Ứng dụng vẫn có thể dùng dữ liệu đã lưu để so khớp nguyên liệu hiện tại và gợi ý lại công thức trong lịch sử. UI phải hiển thị rõ nhãn `Gợi ý từ lịch sử trên thiết bị`.

## Bản quyền

Dự án đồ án học tập. Chưa cấp giấy phép tái sử dụng công khai.
