# Kế hoạch triển khai và tiêu chuẩn code

Tài liệu này hướng dẫn xây từ project mới theo thiết kế, không xác nhận code production đã tồn tại. Bao gồm phần lịch sử và gợi ý offline được bổ sung theo tình huống giảng viên.

## 1. Nguyên tắc thực hiện

1. Chốt contract, dựng luồng nhỏ chạy được, rồi mở rộng từng phần.
2. Backend và Android dùng chung ví dụ request/response đã version hóa.
3. Lập trình xong mỗi task phải có kiểm tra tương ứng mới đánh dấu hoàn tất.
4. Không triển khai nhiều module/service chỉ để dự phòng tương lai.
5. Không dùng mock làm bằng chứng AI thật, token thật hoặc triển khai thật.

Không cần đợi mọi màn hình đẹp mới tích hợp API. Luồng nhập tay là lát cắt đầu tiên, sau đó mới thêm ảnh.

## 2. Trình tự task

| ID | Phạm vi | Đầu ra cần có | Điều kiện nghiệm thu |
|---|---|---|---|
| T01 | Khởi tạo project | Android Java/XML, FastAPI, lock dependencies, CI | Máy sạch build/test được, chưa có secret |
| T02 | Contract và fake provider | DTO/Pydantic, ví dụ JSON, error envelope | Test contract nhận/từ chối dữ liệu đúng |
| T03 | SQLite 7 bảng | Helper, repository, schema và DB tests | Transaction, owner, cascade, session replay đúng |
| T04 | Tài khoản | Firebase email/password, verify/reset, session manager | Đăng nhập thật, logout chặn Back và callback cũ |
| T05 | Bảo vệ backend | Verify token, App Check, quota/idempotency PostgreSQL | Thiếu auth bị chặn, concurrent request không vượt hạn mức |
| T06 | AI live từ nhập tay | Adapter Gemini, structured output, timeout | Máy thật nhận 1–3 công thức hợp lệ, không lộ key |
| T07 | Android end-to-end | Input, kết quả, chi tiết, lưu lịch sử tự động | Input đến AI rồi vào SQLite, lỗi giữ input |
| T08 | Offline engine | Chuẩn hóa, candidate query, ranking, nhãn nguồn | Tắt mạng gợi ý lại được; không gọi HTTP |
| T09 | Lịch sử/yêu thích | ListAdapter, tìm, pin/unpin, retention | Offline đọc được; xóa lịch sử giữ món yêu thích |
| T10 | Ảnh | Camera, Photo Picker, preview, nén, nhận diện | Hủy/ảnh lớn/URI hết quyền không crash |
| T11 | UI và vòng đời | Loading/error/empty, navigation, SavedStateHandle | Xoay màn hình không gọi AI lần hai, đổi account không rò dữ liệu |
| T12 | Staging | Container, TLS, migrations, backup/restore, observability | APK dùng AI khi điện thoại không nối máy tính |
| T13 | Release beta và hồ sơ môn học | APK ký, source ZIP, README, báo cáo, demo | Đạt checklist, có bằng chứng AI live/offline riêng |

Thứ tự T01–T13 là mặc định; T03 và T04 có thể làm độc lập sau T02 nếu nhân sự cho phép. Ưu tiên xác minh tích hợp AI live và cấu hình Firebase sớm để phát hiện phụ thuộc tài khoản trước khi hoàn thiện UI.

Không ấn định ngày hoàn thành khi chưa biết thời gian và số thành viên. Hạn 25/10 trong tài liệu cũ không còn dùng cho kế hoạch này.

## 3. Tiêu chuẩn code Android

- Java 17, class/method có trách nhiệm rõ; tên theo miền nghiệp vụ.
- Fragment chỉ bind View và gửi action; mọi SQL nằm ở local data source/repository.
- ViewBinding giải phóng binding ở `onDestroyView()`.
- UiState bất biến; không expose MutableLiveData ra Fragment.
- Dependency truyền qua constructor, AppContainer giữ helper/client dùng chung.
- UI không giữ mật khẩu sau khi hoàn tất auth, không log token/ảnh/input nhạy cảm.
- Không DB/network/image decode trên main thread; không `allowMainThreadQueries()`.
- Cursor luôn đóng, transaction luôn kết thúc trong finally.
- Truy vấn SQL bind giá trị, bắt buộc owner_uid ở cả đọc theo ID và ghi/xóa.
- Callback mạng kiểm tra session generation trước khi phát UI hoặc ghi lịch sử.
- Quyền mạng/camera/file tối thiểu; release tắt cleartext HTTP và fixture/debug tool.
- Hủy request khi người dùng hủy; không phát lại AI theo mỗi lần observe LiveData.
- Không truyền Bitmap hoặc JSON công thức lớn qua Bundle/Intent. Điều hướng bằng recipe_id/session_id, truy cập thông qua repository đúng UID.

### Interface nghiệp vụ định hướng

Các khai báo dưới đây thể hiện ranh giới mục tiêu, chưa phải implementation đã biên dịch:

