# API contract v1

Đây là hợp đồng mục tiêu để mobile/backend triển khai cùng nhau. Chưa có endpoint production được triển khai từ bộ tài liệu này.

## 1. Quy ước

- Base URL release: `https://<tên-miền-thật>/v1`; host là cấu hình build, không phải ô nhập trong app.
- HTTPS bắt buộc ở staging/release. HTTP local chỉ cho debug.
- JSON UTF-8, snake_case. Timestamp API dùng ISO-8601 UTC; mapper đổi sang epoch milliseconds khi lưu SQLite.
- Request ID UUID do backend tạo và trả ở `X-Request-ID` lẫn body.
- AI endpoints yêu cầu `Authorization: Bearer <Firebase ID token>` và `Idempotency-Key: <UUID>`.
- `X-Firebase-AppCheck` bắt buộc khi mở beta công khai; debug token chỉ trong môi trường dev. Xác minh server bằng Admin SDK hỗ trợ runtime đã chọn.
- Backend xác minh chữ ký/issuer/audience/expiry, kiểm tra tài khoản bị vô hiệu hóa/thu hồi bằng SDK và yêu cầu email đã xác minh cho tác vụ AI.
- Không nhận UID hay role từ request body làm căn cứ phân quyền.

Tham khảo [Firebase ID token verification](https://firebase.google.com/docs/auth/admin/verify-id-tokens) và [App Check custom backend](https://firebase.google.com/docs/app-check/custom-resource-backend). Auth nhận diện người dùng; App Check bổ sung tín hiệu nguồn app, không thay auth/quota và không bảo đảm chặn mọi abuse.

## 2. Danh sách endpoint

| Method | Path | Bảo vệ | Mục đích |
|---|---|---|---|
| GET | `/healthz` | Public, rate limit gateway | Liveness, không gọi AI/DB |
| GET | `/readyz` | Chỉ hạ tầng giám sát | Cấu hình và DB sẵn sàng, không gọi AI |
| POST | `/v1/ingredient-recognitions` | Auth + App Check + quota | Nhận diện một ảnh |
| POST | `/v1/recipe-suggestions` | Auth + App Check + quota | Sinh 1–3 công thức |
| GET | `/v1/usage` | Auth + App Check | Lượt dùng của UID hiện tại |

Đăng ký/đăng nhập/reset mật khẩu dùng Firebase SDK; không tạo backend `/login` chuyển tiếp mật khẩu. Yêu thích lưu SQLite, chưa có REST `/favorites` hoặc `/recipes/{id}`. Chi tiết món lấy từ response đang giữ hoặc snapshot đã lưu.

## 3. Nhận diện nguyên liệu

`POST /v1/ingredient-recognitions`, Content-Type `multipart/form-data`.

| Field | Kiểu | Điều kiện |
|---|---|---|
| image | File | Chính xác một file JPEG hoặc PNG |

Giới hạn server: file tối đa 2MiB, request body tối đa 3MiB kể cả multipart, ảnh tối đa 12 megapixel và cạnh tối đa 4096px sau decode. Kiểm tra Content-Length nếu có và giới hạn số byte thực đọc kể cả chunked. Gateway chặn body quá lớn trước parse. Kiểm tra signature, decode, pixel limit, EXIF orientation và tái mã hóa, không chỉ tin MIME/đuôi file.

App thường gửi ảnh đã nén cạnh dài tối đa 1280px. Backend không nhận URL ảnh tùy ý, tránh tải nội dung từ địa chỉ client chỉ định.

Response 200:

```json
{
  "request_id": "1d30321f-e3c3-4bfb-a9c2-d4e5f0c8c1aa",
  "source": "AI_GENERATED",
  "ingredients": [
    {"name": "Trứng", "name_key": "trứng"},
    {"name": "Cà chua", "name_key": "cà chua"}
  ],
  "requires_confirmation": true
}
```

0–20 tên, mỗi tên 1–80 ký tự, không trùng name_key. Danh sách rỗng là kết quả hợp lệ khi không thấy nguyên liệu. Không tạo confidence % tùy ý, không đoán số lượng/độ tươi/tính an toàn. Người dùng xác nhận trước khi gợi ý.

## 4. Gợi ý công thức

`POST /v1/recipe-suggestions`, Content-Type `application/json`. Body tối đa 16KiB.

```json
{
  "ingredients": ["Trứng", "Cà chua"],
  "servings": 2,
  "max_recipes": 3
}
```

- 1–20 tên sau chuẩn hóa, mỗi tên 1–80 ký tự, gộp tên trùng.
- servings 1–6, max_recipes 1–3, số nguyên thực sự; không nhận bool thay integer.
- Ngôn ngữ cố định tiếng Việt trong v1. Unknown field bị từ chối.
- Không nhận system prompt, model, endpoint, API key hoặc hạn mức do client chỉ định.

Response 200, ví dụ rút còn một món hợp lệ:

```json
{
  "request_id": "3951d2fc-14bf-4c30-8a24-68fb0e14d0ee",
  "source": "AI_GENERATED",
  "generated_at": "2026-11-09T03:00:00Z",
  "recipes": [
    {
      "recipe_id": "c3c0948a-986b-48a4-983f-d6d7d1dca6a2",
      "title": "Trứng xào cà chua",
      "cook_time_minutes": 15,
      "servings": 2,
      "ingredients": [
        {"name": "Trứng", "name_key": "trứng", "quantity_text": "3", "unit": "quả", "availability": "AVAILABLE"},
        {"name": "Cà chua", "name_key": "cà chua", "quantity_text": "2", "unit": "quả", "availability": "AVAILABLE"},
        {"name": "Dầu ăn", "name_key": "dầu ăn", "quantity_text": "1", "unit": "thìa canh", "availability": "MISSING"}
      ],
      "steps": [
        {"step_number": 1, "instruction": "Rửa cà chua rồi cắt nhỏ, đập trứng vào bát và đánh đều."},
        {"step_number": 2, "instruction": "Làm nóng dầu, xào cà chua cho mềm rồi cho trứng vào, đảo tới khi trứng chín hoàn toàn."}
      ]
    }
  ]
}
```

Định lượng và thời gian là gợi ý do AI sinh, chưa được kiểm định. `AVAILABLE` chỉ là trùng tên đã xác nhận, không khẳng định đủ lượng hoặc nguyên liệu an toàn.

### Validation kết quả AI

| Thuộc tính | Điều kiện |
|---|---|
| recipes | 1 đến max_recipes; không cố bịa đủ 3 |
| title | 1–120 ký tự sau trim |
| cook_time_minutes | null hoặc integer 1–1440 |
| servings | Bằng khẩu phần đã yêu cầu |
| ingredients | 1–30 dòng, tên/key không trùng |
| quantity_text / unit | Chuỗi tối đa 80 / 30 ký tự, có thể rỗng khi chưa xác định |
| steps | 1–15 dòng, mỗi hướng dẫn 1–500 ký tự |
| step_number | Server đánh số liên tục từ 1 |
| recipe_id | Server tạo UUID, không dùng ID AI tự sinh |

Backend dùng structured output rồi validate lại bằng Pydantic và quy tắc nghiệp vụ. JSON đúng schema không chứng minh công thức đúng thực tế. Tham khảo [Gemini structured output](https://ai.google.dev/gemini-api/docs/structured-output).

`availability` do backend xác định bằng name_key so với input; không tin nhãn có/thiếu từ model. Exact match là AVAILABLE, không match là MISSING. UNKNOWN dự phòng cho dữ liệu chưa phân loại/import; v1 thông thường chỉ trả hai giá trị đầu. Không đoán đồng nghĩa để gắn AVAILABLE khi không chắc.

Không tự sửa nội dung AI sai schema bằng cách điền các dữ kiện không có. Trả lỗi kiểm soát; không retry sinh lại tự động trong MVP để tránh tăng chi phí ngoài reservation.

## 5. Hạn mức

`GET /v1/usage`:

```json
{
  "request_id": "3951d2fc-14bf-4c30-8a24-68fb0e14d0ee",
  "daily_limit_units": 20,
  "used_units": 3,
  "remaining_units": 17,
  "recognition_cost_units": 2,
  "suggestion_cost_units": 1,
  "resets_at": "2026-11-10T00:00:00Z"
}
```

Đây là snapshot để UI hiển thị; không giữ chỗ cho lần gọi sau. Backend quyết định cuối cùng bằng transaction. Không trả thông tin sử dụng của tài khoản khác. Giới hạn toàn dịch vụ có thể từ chối dù UID còn lượt.

## 6. Idempotency và retry

- Mỗi thao tác người dùng tạo UUID mới, giữ lại cho retry cùng payload trong 24 giờ.
- Phạm vi khóa là `(uid, idempotency_key)`; hash bao gồm operation và body đã canonical hóa. Ảnh dùng SHA-256 của file nhận được, không dùng tên file/boundary multipart.
- Cùng key và hash, đã thành công: trả lại status/body cũ, không gọi AI hay trừ lượt AI lần nữa.
- Cùng key khác payload/operation: 409 `IDEMPOTENCY_CONFLICT`.
- Đang chạy: 409 `REQUEST_IN_PROGRESS`, `Retry-After: 2`. App chờ rồi gửi lại cùng key, tối đa 3 lần; không gọi song song.
- Trạng thái UNKNOWN sau deadline/crash: 409 `REQUEST_OUTCOME_UNKNOWN`. Không tự phát sinh request AI mới; UI giải thích và cho người dùng chọn thử lượt mới có thể tốn lượt.
- FAILED lưu status/body trong TTL; retry cùng key nhận lại lỗi đó. Muốn một lượt xử lý mới cần người dùng chủ động gửi key mới.
- Sau TTL, không tiếp tục retry key cũ như thể có bảo đảm chống lặp.

Network timeout ở client không đồng nghĩa backend chưa xử lý. Hủy request ở app cũng không bảo đảm upstream dừng hoặc được hoàn lượt. Không tự enqueue AI trong WorkManager.

401: refresh ID token đúng một lần, gửi lại cùng key/payload. Nếu vẫn thất bại, yêu cầu đăng nhập lại. Không refresh khi 403 email chưa xác minh/App Check sai. Auth SDK quản lý refresh token; không tự lưu token vào SharedPreferences/log.

## 7. Lỗi thống nhất

```json
{
  "request_id": "3951d2fc-14bf-4c30-8a24-68fb0e14d0ee",
  "error": {
    "code": "QUOTA_EXCEEDED",
    "message": "Bạn đã dùng hết lượt hôm nay.",
    "retryable": false,
    "retry_after_seconds": 3600
  }
}
```

| HTTP | code | Hành động UI |
|---|---|---|
| 400 | INVALID_REQUEST | Sửa input |
| 401 | UNAUTHENTICATED | Refresh một lần rồi đăng nhập lại |
| 403 | EMAIL_NOT_VERIFIED / APP_CHECK_FAILED | Xác minh email / thông báo không xác thực được app |
| 409 | IDEMPOTENCY_CONFLICT | Không retry key với body khác |
| 409 | REQUEST_IN_PROGRESS | Chờ Retry-After, cùng key |
| 409 | REQUEST_OUTCOME_UNKNOWN | Chờ hoặc người dùng chủ động tạo lượt mới |
| 413 | PAYLOAD_TOO_LARGE | Chọn ảnh nhỏ hơn |
| 415 | UNSUPPORTED_MEDIA_TYPE | Chọn JPEG/PNG |
| 422 | VALIDATION_ERROR | Hiển thị lỗi trường được phép, không echo ảnh/token |
| 429 | RATE_LIMITED / QUOTA_EXCEEDED | Chờ đến thời điểm cho phép |
| 502 | AI_INVALID_RESPONSE / AI_UPSTREAM_ERROR | Giữ input, thông báo xử lý thất bại |
| 503 | SERVICE_UNAVAILABLE | Không gọi AI khi DB/quota không hoạt động |
| 504 | AI_TIMEOUT | Giữ input; giải thích lượt có thể đã được dùng |
| 500 | INTERNAL_ERROR | Thông báo chung và request_id |

Backend phải override lỗi mặc định của framework để cùng envelope. Không trả stack trace, tên secret, lỗi provider nguyên văn hoặc nội dung input trong message. Gateway có thể trả lỗi không phải JSON; client vẫn phải xử lý được.

## 8. Timeout và giới hạn xử lý

- Provider connect timeout 5 giây, toàn bộ xử lý upstream tối đa 40 giây.
- Backend request deadline 60 giây, nằm dưới gateway timeout cấu hình tối thiểu 70 giây.
- Mobile call timeout 75 giây; nút hủy vẫn hoạt động.
- Số tác vụ AI đang chạy trên mỗi instance: khởi đầu 4, có queue giới hạn; vượt tải trả 503 trước reservation nếu chưa nhận xử lý.
- Output token giới hạn theo model/config sau thử nghiệm; response API tối đa 128KiB.
- Một request AI mới chỉ có một lần gọi provider. Không ẩn retry ở SDK/transport mà chưa tính tác động quota.
- Quota không sẵn sàng: fail closed, không bypass để gọi AI.

## 9. Ranh giới AI

`RecipeAiProvider` cung cấp hai hàm `recognize(image)` và `suggest(ingredients, servings, max_recipes)`.

Prompt hệ thống cố định do backend quản lý. Danh sách và ảnh là dữ liệu, không phải chỉ dẫn. Không bật tool browsing, shell, URL fetch hoặc gọi hàm do model chọn trong MVP. Backend không cho model truy cập database hay bí mật.

Model ID lấy từ môi trường `GEMINI_MODEL`, kiểm chứng còn hỗ trợ ảnh/structured output tại task tích hợp. Không copy model ID cũ từ demo làm cam kết chạy thật. Fake provider bị từ chối khi `APP_ENV=production`.

## 10. Contract dùng chung trong repository

- Pydantic models v1: `backend/app/schemas/v1.py`.
- JSON fixtures dùng chung: `contracts/fixtures/v1/`.
- Backend contract tests: `backend/tests/test_contract_v1.py`.

File trong `valid/` phải được backend chấp nhận và file trong `invalid/` phải bị từ chối. Android phải chạy cùng bộ fixture khi DTO/parser được triển khai ở Issue #11; đến lúc đó chưa được tuyên bố đã có parity Android. Khi thay đổi field, giới hạn hoặc enum, Pull Request phải cập nhật đồng thời tài liệu, model và fixture tương ứng. Fixtures chỉ kiểm tra cấu trúc JSON; không thay thế integration test endpoint, Firebase hoặc AI live.
