# Phân chia công việc nhóm PantryPal AI MVP

Backlog này giả định nhóm có 3 thành viên. Thay `TV1`, `TV2`, `TV3` bằng tên và GitHub username thực tế sau khi mời collaborator.

## 1. Vai trò chính

| Thành viên | Vai trò chính | Trách nhiệm |
|---|---|---|
| TV1 | Android/UI | Điều hướng, màn hình, camera/photo picker, Retrofit, trạng thái UI |
| TV2 | Backend/AI | FastAPI, Firebase token, quota, Gemini adapter, deploy |
| TV3 | Data/Offline/QA | SQLite, lịch sử/yêu thích, ranking offline, test và bằng chứng demo |

Vai trò là ownership chính, không phải làm việc tách biệt. Contract API cần TV1 và TV2 duyệt; schema và offline cần TV1 và TV3 duyệt.

## 2. Milestone và task

### M1 — Foundation

| ID | Task | Owner | Phụ thuộc | Definition of Done |
|---|---|---|---|---|
| T01 | Khởi tạo Android/backend, cấu hình debug và CI | TV1 + TV2 | — | Clone mới build/test được; không có secret trong Git |
| T02 | Chốt API v1, DTO và fake provider | TV2, review TV1 | T01 | Ví dụ request/response và lỗi có contract test |
| T03 | Tạo SQLite schema 7 bảng và migration test | TV3 | T01 | CRUD, FK, cascade/retention đúng tài liệu |
| T04 | Firebase Auth và vòng đời phiên đăng nhập | TV1, review TV2 | T01 | Đăng ký/đăng nhập/đăng xuất/quên mật khẩu; token được refresh |

### M2 — Online AI flow

| ID | Task | Owner | Phụ thuộc | Definition of Done |
|---|---|---|---|---|
| T05 | Xác thực token, quota và idempotency ở backend | TV2 | T02, T04 | Thiếu/sai token → 401; hết quota → 429; retry không trừ lượt hai lần |
| T06 | Gemini adapter và validation JSON | TV2 | T02, T05 | Key chỉ ở server; timeout/lỗi upstream được chuẩn hóa; response sai schema bị từ chối |
| T07 | Luồng nhập tay → xác nhận → gợi ý → chi tiết | TV1 | T02, T04, T06 | Luồng thật chạy end-to-end; loading/error/retry rõ ràng |
| T08 | Camera/photo picker, nén và upload ảnh | TV1 | T05, T06 | Quyền đúng phiên bản Android; ảnh quá lớn bị chặn; không log dữ liệu ảnh |

### M3 — Offline và dữ liệu cục bộ

| ID | Task | Owner | Phụ thuộc | Definition of Done |
|---|---|---|---|---|
| T09 | Tự lưu lịch sử và snapshot sau AI thành công | TV3 | T03, T07 | Transaction an toàn, tách dữ liệu theo UID, không tạo bản ghi nửa chừng |
| T10 | Thuật toán xếp hạng gợi ý offline | TV3 | T03, T09 | Kết quả xác định, có unit test, hiển thị nguồn `LOCAL_HISTORY` |
| T11 | Màn hình lịch sử, yêu thích và tìm kiếm offline | TV1 + TV3 | T09, T10 | Tắt mạng vẫn xem/tìm/lưu-bỏ lưu; hai tài khoản không thấy dữ liệu nhau |

### M4 — Beta và bảo vệ đồ án

| ID | Task | Owner | Phụ thuộc | Definition of Done |
|---|---|---|---|---|
| T12 | Hoàn thiện UI state, lifecycle và accessibility | TV1 | T07, T08, T11 | Xoay màn hình không gọi AI lại; empty/error states; TalkBack cơ bản |
| T13 | Deploy staging, log an toàn và cấu hình production | TV2 | T05, T06 | API HTTPS công khai; health check; restart không mất quota; không lộ secret |
| T14 | QA regression, APK beta và bằng chứng demo | TV3, cả nhóm hỗ trợ | T12, T13 | Test report, APK, video online/offline, slide và tài liệu khớp sản phẩm |

## 3. Thứ tự dependency

```text
T01 ─┬─> T02 ─> T05 ─> T06 ─┬─> T07 ─┬─> T09 ─> T10 ─> T11 ─> T12 ─> T14
     ├─> T03 ────────────────┘        └─> T08 ────────────────┘
     └─> T04 ─> T05/T07                    T13 ───────────────> T14
```

## 4. Nhịp làm việc đề xuất

- Tuần 1: T01–T04.
- Tuần 2: T05–T08, ưu tiên luồng nhập tay trước camera.
- Tuần 3: T09–T11 và kiểm thử offline.
- Tuần 4: T12–T14, deploy, regression và hoàn thiện báo cáo/slide.

Mỗi ngày cập nhật issue bằng ba dòng: `Đã làm`, `Sẽ làm`, `Đang bị chặn`. Không chuyển sang task phụ thuộc khi task nền chưa đạt Definition of Done.