```java
public interface RecipeRepository {
    void setFavorite(SessionSnapshot session, String recipeId,
                     boolean favorite, Callback<Void> callback);
    void loadRecipe(SessionSnapshot session, String recipeId,
                    Callback<Recipe> callback);
}

public interface HistoryRepository {
    void saveSuggestion(SessionSnapshot session,
                        SuggestionResult result,
                        List<ConfirmedIngredient> inputs,
                        Callback<String> callback);
    void findOfflineSuggestions(SessionSnapshot session,
                                List<ConfirmedIngredient> inputs,
                                Callback<List<RecipeMatch>> callback);
}
```

Khi implement, định nghĩa Callback/Result/AppError dùng chung, mọi đường đi callback đúng một lần và quy ước thread rõ. Không trả null để thay lỗi.

`OfflineRecommendationEngine.rank(input, candidates)` là hàm Java thuần. Không gọi AI, không ghi DB, không đổi dữ liệu snapshot. Xem thuật toán và ví dụ trong [OFFLINE_RECOMMENDATIONS.md](OFFLINE_RECOMMENDATIONS.md).

## 4. Tiêu chuẩn code backend

- FastAPI router mỏng, service điều phối, provider adapter độc lập.
- Pydantic dùng giới hạn độ dài/số phần tử, reject unknown fields; schema đầu vào khác schema AI và schema API trả về.
- Settings đọc môi trường, validate khi startup. Production thiếu secret/project/model/quota store phải fail startup hoặc readiness.
- Firebase Admin xác minh token; không chỉ decode JWT mà bỏ qua signature.
- SDK đồng bộ chạy ở threadpool được giới hạn, hoặc dùng async client; không block event loop.
- HTTP client dùng lại, timeout toàn bộ rõ, giới hạn connection/concurrency và response size.
- Không giữ transaction DB khi chờ AI; quota/idempotency có concurrency test với PostgreSQL thật.
- Async request bị ngắt vẫn phải xử lý trạng thái IN_PROGRESS/deadline; không mặc định refund hoặc gửi provider lần hai.
- Fake provider/test verifier chỉ ở test/dev. Production chặn cấu hình bypass.
- Không log Authorization, App Check token, email, ảnh/base64, toàn prompt hoặc toàn response.
- Exception nội bộ map sang AppError có request_id; exception không mất stack trong log nội bộ đã loại dữ liệu nhạy cảm.
- API `/healthz` kiểm tra process, `/readyz` kiểm tra DB/config, không liên tục gọi model để kiểm tra sức khỏe.

### Hợp đồng provider

```python
from typing import Protocol

class RecipeAiProvider(Protocol):
    async def recognize(self, image: bytes, mime_type: str) -> RecognitionOutput:
        ...

    async def suggest(self, request: SuggestionInput) -> SuggestionOutput:
        ...
```

RecognitionOutput/SuggestionInput/SuggestionOutput là Pydantic model phải định nghĩa theo API.md. Đây là interface thiết kế, không phải file Python chạy độc lập. Chưa pin model ID trước khi xác minh tương thích trong T06.

## 5. Cấu hình và bí mật

`.env.example` chỉ có tên và giá trị mẫu không bí mật:

```dotenv
APP_ENV=development
DATABASE_URL=postgresql+psycopg://user:password@localhost:5432/pantrypal
FIREBASE_PROJECT_ID=your-dev-project
GEMINI_API_KEY=replace-locally
GEMINI_MODEL=choose-and-verify-during-integration
AI_ENABLED=false
DAILY_USER_UNITS=20
DAILY_GLOBAL_UNITS=1000
APP_CHECK_REQUIRED=true
```

- Production dùng secret manager/biến môi trường của hosting và workload identity/ADC cho Firebase Admin khi phù hợp. Không đưa service-account JSON vào APK, image hoặc repository.
- Cấu hình Firebase Android theo môi trường, pin applicationId/signing fingerprint; Firebase client API key không thay quyền bảo vệ backend.
- Debug emulator/fake và staging/production dùng project Firebase khác nhau nếu có thể.
- Bật email/password và email verification bằng cấu hình thật. Chưa có project cloud thì ghi blocker của triển khai, không làm login giả.
- Android release chỉ chứa base URL và cấu hình public cần thiết; API key Gemini chỉ ở backend.
- Keystore release và mật khẩu ký do người dùng quản lý ngoài Git. CI nhận secret qua cơ chế hosting.

## 6. Kiểm thử có ý nghĩa

### Unit

- Chuẩn hóa tên tiếng Việt, khoảng trắng, Unicode, tên trùng.
- Offline ranking: giao rỗng, thiếu nguyên liệu, điểm bằng nhau, nhóm trùng tên món, dữ liệu hỏng.
- Input/output AI đúng schema nhưng sai miền giá trị bị từ chối.
- ViewModel không tự gửi request lần nữa khi observer đăng ký lại.
- Mapper source ONLINE_AI/LOCAL_HISTORY giữ đúng provenance.

### Integration

