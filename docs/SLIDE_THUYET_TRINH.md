# Kịch bản slide PantryPal AI

## Slide 1 PantryPal AI

**Ứng dụng Android gợi ý món ăn từ nguyên liệu có sẵn**

- Nhập nguyên liệu hoặc chụp ảnh.
- AI nhận diện và đề xuất công thức tiếng Việt.
- Lịch sử và gợi ý cục bộ hỗ trợ khi mất mạng.

**Hình nên dùng:** ảnh chụp màn hình Home của ứng dụng.

**Lời nói:** PantryPal AI giúp người dùng tận dụng nguyên liệu đang có mà không cần biết trước tên món.

## Slide 2 Vấn đề

- Người dùng khó quyết định món ăn từ nguyên liệu có sẵn.
- Tìm công thức thủ công mất thời gian.
- Ứng dụng AI thường phụ thuộc hoàn toàn vào Internet và không quản lý lịch sử theo tài khoản.

**Lời nói:** Nhóm chọn bài toán nhỏ nhưng có luồng sử dụng rõ ràng và đủ để thể hiện mobile, backend, AI, database và bảo mật.

## Slide 3 Phạm vi MVP

- Firebase Authentication và xác minh email.
- Nhập tay hoặc chọn và chụp ảnh nguyên liệu.
- Gợi ý 1–3 công thức bằng Gemini.
- Lưu lịch sử, yêu thích và gợi ý offline.
- Quota và idempotency bảo vệ chi phí AI.

**Hình nên dùng:** ảnh chụp các nút nhập tay, thư viện và camera.

## Slide 4 Kiến trúc hệ thống

```text
Android Java
    | Firebase ID token và App Check
    | HTTPS JSON hoặc multipart
FastAPI backend
    | quota và idempotency
PostgreSQL              Gemini

Android SQLite lưu history và favorite
```

**Lời nói:** PostgreSQL xử lý trạng thái dùng chung phía server; SQLite lưu dữ liệu riêng trên thiết bị để xem lại và dùng offline.

## Slide 5 Luồng nhập tay

1. Nhập nguyên liệu và khẩu phần.
2. Xác nhận input.
3. Gửi token và idempotency key.
4. Backend gọi Gemini đúng một lần.
5. Validate response, hiển thị và lưu lịch sử.

**Hình nên dùng:** ba ảnh Home, Confirm và Results đặt theo thứ tự.

## Slide 6 Luồng chụp ảnh

1. Photo Picker hoặc Camera với FileProvider.
2. Xoay EXIF và thu nhỏ ảnh trước khi tải lên.
3. Backend kiểm tra MIME, chữ ký, byte và kích thước pixel.
4. AI nhận diện 0–20 nguyên liệu.
5. Người dùng chỉnh sửa rồi yêu cầu gợi ý món.

**Hình nên dùng:** preview ảnh và màn xác nhận nguyên liệu.

## Slide 7 Dữ liệu và offline

- SQLite gồm session, input, recipe, ingredient, step, favorite và liên kết.
- Mọi query dùng `owner_uid` để tách tài khoản.
- Offline engine dùng lịch sử cục bộ, không gọi HTTP.
- Kết quả ghi rõ `LOCAL_HISTORY` và nguyên liệu còn thiếu.

**Hình nên dùng:** ảnh màn History hoặc Favorites.

## Slide 8 Bảo mật và độ tin cậy

- Firebase ID token và App Check.
- API key chỉ đặt ở backend.
- Quota theo ngày và request theo phút.
- Idempotency ngăn gọi AI hai lần khi retry.
- Ảnh không được lưu hoặc log; metadata bị loại bỏ.

**Lời nói:** Đây là phần khác biệt giữa một demo gọi AI trực tiếp và một kiến trúc có thể kiểm soát chi phí, dữ liệu và lỗi.

## Slide 9 Kiểm thử và kết quả

- Contract, auth, quota và PostgreSQL concurrency tests.
- SQLite migration, transaction và owner isolation tests.
- Android unit test, lint và debug build.
- Image validator test bằng ảnh synthetic.
- APK debug đã build thành công.

**Hình nên dùng:** ảnh GitHub Actions xanh hoặc màn hình kết quả test local.

## Slide 10 Demo và kết luận

**Demo 3 phút**

1. Đăng nhập.
2. Chụp hoặc chọn ảnh nguyên liệu.
3. Xác nhận nguyên liệu.
4. Nhận gợi ý món và xem chi tiết.
5. Mở lịch sử hoặc thử gợi ý local.

**Kết luận:** PantryPal AI đã hoàn thiện luồng cốt lõi từ nguyên liệu đến công thức, có bảo mật, lịch sử và khả năng offline cho bản MVP.

## Câu hỏi thường gặp

### Vì sao cần backend thay vì gọi Gemini trực tiếp từ Android

Backend giữ API key, kiểm tra token, áp quota, validate response và kiểm soát idempotency. Nếu gọi trực tiếp, API key có thể bị trích xuất khỏi APK và chi phí không được kiểm soát.

### Vì sao dùng cả PostgreSQL và SQLite

PostgreSQL lưu quota/idempotency dùng chung phía server. SQLite lưu history riêng trên thiết bị và hỗ trợ offline.

### Khi AI trả sai thì xử lý thế nào

Backend dùng structured output và Pydantic validation. Output sai schema trả lỗi chuẩn; backend không tự bịa field thiếu hoặc gọi AI lần hai.

### Có lưu ảnh người dùng không

Không. Android dùng file cache tạm; backend xử lý trong request, loại metadata và không lưu ảnh/base64 vào database hoặc log.

### Hạn chế hiện tại

Chưa có staging tự động và instrumentation test đầy đủ trên thiết bị thật. Giao diện ưu tiên chức năng MVP.

