# Hướng dẫn làm việc nhóm

## 1. Chuẩn bị

```powershell
git clone <repository-url>
cd PantryPalAI-MVP
git switch main
git pull
```

Không làm trực tiếp trên `main`.

## 2. Nhận task

- Đọc mục tiêu, dependency và Definition of Done trong issue.
- Tự gán assignee trước khi bắt đầu để tránh hai người làm trùng.
- Nếu task đang bị chặn, ghi comment nêu dependency; không tự đổi API/schema.

## 3. Branch và commit

Tên branch:

```text
feature/12-offline-ranking
fix/24-token-refresh
docs/8-api-contract
```

Commit ngắn gọn, có phạm vi:

```text
feat(android): add ingredient confirmation screen
fix(api): return 429 when daily quota is exhausted
test(local): cover offline ranking ties
docs(api): clarify idempotency behavior
```

## 4. Pull request

- Liên kết issue bằng `Closes #<number>`.
- Nêu phần đã làm, cách kiểm thử và ảnh/video nếu thay đổi UI.
- Không trộn refactor ngoài phạm vi.
- Không merge khi build/test thất bại hoặc còn review chưa xử lý.

## 5. Quy tắc hợp đồng

- `docs/API.md` là nguồn chuẩn cho request/response.
- `docs/DATABASE.md` là nguồn chuẩn cho schema và migration.
- Thay đổi contract/schema phải có issue riêng, cập nhật tài liệu trước hoặc cùng PR.
- Dữ liệu gợi ý offline phải có nguồn `LOCAL_HISTORY`; không giả là kết quả AI live.

## 6. Bảo mật

- Dùng `.env.example` cho tên biến, không ghi giá trị bí mật.
- Không commit ảnh người dùng, token Firebase, API key hay log chứa payload ảnh.
- Backend không tin `owner_uid` gửi từ client; UID phải lấy từ token đã xác minh.

## 7. Review tối thiểu

- Tác giả tự kiểm tra diff trước khi mở PR.
- Một người khác review tính đúng, lỗi hồi quy, bảo mật và test.
- Task liên quan API cần Android và Backend cùng xác nhận contract.