- SQLite: 7 bảng, owner UID, transaction rollback, replay session, favorite pin/unpin, retention và dọn orphan.
- PostgreSQL: reservation song song, same key same/different body, timeout UNKNOWN, restart không reset quota.
- Backend: token giả/hết hạn/sai project, email chưa verify, App Check lỗi, ảnh giả MIME, quá byte/pixel, AI timeout và JSON sai.
- Android API contract: body/DTO/error envelope, gateway trả HTML lỗi không crash parser.

### UI và thiết bị

- Đăng ký/đăng nhập/reset thật trên staging.
- Camera/thư viện bị hủy, không có camera app, ảnh EXIF xoay, ảnh quá lớn.
- Màn nhỏ, bàn phím, font lớn, xoay màn hình, process recreation.
- Lưu kết quả online, chưa favorite, tắt mạng và gợi ý lại từ lịch sử.
- Offline input mới tính lại có/thiếu; không mượn history của tài khoản khác.
- Logout trong lúc request đang chạy, sau đó login tài khoản khác.
- Xóa lịch sử giữ favorites, xóa local data chỉ ảnh hưởng UID đã xác nhận.

Ghi Expected/Actual/Pass-Fail với môi trường và bằng chứng thực tế. Không ghi Pass trước khi chạy. Kết quả dùng fake/provider sandbox phải đánh dấu rõ.

## 7. Build và CI

Các lệnh dự kiến sau khi project mới có code và wrapper đầy đủ:

```powershell
# Tại android/
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
.\gradlew.bat :app:connectedDebugAndroidTest

# Tại backend/, sau khi môi trường đã được cài theo lockfile
uv run ruff check .
uv run pytest -q
```

CI chạy lint/unit/contract/DB integration, build Android và container. Instrumentation chạy trên emulator cấu hình phù hợp. Không gọi AI trả phí trong CI mặc định; smoke AI live là tác vụ riêng có quota và thông tin cấu hình rõ.

## 8. Triển khai beta

1. Tạo môi trường staging, DNS/TLS và database phù hợp ngân sách đã chọn.
2. Build container non-root từ base image được pin; cài dependency theo lockfile.
3. Chạy Alembic migration một lần trước rollout, không để mọi worker tự tranh chạy migration.
4. Cấu hình Firebase, App Check, AI key/model, quota và request timeout ở gateway.
5. Giới hạn instance/worker/pool theo DB và concurrency provider; scale nhỏ trước khi đo tải.
6. Kiểm tra health/readiness, restart policy, graceful shutdown và connection cleanup.
7. Chạy smoke test tài khoản thật từ APK release trên điện thoại ngoài mạng phát triển.
8. Cấu hình log/metric và công tắc AI_ENABLED để ngừng gọi AI khi bất thường.
9. Backup PostgreSQL và chạy thử restore vào môi trường tách biệt.
10. Ghi release version, schema version, commit và cách rollback.

Rollback code không tự rollback DB bằng DROP. Migration đầu tiên nên tương thích ngược theo expand/contract khi có dữ liệu thật. Lịch sử và yêu thích SQLite không đồng bộ backend; không thể phục hồi từ PostgreSQL backup.

Metric tối thiểu: tỷ lệ lỗi theo mã, thời gian response p50/p95, số upstream call, timeout, quota reject, số request UNKNOWN và tuổi hàng cleanup. Không dùng email/input làm metric label. Cảnh báo tăng lỗi, chi phí và cleanup trễ; ngưỡng chốt sau số đo staging.

## 9. Điều kiện được gọi là “sẵn sàng chạy thật”

- [ ] Luồng AI live chạy từ APK release qua HTTPS.
- [ ] Auth/verification/App Check/quota không thể bypass bằng request thủ công đơn giản.
- [ ] Không có secret trong APK, Git, ZIP nộp và container layer.
- [ ] Contract validation chặn input quá lớn và output AI lỗi.
- [ ] Race quota/idempotency có test và không vô tình gọi AI lặp.
- [ ] Lịch sử commit atomically, gợi ý offline chạy trên máy thật không có HTTP.
- [ ] Không lẫn dữ liệu hai tài khoản trong UI, SQL và callback.
- [ ] Đổi phiên, lỗi mạng, timeout, process death không crash hoặc báo thành công sai.
- [ ] Retention/xóa dữ liệu/privacy mô tả đúng những gì code thực hiện.
- [ ] Migration, backup/restore và rollback có bước chạy được.
- [ ] Build/test/lint đạt, có danh sách giới hạn còn lại.
- [ ] README, báo cáo, schema và slide khớp code cuối cùng.

## 10. Thông tin cần bổ sung trong quá trình triển khai

Rubric môn học, số thành viên, hạn nộp mới, môi trường demo, project Firebase, nơi hosting, ngân sách AI và tài khoản có quyền cấu hình. Có thể viết code/test local với fake provider trước khi có các tài khoản này, nhưng chưa thể nghiệm thu AI live hoặc public release.

Bước code đầu tiên đề xuất: **T01 + T02, sau đó T03 để chứng minh SQLite, lịch sử và offline engine trên dữ liệu kiểm thử; nối AI live ngay khi cấu hình tài khoản sẵn sàng.** Không đánh dấu toàn MVP hoàn tất chỉ vì tạo xong skeleton.
