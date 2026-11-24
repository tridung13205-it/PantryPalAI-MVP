# Báo cáo đồ án PantryPal AI

## Thông tin đề tài

**Tên đề tài:** PantryPal AI – Ứng dụng Android gợi ý món ăn từ nguyên liệu có sẵn  
**Nền tảng:** Android native Java, FastAPI, Firebase, PostgreSQL, SQLite và Gemini  
**Mục tiêu:** Hỗ trợ người dùng nhập hoặc chụp ảnh nguyên liệu, nhận gợi ý món ăn và xem lại lịch sử khi không có mạng.

## 1 Giới thiệu

Nhiều người có nguyên liệu trong bếp nhưng khó quyết định nên nấu món gì. Việc tìm công thức thủ công mất thời gian và thường yêu cầu người dùng phải biết trước tên món. PantryPal AI giải quyết vấn đề này bằng cách cho phép nhập danh sách nguyên liệu hoặc chọn và chụp ảnh nguyên liệu. Backend sử dụng mô hình AI để nhận diện nguyên liệu và tạo gợi ý công thức tiếng Việt. Ứng dụng lưu kết quả trên thiết bị để người dùng xem lại, đánh dấu yêu thích và nhận gợi ý cục bộ khi mất kết nối.

Phạm vi bản MVP tập trung vào một luồng sử dụng hoàn chỉnh: xác thực người dùng, nhập hoặc chụp ảnh nguyên liệu, xác nhận dữ liệu, nhận 1–3 công thức, xem chi tiết và lưu lịch sử. Các chức năng triển khai tự động staging và tối ưu giao diện nâng cao nằm ngoài phạm vi bản nộp.

## 2 Yêu cầu hệ thống

### 2.1 Yêu cầu chức năng

1. Người dùng có thể đăng ký, đăng nhập, đặt lại mật khẩu và xác minh email bằng Firebase Authentication.
2. Người dùng có thể nhập 1–20 nguyên liệu và chọn số khẩu phần.
3. Người dùng có thể chọn ảnh từ thư viện hoặc chụp ảnh bằng camera.
4. Ảnh được xoay theo EXIF, thu nhỏ và loại metadata trước khi tải lên.
5. Backend xác thực Firebase ID token và App Check token.
6. Backend áp dụng quota và idempotency trước khi gọi Gemini.
7. Hệ thống trả 1–3 công thức tiếng Việt gồm nguyên liệu, các bước và thời gian nấu.
8. Ứng dụng lưu lịch sử công thức trong SQLite theo từng tài khoản.
9. Người dùng có thể tìm kiếm, xem, xóa lịch sử và đánh dấu món yêu thích.
10. Khi không có mạng, ứng dụng có thể xếp hạng lại các công thức đã lưu dựa trên nguyên liệu hiện tại.

### 2.2 Yêu cầu phi chức năng

- Không lưu API key, token, ảnh gốc hoặc prompt trong mã nguồn và cơ sở dữ liệu.
- Mọi truy vấn dữ liệu cục bộ phải lọc theo `owner_uid`.
- Request AI có khóa idempotency để không gọi nhà cung cấp hai lần khi retry.
- Ảnh tải lên tối đa 2 MiB, tối đa 12 megapixel và mỗi cạnh tối đa 4096 pixel.
- Request nhập tay tối đa 16 KiB; request multipart ảnh tối đa 3 MiB.
- Backend chuẩn hóa lỗi theo cùng một error envelope và trả `request_id` để truy vết.

## 3 Kiến trúc hệ thống

Hệ thống gồm ba lớp chính.

### 3.1 Ứng dụng Android

Ứng dụng sử dụng Java 17, XML, ViewModel và LiveData. Retrofit và Moshi chịu trách nhiệm gọi API và ánh xạ contract. Firebase Auth cung cấp ID token; Firebase App Check cung cấp token chứng minh request đến từ ứng dụng hợp lệ. SQLite lưu lịch sử, yêu thích và snapshot công thức.

### 3.2 Backend FastAPI

FastAPI cung cấp các endpoint xác thực, quota, gợi ý công thức và nhận diện nguyên liệu từ ảnh. Backend kiểm tra dữ liệu đầu vào, xác thực token, tạo reservation trong PostgreSQL, gọi Gemini ngoài transaction và lưu kết quả để replay khi client retry.

### 3.3 Lưu trữ

- PostgreSQL lưu idempotency request và usage counter dùng chung cho nhiều backend worker.
- SQLite lưu dữ liệu riêng trên thiết bị gồm session, input, recipe, ingredient, step, favorite và liên kết session–recipe.
- Firebase quản lý tài khoản người dùng và xác minh email.

## 4 Thiết kế dữ liệu

SQLite sử dụng bảy bảng chính. Mỗi bản ghi thuộc người dùng đều chứa `owner_uid`. Khóa ngoại kép giúp ngăn truy cập chéo tài khoản ngay ở tầng SQL. Khi xóa lịch sử, hệ thống giữ lại recipe đã yêu thích và chỉ xóa snapshot mồ côi không còn liên kết.

PostgreSQL sử dụng hai bảng:

- `ai_requests`: lưu khóa idempotency, UID, loại thao tác, hash request, trạng thái, response và thời hạn.
- `usage_counters`: lưu quota toàn hệ thống theo ngày, quota người dùng theo ngày và số request người dùng theo phút.

Reservation và cập nhật quota nằm trong cùng transaction. Backend khóa counter theo thứ tự cố định để tránh deadlock.

