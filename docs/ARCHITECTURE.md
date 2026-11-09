# PantryPal AI — Thiết kế MVP cho đồ án Phát triển di động

Ngày thiết kế: 09/11/2026. Trạng thái: thiết kế để triển khai, chưa phải xác nhận sản phẩm đã chạy production.

## 1. Mục tiêu sản phẩm

Giúp người dùng trả lời câu hỏi **“Có những nguyên liệu này thì nấu món gì?”** bằng cách nhập tên hoặc chụp/chọn ảnh, xác nhận nguyên liệu, nhận tối đa 3 công thức và lưu món yêu thích để đọc ngoại tuyến.

Phiên bản đầu phục vụ nhóm người dùng thử nhỏ. Hoàn thành một luồng thực tế từ điện thoại đến backend và nhà cung cấp AI trước khi thêm tính năng.

### Tài liệu triển khai

1. [Thiết kế tổng thể, UI và cấu trúc thư mục](ARCHITECTURE.md).
2. [Database schema, phân quyền dữ liệu và migration](DATABASE.md).
3. [Hợp đồng API và xử lý AI](API.md).
4. [Kế hoạch viết code, tiêu chuẩn production và nghiệm thu](IMPLEMENTATION_PLAN.md).
5. [Gợi ý từ lịch sử khi mất Internet](OFFLINE_RECOMMENDATIONS.md).

Khi triển khai mới, dùng bộ tài liệu này làm đặc tả mục tiêu. `PantryPalAI_Demo` và tài liệu cũ là nguồn tham khảo hiện trạng. Không coi kế hoạch cũ hay ảnh demo là bằng chứng tính năng mới đã hoàn tất.

## 2. Phạm vi đã chọn

### Chức năng bắt buộc

| Nhóm | Hành vi MVP |
|---|---|
| Tài khoản | Đăng ký, xác minh email, đăng nhập, quên mật khẩu, đăng xuất |
| Đầu vào | Nhập tay hoặc chụp/chọn một ảnh nguyên liệu |
| Nhận diện | AI trả danh sách tên nguyên liệu, người dùng có thể sửa |
| Xác nhận | Thêm, sửa, xóa tên trước khi gửi yêu cầu gợi ý |
| Gợi ý | 1–3 công thức bằng tiếng Việt cho khẩu phần đã chọn |
| Chi tiết | Tên, thời gian dự kiến, nguyên liệu có/cần bổ sung và bước nấu |
| Yêu thích | Lưu, bỏ lưu, tìm kiếm, xem ngoại tuyến theo tài khoản |
| Lịch sử và gợi ý offline | Tự lưu kết quả AI thành công, so khớp nguyên liệu để gợi ý lại khi mất mạng |
| Trạng thái | Đang tải, lỗi, rỗng, mất mạng, hết lượt và thử lại |
| Quyền riêng tư | Giải thích ảnh được gửi tới dịch vụ AI trước thao tác gửi |

### Để sau MVP

- Quản lý kho, số lượng tồn, hạn dùng, đánh giá độ tươi.
- Đồng bộ công thức giữa nhiều thiết bị.
- Mạng xã hội, thanh toán, chatbot, thực đơn tuần, thông báo đẩy.
- Người dùng tự tạo/sửa nội dung công thức, vai trò quản trị trong app.
- Cam kết dinh dưỡng, tư vấn dị ứng hoặc đánh giá an toàn thực phẩm từ ảnh.

Một ảnh mỗi lượt giảm độ phức tạp xử lý URI, chi phí và tải lên. Có thể mở rộng nhiều ảnh sau khi luồng đầu tiên ổn định.

### Tiêu chí thành công

- Máy khác clone, cấu hình và build được theo README.
- APK release gọi được backend HTTPS khi điện thoại không nối máy tính.
- Người dùng hoàn thành luồng nhập nguyên liệu và lưu món mà không cần thao tác kỹ thuật.
- Món đã lưu đọc được sau khi mở lại app và mất mạng.
- Hai tài khoản trên cùng điện thoại không thấy dữ liệu của nhau qua UI hoặc truy vấn repository.
- Có bằng chứng riêng cho AI live, kiểm thử tự động và dữ liệu mẫu.

Các ngưỡng hiệu năng/chi phí trong tài liệu là mục tiêu hoặc cấu hình khởi đầu, chưa phải số đo sản phẩm.

