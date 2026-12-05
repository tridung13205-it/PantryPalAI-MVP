# Bản đồ code để thuyết trình PantryPal AI

Ghi chú này áp dụng cho bản làm việc `release-candidate` ngày 25/11/2026. Số dòng có thể thay đổi sau khi sửa code; nếu không tìm đúng dòng, dùng `Ctrl+F` với tên `id`, hàm hoặc chuỗi bên dưới.

## Nói ngắn gọn về FE và BE

**FE (ứng dụng Android):** Hiển thị màn hình, nhận nguyên liệu bằng tay hoặc ảnh, cho người dùng xác nhận, gửi yêu cầu tới backend, hiển thị công thức và lưu lịch sử/yêu thích trong SQLite trên điện thoại.

**BE (FastAPI):** Nhận API request, xác minh Firebase ID token và App Check theo cấu hình, kiểm tra dữ liệu, quota và idempotency, gọi Gemini bằng API key ở máy chủ, kiểm tra đầu ra rồi trả JSON cho Android. PostgreSQL giữ dữ liệu vận hành như quota và trạng thái yêu cầu.

**Dịch vụ ngoài:** Firebase quản lý tài khoản và cung cấp token. Gemini nhận diện nguyên liệu trong ảnh và sinh nội dung công thức. Android không gọi Gemini trực tiếp.

Có thể nói khi mở sơ đồ: “Người dùng thao tác ở Android. App lấy token Firebase và gửi dữ liệu tới FastAPI. Backend kiểm tra quyền, giới hạn lượt, gọi Gemini và trả công thức. App hiển thị kết quả rồi lưu một bản trên máy để xem lại.”

## File FE cần biết

| Khi giảng viên hỏi | File và vị trí hiện tại | Giải thích |
|---|---|---|
| Màn đăng nhập và đăng ký | `android/app/src/main/res/layout/activity_main.xml`, dòng 77 và 171 | XML khai báo các ô nhập, nút và bố cục hai màn. |
| Trang chủ và thao tác ảnh | `activity_main.xml`, dòng 273, 307, 342 và 352 | Tiêu đề, nút chọn ảnh và nút chụp ảnh. |
| Nhập nguyên liệu thủ công | `activity_main.xml`, dòng 378 | `ingredientsInput` nhận tên nguyên liệu. |
| Danh sách và chi tiết món | `activity_main.xml`, dòng 613, 647, 676 và 688 | Vùng kết quả, tên món, nguyên liệu và từng bước nấu. |
| Nút yêu thích | `activity_main.xml`, dòng 694 | Nút trên màn chi tiết công thức. |
| Chữ cố định | `android/app/src/main/res/values/strings.xml`, ví dụ dòng 12, 53, 54, 60 và 69 | Sửa nội dung nhãn, tiêu đề, nút mà không sửa logic Java. |
| Cỡ chữ, ô nhập, nút | `android/app/src/main/res/values/styles.xml`, dòng 3, 9, 27, 45 và 57 | Style dùng chung cho nhiều màn. |
| Màu giao diện | `android/app/src/main/res/values/colors.xml`, dòng 2, 10, 13 và 14 | Màu chính, nền và màu chữ. |
| Chuyển màn và gắn nút | `android/app/src/main/java/vn/edu/pantrypal/MainActivity.java`, dòng 111 và 491 | `bindActions()` gắn sự kiện; `showScreen()` chọn màn. |
| Hiển thị chi tiết món | `MainActivity.java`, dòng 562, 603 và 619 | Tạo các dòng nguyên liệu, bước nấu và đổi trạng thái có/thiếu sang tiếng Việt. |
| Luồng AI và trạng thái | `android/app/src/main/java/vn/edu/pantrypal/ui/suggestion/SuggestionFlowViewModel.java`, dòng 19, 49, 72, 88 và 111 | HOME, CONFIRM, LOADING, RESULTS, DETAIL, ERROR; gửi yêu cầu và chọn món. |
| Ảnh và tối đa 5 ảnh | `android/app/src/main/java/vn/edu/pantrypal/ui/photo/PhotoFlowViewModel.java`, dòng 28, 89 và 146 | Chọn ảnh, chuẩn bị và nhận diện lần lượt. |
| Lịch sử, yêu thích, offline | `android/app/src/main/java/vn/edu/pantrypal/ui/library/LocalLibraryViewModel.java`, dòng 69, 75, 82 và 127 | Đọc lịch sử, tìm yêu thích, gợi ý offline và lưu yêu thích. |
| Xếp hạng món offline | `android/app/src/main/java/vn/edu/pantrypal/recommendation/OfflineRecommendationEngine.java`, dòng 48 và 86 | So khớp nguyên liệu và tính điểm, không gọi Gemini. |