## 5 Các luồng chính

### 5.1 Luồng nhập tay

1. Người dùng nhập nguyên liệu và số khẩu phần.
2. Ứng dụng chuẩn hóa và hiển thị màn xác nhận.
3. Ứng dụng lấy Firebase ID token, App Check token và tạo `Idempotency-Key`.
4. Backend xác thực, giữ quota và gọi Gemini đúng một lần.
5. Backend kiểm tra structured output và tự tạo các field như UUID, `name_key` và `availability`.
6. Android hiển thị kết quả và lưu SQLite bằng transaction.

### 5.2 Luồng ảnh

1. Người dùng chọn ảnh hoặc mở camera bằng FileProvider.
2. Android đọc kích thước, xoay theo EXIF, thu nhỏ cạnh dài tối đa 1280 pixel và ghi file cache JPEG.
3. Ứng dụng hiển thị preview và chỉ tải lên sau khi người dùng xác nhận.
4. Backend kiểm tra multipart, chữ ký JPEG/PNG, MIME, kích thước byte, kích thước ảnh và metadata.
5. Gemini trả danh sách 0–20 nguyên liệu; backend chuẩn hóa và loại trùng.
6. Người dùng chỉnh sửa danh sách nhận diện rồi chuyển sang luồng gợi ý món ăn.

### 5.3 Luồng offline

Ứng dụng tải candidate theo UID bằng truy vấn batch, không gọi HTTP và không tạo lịch sử mới. Điểm xếp hạng kết hợp độ phủ của công thức và độ phủ input. Kết quả mang nguồn `LOCAL_HISTORY`, hiển thị nguyên liệu đã có và nguyên liệu còn thiếu theo input hiện tại.

## 6 Bảo mật và độ tin cậy

- Firebase ID token bảo vệ danh tính; email phải được xác minh trước khi dùng AI online.
- App Check bảo vệ endpoint AI khỏi client không hợp lệ.
- API key Gemini chỉ tồn tại trong biến môi trường backend.
- Backend tắt tools, automatic continuation và retry ẩn của SDK Gemini.
- Mỗi logical request chỉ gọi provider một lần; retry cùng khóa trả lại kết quả đã lưu.
- Callback Android dùng generation token để bỏ request cũ sau cancel, logout hoặc đổi tài khoản.
- Ảnh được làm sạch metadata; backend không lưu hoặc log ảnh/base64.

## 7 Kiểm thử

Các nhóm kiểm thử đã thực hiện gồm:

- Contract test cho request, response và error envelope.
- Unit test cho Firebase Auth, App Check, quota window và idempotency.
- PostgreSQL integration test cho race cùng khóa, quota overflow, rollback và cleanup TTL.
- SQLite/Robolectric test cho migration, owner isolation, transaction history và favorite retention.
- Unit test cho offline ranking, wildcard search, pagination và stale callback.
- Test validator ảnh bằng ảnh synthetic, gồm MIME giả, ảnh lỗi, pixel/cạnh vượt giới hạn và EXIF.
- Android build, lint và unit test cho các nhánh chức năng chính.

Các bài test live Firebase, App Check và Gemini cần cấu hình tài khoản thật nên được tách khỏi CI để tránh lộ secret và phát sinh chi phí.

## 8 Kết quả đạt được

Bản MVP đã có các thành phần chính để trình diễn:

- Đăng ký và đăng nhập Firebase.
- Nhập tay nguyên liệu và gọi API gợi ý món.
- Chọn ảnh hoặc chụp ảnh, xem preview và gửi nhận diện.
- Xác nhận nguyên liệu nhận diện rồi chuyển sang luồng gợi ý.
- Lưu lịch sử SQLite theo tài khoản.
- Xem món yêu thích và gợi ý từ lịch sử khi offline.
- Backend có quota, idempotency, structured output và kiểm soát lỗi.

APK debug đã được build thành công trong worktree tính năng ảnh. Luồng live phụ thuộc vào `google-services.json`, App Check debug token, PostgreSQL và các biến môi trường Gemini/backend.

## 9 Hạn chế

- Giao diện tập trung vào khả năng demo, chưa tối ưu thẩm mỹ và accessibility đầy đủ.
- Chưa có backend staging tự động; bản demo có thể chạy backend trên máy và dùng emulator truy cập `10.0.2.2`.
- Chưa có instrumentation test trên thiết bị thật cho toàn bộ luồng camera–AI.
- Gemini có thể trả kết quả phụ thuộc chất lượng ảnh và mô hình được cấu hình.

## 10 Hướng phát triển

- Hoàn thiện staging HTTPS và pipeline deploy tự động.
- Bổ sung monitoring quota, latency và tỷ lệ lỗi AI.
- Cải thiện giao diện bằng Navigation Component và RecyclerView chuyên biệt.
- Thêm cache ảnh an toàn, crop ảnh và hướng dẫn chụp rõ nguyên liệu.
- Mở rộng bộ dữ liệu kiểm thử với nhiều điều kiện ánh sáng và món ăn Việt Nam.

## 11 Kết luận

PantryPal AI chứng minh được một kiến trúc MVP kết hợp Android, Firebase, FastAPI, Gemini và hai tầng lưu trữ. Hệ thống giải quyết luồng từ nguyên liệu đến công thức, đồng thời duy trì khả năng truy vết, quota, idempotency và tách dữ liệu theo tài khoản. Bản hiện tại phù hợp để trình diễn chức năng cốt lõi và làm nền cho bản triển khai production sau đồ án.