## 3. Quyết định công nghệ

| Thành phần | Lựa chọn | Lý do |
|---|---|---|
| Mobile | Android native Java 17 | Phù hợp môn học và nền mã hiện có |
| UI | XML, Material Components, ViewBinding | Tách giao diện khỏi Java, dễ kiểm tra bố cục |
| UI state | ViewModel, LiveData, SavedStateHandle | Quản lý trạng thái theo vòng đời |
| Điều hướng | Một MainActivity, các Fragment, Navigation Component | Back stack và truyền ID nhất quán |
| Danh sách | RecyclerView + ListAdapter/DiffUtil | Không dựng lại mọi View khi dữ liệu thay đổi |
| CSDL mobile | SQLiteOpenHelper + SQLiteDatabase | Lưu lịch sử, yêu thích và dữ liệu gợi ý offline |
| HTTP | Retrofit + OkHttp | Hợp đồng DTO, timeout và hủy request rõ ràng |
| Xác thực | Firebase Authentication email/mật khẩu | Không tự xây hệ thống lưu mật khẩu |
| Backend | Python, FastAPI, Pydantic | Dịch vụ AI nhỏ, validate request/response |
| DB backend | PostgreSQL, SQLAlchemy, Alembic | Lưu hạn mức và idempotency qua restart/nhiều worker |
| AI | Gemini qua adapter phía backend | Thay model/nhà cung cấp mà không sửa luồng UI |
| Triển khai | Một container API + PostgreSQL quản lý | Đủ cho beta nhỏ, chưa cần microservices |

Room là phương án thay thế SQLiteOpenHelper sau này, không dùng đồng thời hai cách quản lý cùng database. MVVM không bắt buộc dùng Room. Không thêm Hilt, RxJava, Redis, Kafka, Kubernetes hoặc tầng use-case cho mọi thao tác trong MVP.

Phiên bản dependency cụ thể được chọn, pin và kiểm thử ở task khởi tạo. Không dùng phiên bản “latest” động. minSdk dự kiến 26; compileSdk/targetSdk chọn theo yêu cầu phân phối tại thời điểm build, không mặc định dùng lại cấu hình demo cũ.

## 4. Kiến trúc hệ thống

```mermaid
flowchart TB
    User[Người dùng] --> UI[Android Java và XML]
    UI --> VM[ViewModel và UiState]
    VM --> Auth[AuthRepository]
    Auth --> Firebase[Firebase Authentication]
    VM --> Recipes[RecipeRepository]
    Recipes --> Local[SQLite trên điện thoại]
    VM --> Offline[OfflineRecommendationEngine]
    Offline --> History[Lịch sử và snapshot đúng UID]
    History --> Local
    VM --> AI[AiRepository]
    AI --> HTTPS[Retrofit HTTPS và ID token]
    HTTPS --> API[FastAPI]
    API --> Verify[Firebase Admin xác minh token]
    API --> Policy[Validation, hạn mức, idempotency]
    Policy --> DB[PostgreSQL vận hành]
    Policy --> Adapter[RecipeAiProvider]
    Adapter --> Gemini[Gemini]
```

### Phân chia trách nhiệm

- Android quản lý UI, phiên đăng nhập, ảnh tạm và yêu thích cục bộ.
- Firebase quản lý thông tin xác thực và UID. App/backend không lưu mật khẩu.
- Backend tin UID từ ID token đã xác minh, không tin `owner_uid` do client gửi.
- Backend validate, giới hạn lượt gọi, giữ khóa AI và chuyển đổi kết quả AI sang hợp đồng ổn định.
- PostgreSQL chỉ giữ dữ liệu vận hành của API. MVP chưa lưu kho công thức cloud.
- SQLite là nguồn dữ liệu chính cho yêu thích trên thiết bị, không phải bộ đệm của một API favorites chưa tồn tại.
- Mọi kết quả AI hợp lệ được ghi vào lịch sử cục bộ. Khi offline, `OfflineRecommendationEngine` xếp hạng lại snapshot theo nguyên liệu hiện tại, không gọi model trên thiết bị.

