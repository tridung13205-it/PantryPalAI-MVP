# PantryPal AI MVP

Ứng dụng Android gợi ý món ăn từ nguyên liệu người dùng nhập hoặc chụp ảnh. Hệ thống dùng AI qua backend, lưu lịch sử và có thể gợi ý lại từ các công thức cũ khi mất Internet.

> Trạng thái hiện tại: đã hoàn thành đặc tả kiến trúc và backlog. Chưa có mã ứng dụng production.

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

## Cấu trúc dự kiến

```text
PantryPalAI_MVP/
├─ android/                  # Ứng dụng Android Java
├─ backend/                  # FastAPI, AI adapter, quota
├─ docs/                     # Kiến trúc, API, CSDL, kế hoạch
├─ .github/                  # Issue và pull request templates
├─ CONTRIBUTING.md
└─ README.md
```

Hai thư mục `android/` và `backend/` sẽ được tạo ở milestone Foundation để tránh đưa mã khung chưa được kiểm chứng vào nhánh `main`.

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