## File BE cần biết

| Khi giảng viên hỏi | File và vị trí hiện tại | Giải thích |
|---|---|---|
| FastAPI khởi tạo ở đâu | `backend/app/main.py`, dòng 37 và 100–103 | Tạo ứng dụng, middleware và đăng ký các API. |
| API gợi ý món | `backend/app/api/suggestions.py`, dòng 16–17 | Endpoint `POST /v1/recipe-suggestions`. |
| API nhận diện ảnh | `backend/app/api/recognitions.py`, dòng 26–27 | Endpoint `POST /v1/ingredient-recognitions`. |
| Xác minh người dùng | `backend/app/auth/dependencies.py`, dòng 29 | Kiểm tra Firebase ID token và email đã xác minh. |
| Điều phối gợi ý món | `backend/app/ai/service.py`, dòng 88 và 178 | Giữ lượt quota, gọi provider, kiểm tra kết quả và bổ sung ID/nhãn nguyên liệu. |
| Gemini gọi ở đâu | `backend/app/ai/gemini.py`, dòng 99, 138, 160 và 178 | `suggest()` tạo công thức; `recognize()` nhận diện ảnh bằng Google GenAI SDK. |
| Quota và chống gọi trùng | `backend/app/policy/reservation.py`, dòng 106, 163 và 268 | `reserve()`, `complete()` và trừ hạn mức trong PostgreSQL. |

## Khi bị yêu cầu sửa code trực tiếp

1. **Đổi chữ trên nút/tiêu đề:** tìm tên string trong `strings.xml`, ví dụ `home_greeting` ở dòng 12. Sửa giá trị trong thẻ `<string>`.
2. **Đổi kích thước hoặc màu `TextView`:** tìm `id` hoặc chữ trong `activity_main.xml`. Nếu muốn áp dụng đồng loạt, sửa style trong `styles.xml` hoặc màu trong `colors.xml`.
3. **Đổi chữ theo dữ liệu chạy:** tìm `binding.<id>.setText(...)` trong `MainActivity.java`. Ví dụ chi tiết món được dựng ở `renderSuggestionDetail()` dòng 562.
4. **Đổi logic gợi ý:** mở `SuggestionFlowViewModel.java` ở FE hoặc `service.py` ở BE, tùy thay đổi nằm trước hay sau API.
5. Sau một thay đổi nhỏ, bấm **Run** trong Android Studio để kiểm tra trên máy ảo/điện thoại. Nếu sửa backend, khởi động lại FastAPI và gọi lại endpoint. Tránh chỉnh API key hoặc file cấu hình bí mật trước lớp.

## Câu hỏi thường gặp

**Vì sao dùng backend thay vì gọi Gemini trong Android?** Để API key không nằm trong APK và để backend kiểm tra token, quota, dữ liệu và đầu ra AI.

**Firebase khác Gemini thế nào?** Firebase xác thực người dùng và app; Gemini xử lý ảnh và tạo nội dung công thức.

**Mất mạng thì còn gợi ý được không?** Có, nếu máy đã lưu công thức trước đó. `OfflineRecommendationEngine` xếp hạng công thức cũ; không sinh công thức mới.

**Nguyên liệu “Có sẵn/Cần bổ sung” từ đâu?** Backend so khớp tên nguyên liệu trong công thức với danh sách người dùng đã xác nhận ở `service.py`; FE chuyển nhãn kỹ thuật sang tiếng Việt ở `MainActivity.java`.