Thiết kế ưu tiên đọc ngoại tuyến cho yêu thích theo nguyên tắc tách nguồn dữ liệu cục bộ và mạng. Chức năng tạo gợi ý mới cần Internet. Tham khảo [Android offline-first](https://developer.android.com/topic/architecture/data-layer/offline-first).

### Môi trường

| Môi trường | AI | Auth | Kết nối |
|---|---|---|---|
| Test tự động | Fake provider xác định | Fake verifier hoặc emulator | Không gọi dịch vụ trả phí |
| Debug local | Fake hoặc AI live bật rõ ràng | Firebase dev/emulator | HTTP chỉ với build debug |
| Staging | AI live, quota nhỏ | Firebase project thử nghiệm | HTTPS |
| Production beta | AI live, quota bắt buộc | Firebase production | HTTPS |

Không tự thay kết quả AI lỗi bằng món mẫu. Chế độ mẫu chỉ nằm ở build debug, có nhãn và không được tính là AI live.

## 5. Kiến trúc Android

```text
Fragment/XML
    gọi hành động của ViewModel
ViewModel
    phát UiState bất biến, điều phối tác vụ
Repository
    chọn nguồn dữ liệu, áp dụng quy tắc lưu/đọc
Local data source / Remote data source
    SQLite / Retrofit / Firebase SDK
```

Các DTO mạng, model nghiệp vụ và bản ghi SQLite là ba kiểu riêng. Mapper chuyển đổi giữa chúng. Không truyền Cursor hoặc Retrofit Response lên Fragment.

### Quy tắc lớp

| Lớp | Được làm | Tránh |
|---|---|---|
| Fragment | Bind View, xin quyền khi cần, điều hướng | SQL, gọi Gemini, giữ token |
| ViewModel | Validate UI, giữ trạng thái, gọi repository | Giữ Activity, Bitmap lớn hoặc View |
| Repository | Transaction, kiểm tra owner, ánh xạ lỗi | Tự điều khiển màn hình |
| SQLite data source | SQL có bind, Cursor, migration | Quyết định UI hoặc phát request mạng |
| Remote data source | Gửi DTO, parse lỗi API | Ghi SQLite trực tiếp |
| AppContainer | Tạo dependency dùng chung | Biến global chứa danh sách công thức |

Dùng constructor injection thủ công qua `AppContainer` và `ViewModelProvider.Factory`. Executor cho DB và xử lý ảnh; Retrofit enqueue cho mạng; chỉ cập nhật View ở main thread. ViewModel không kéo dài transaction qua network.

### Session và tác vụ đang chạy

- `SessionManager` phát `SessionSnapshot(uid, generation)` bất biến.
- Mỗi tác vụ chụp snapshot khi bắt đầu. Khi trả kết quả, chỉ cập nhật UI nếu UID và generation vẫn khớp.
- Đăng xuất tăng generation, hủy HTTP/callback, xóa kết quả/ảnh tạm, đóng back stack màn riêng.
- Repository nhận UID từ session tin cậy của app. Mọi truy vấn ID đều kèm UID.
- Tác vụ DB đã bắt đầu có thể kết thúc cho UID cũ nhưng không được hiển thị vào phiên mới. Không dùng “UID hiện tại” lần thứ hai giữa transaction.

### Vòng đời

- Xoay màn hình: ViewModel giữ state, không tự gửi AI lần nữa.
- SavedStateHandle giữ tên nguyên liệu, khẩu phần và đường dẫn nội bộ của ảnh, không giữ Bitmap/token.
- Trước request, tạo bản sao ảnh đã xử lý vào cache riêng để không phụ thuộc URI đã mất quyền.
- Nếu process bị kill: khôi phục input nếu cache còn, báo ảnh cần chọn lại nếu mất. Kết quả đã commit vào lịch sử mở lại bằng session_id; response chưa commit hoặc request đang chạy không được coi là đã lưu.
- Chỉ resume request bằng cùng idempotency key nếu đã lưu đủ key, payload và thời điểm; nếu thiếu dữ liệu thì yêu cầu thao tác mới, không retry tự động.

## 6. Kiến trúc UI

### Điều hướng

```mermaid
flowchart TD
    Start[Khởi động] --> Session{Có phiên đã lưu?}
    Session -- Không --> Login[Đăng nhập]
    Login --> Register[Đăng ký]
    Login --> Reset[Quên mật khẩu]
    Register --> Verify[Hướng dẫn xác minh email]
    Login --> Home[Trang chủ]
    Session -- Có --> Home
    Home --> Confirm[Xác nhận nguyên liệu]
    Confirm --> Results[Kết quả gợi ý]
    Results --> Detail[Chi tiết công thức]
    Home --> Favorites[Yêu thích]
    Home --> History[Lịch sử]
    History --> Detail
    Favorites --> Detail
    Home --> Account[Tài khoản và thông tin]
    Account --> Login
```

Bottom navigation gồm **Trang chủ / Yêu thích / Tài khoản**. Xác nhận, kết quả và chi tiết là màn con. Không đặt endpoint, API key hoặc Database Inspector trong giao diện người dùng thông thường.

Lịch sử là màn con mở từ Trang chủ. Bộ chọn chế độ gợi ý có **AI trực tuyến** và **Từ lịch sử trên máy**; xem quy tắc fallback trong tài liệu offline.

### Màn hình và thành phần

| Màn hình | Thành phần chính | Hành động chính |
|---|---|---|
| Đăng nhập | Email, mật khẩu, lỗi theo trường | Đăng nhập, sang đăng ký/quên mật khẩu |
| Đăng ký | Email, mật khẩu, xác nhận | Tạo tài khoản, gửi email xác minh |
| Trang chủ | Nhập nguyên liệu, ảnh preview, camera/thư viện | Nhận diện ảnh hoặc tiếp tục nhập tay |
| Xác nhận | Danh sách tên chỉnh được, khẩu phần 1–6 | Gửi gợi ý khi có 1–20 tên hợp lệ |
| Kết quả | 1–3 dòng món, thời gian, nguyên liệu bổ sung | Mở chi tiết |
| Chi tiết | Nhãn AI, nguyên liệu, bước có số, nút lưu | Lưu/bỏ yêu thích |
| Yêu thích | Tìm theo tên, danh sách, trạng thái rỗng | Xem ngoại tuyến, bỏ lưu có xác nhận |
| Lịch sử | Các lượt gợi ý theo thời gian và nguyên liệu đầu vào | Mở lại kết quả, xóa lịch sử theo tài khoản |
| Tài khoản | Email, trạng thái xác minh, quyền riêng tư | Gửi lại xác minh, logout, xóa dữ liệu cục bộ |

Nhập tay và kết quả nhận diện dùng cùng một model `ConfirmedIngredient`. Chỉ một danh sách cuối cùng được gửi tới API gợi ý.

### UI state

Mỗi màn có `UiState` chứa `status`, dữ liệu hiện tại, lỗi có mã và khả năng retry. Các trạng thái chính: `IDLE`, `LOADING`, `SUCCESS`, `EMPTY`, `ERROR`.

- Đang tải: khóa nút gửi lặp, có progress và lựa chọn hủy.
- Lỗi: giữ input để người dùng sửa hoặc thử lại.
- Ảnh không nhận ra nguyên liệu: chuyển sang nhập tay, không sinh tên giả.
- Mất mạng: chuyển lựa chọn sang gợi ý từ lịch sử, yêu cầu tên nguyên liệu nhập tay. Nhận diện ảnh và sinh công thức AI mới cần mạng.
- Hết lượt: hiện thời gian reset từ backend, không đề nghị bấm retry liên tục.
- Chưa xác minh email: vẫn xem dữ liệu cục bộ của phiên đã lưu; gửi AI yêu cầu xác minh.

Thiết kế tối thiểu: nền sáng, một màu nhấn xanh lá, chữ rõ, nút chạm tối thiểu 48dp, nhãn cho TalkBack, hỗ trợ font lớn và bàn phím. Màu/biểu tượng không phải cách duy nhất thể hiện có/thiếu nguyên liệu.

### Camera và ảnh

Photo Picker cho ảnh thư viện; Activity Result API + FileProvider khi gọi camera ngoài. Chỉ yêu cầu quyền thực sự cần theo API đang dùng. Camera bị hủy hoặc ứng dụng camera không tồn tại phải có đường quay về nhập tay.

Xoay đúng theo EXIF, giảm cạnh dài tối đa 1280px, mã hóa JPEG mục tiêu tối đa 2MiB. Backend vẫn kiểm tra lại. Xóa EXIF, không giữ đường dẫn bên ngoài trong DB. Dọn cache khi kết thúc phiên hoặc hết TTL 24 giờ. Không log ảnh/base64.

## 7. Cấu trúc file mục tiêu

Tạo project mới `PantryPalAI_MVP/` khi bắt đầu triển khai. Giữ demo cũ làm đối chiếu, không copy `.gradle`, `.idea`, APK, local.properties hoặc bí mật.

```text
PantryPalAI_MVP/
├── README.md
├── .gitignore
├── .github/workflows/ci.yml
├── docs/                         # Bản sao đặc tả đã chốt
├── android/
│   ├── gradle/libs.versions.toml
│   ├── gradle/wrapper/
│   ├── gradlew, gradlew.bat
│   ├── settings.gradle.kts
│   ├── build.gradle.kts
│   └── app/
│       ├── build.gradle.kts
│       ├── proguard-rules.pro
│       └── src/
│           ├── main/
│           │   ├── AndroidManifest.xml
│           │   ├── java/vn/edu/pantrypal/
│           │   │   ├── PantryPalApp.java
│           │   │   ├── di/AppContainer.java
│           │   │   ├── core/
│           │   │   │   ├── AppExecutors.java
│           │   │   │   ├── AppError.java
│           │   │   │   ├── Result.java
│           │   │   │   └── SessionSnapshot.java
│           │   │   ├── model/
│           │   │   │   ├── Recipe.java
│           │   │   │   ├── RecipeIngredient.java
│           │   │   │   └── ConfirmedIngredient.java
│           │   │   ├── recommendation/OfflineRecommendationEngine.java
│           │   │   ├── data/
│           │   │   │   ├── auth/{AuthRepository,SessionManager}.java
│           │   │   │   ├── local/{DatabaseContract,PantryPalDb}.java
│           │   │   │   ├── local/{FavoriteLocalDataSource,RecipeMapper}.java
│           │   │   │   ├── remote/{ApiService,ApiClient,AuthInterceptor}.java
│           │   │   │   ├── remote/dto/
│           │   │   │   └── repository/{AiRepository,RecipeRepository}.java
│           │   │   │       # Thêm HistoryRepository và HistoryLocalDataSource
│           │   │   ├── media/ImageProcessor.java
│           │   │   └── ui/
│           │   │       ├── MainActivity.java
│           │   │       ├── common/{UiState,ViewModelFactory}.java
│           │   │       ├── auth/          # Fragment + ViewModel
│           │   │       ├── home/
│           │   │       ├── ingredients/
│           │   │       ├── suggestions/
│           │   │       ├── recipe/
│           │   │       ├── favorites/     # Fragment, VM, ListAdapter
│           │   │       ├── history/
│           │   │       └── account/
│           │   └── res/
│           │       ├── layout/
│           │       ├── navigation/nav_graph.xml
│           │       ├── values/{strings,colors,themes,dimens}.xml
│           │       └── xml/{file_paths,backup_rules,data_extraction_rules}.xml
│           ├── debug/                  # HTTP local, fixture, App Check debug
│           ├── test/java/              # Unit tests
│           └── androidTest/java/       # DB, migration, UI
├── backend/
│   ├── pyproject.toml
│   ├── uv.lock
│   ├── .env.example
│   ├── Dockerfile
│   ├── compose.yaml                  # Local API + PostgreSQL
│   ├── alembic.ini
│   ├── migrations/versions/
│   ├── app/
│   │   ├── main.py
│   │   ├── core/{config,errors,logging}.py
│   │   ├── api/dependencies/{auth,app_check}.py
│   │   ├── api/v1/{recognitions,suggestions,usage}.py
│   │   ├── schemas/{recognition,recipe,error}.py
│   │   ├── services/{ai_service,quota_service,idempotency_service}.py
│   │   ├── providers/{base,gemini,fake}.py
│   │   ├── media/image_validator.py
│   │   └── db/{session,models,repositories}.py
│   └── tests/{unit,integration,contract}/
└── scripts/                          # Build, smoke test, release checklist
```

Cú pháp `{A,B}.java` trong cây nghĩa là hai file riêng, không phải tên file thật. Một module Android và một dịch vụ backend đủ cho MVP. Tách module/service khi có nhu cầu đo được.

## 8. Luồng xuyên suốt

### Gợi ý từ ảnh

1. Chụp/chọn ảnh, xử lý cục bộ và xem preview.
2. Người dùng bấm Nhận diện, app lấy ID token hợp lệ.
3. Backend xác minh token, ảnh, quota và idempotency.
4. Provider nhận diện; backend validate danh sách tên.
5. Người dùng sửa và xác nhận danh sách, chọn khẩu phần.
6. App gửi request gợi ý mới với idempotency key riêng.
7. Backend sinh và validate công thức; gán UUID, nhãn nguồn và trạng thái nguyên liệu.
8. App ghi lịch sử và snapshot trong một transaction rồi hiển thị. Nút yêu thích chỉ thay đổi trạng thái lưu của snapshot, không tạo bản sao công thức.

### Yêu thích ngoại tuyến

1. Có phiên Firebase đã lưu trên thiết bị và UID cục bộ.
2. Repository truy vấn SQLite theo UID đó, không cần refresh token mạng để đọc.
3. Lịch sử giữ snapshot công thức và bảng con; đánh dấu yêu thích giữ món khỏi chính sách dọn lịch sử.
4. Khi đã logout, phải đăng nhập lại trước khi mở dữ liệu riêng. Đăng nhập mới cần mạng.

Đọc offline sau khi tài khoản bị thu hồi trên server có thể còn khả dụng cho đến khi thiết bị kết nối và phát hiện thu hồi. Đây là giới hạn của yêu thích cục bộ; MVP không cam kết thu hồi dữ liệu từ xa.

## 9. Mở rộng có kiểm soát

| Nhu cầu xuất hiện | Điểm mở rộng |
|---|---|
| Đổi model/nhà cung cấp | Implement `RecipeAiProvider`, giữ contract `/v1` |
| Dùng Room | Thay local data source, giữ interface repository và migration |
| Đồng bộ cloud | Thêm API tài nguyên, server ownership, outbox và conflict policy |
| Nhiều lượt AI dài | Chuyển service sang job queue và endpoint trạng thái |
| Tìm tiếng Việt tốt hơn | Thêm search index có migration và bộ kiểm thử chuẩn hóa |
| Cộng đồng/công thức kiểm duyệt | Thêm dữ liệu xuất bản riêng, không đổi nhãn AI thành nguồn kiểm chứng |

Không tạo sẵn các hệ thống này trong MVP. Không tự động đồng bộ hay tải toàn bộ SQLite lên server khi thêm tài khoản.

## 10. Các quyết định cần ghi nhận khi bắt đầu code

- Tài liệu cũ có hạn 25/10/2026; mốc đó đã qua, không dùng lại làm kế hoạch hiện tại.
- Đăng nhập và SQLite được giữ theo kế hoạch bổ sung trước đó. Chỉ đổi nếu yêu cầu môn học hoặc người dùng đổi.
- Thời gian làm, số thành viên, rubric, tài khoản Firebase, tên miền và ngân sách AI chưa được xác nhận ở thiết kế này.
- Các cấu hình quota, TTL và timeout là mặc định đề xuất, phải đo và điều chỉnh khi staging.
- “Sẵn sàng production” chỉ được xác nhận sau khi code, kiểm thử, triển khai, quản lý bí mật và diễn tập vận hành đạt tiêu chí trong kế hoạch.

## 11. Tài liệu kỹ thuật tham khảo

Các lựa chọn công nghệ ở trên là quyết định thiết kế cho đồ án, không phải yêu cầu bắt buộc của nhà cung cấp.

- [Android architecture recommendations](https://developer.android.com/topic/architecture/recommendations): phân tách UI/data, ViewModel và repository.
- [ViewModel](https://developer.android.com/topic/libraries/architecture/viewmodel): trạng thái theo vòng đời.
- [Firebase email/password](https://firebase.google.com/docs/auth/android/password-auth): đăng ký, đăng nhập, xác minh email.
- [Firebase ID token verification](https://firebase.google.com/docs/auth/admin/verify-id-tokens): xác thực ở backend riêng.
- [Firebase App Check custom backend](https://firebase.google.com/docs/app-check/custom-resource-backend): kiểm tra App Check token độc lập với auth.
- [Gemini structured output](https://ai.google.dev/gemini-api/docs/structured-output): schema JSON và kiểm tra giá trị ở ứng dụng.
- [Gemini image understanding](https://ai.google.dev/gemini-api/docs/image-understanding): xử lý đầu vào ảnh.
- [FastAPI deployment concepts](https://fastapi.tiangolo.com/deployment/concepts/): HTTPS, process, restart, replication.
- [PostgreSQL INSERT / ON CONFLICT](https://www.postgresql.org/docs/current/sql-insert.html): cơ sở cho thao tác cạnh tranh trên request/quota.
