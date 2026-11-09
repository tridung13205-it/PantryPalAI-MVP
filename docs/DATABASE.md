# Database schema

Thiết kế mục tiêu của MVP, chưa áp dụng vào database demo. Có hai kho độc lập: SQLite lưu lịch sử và yêu thích trên điện thoại và PostgreSQL lưu trạng thái vận hành backend. Firebase Authentication quản lý tài khoản.

## 1. SQLite: quyền sở hữu và quan hệ

Mỗi dòng nghiệp vụ có `owner_uid`. Khóa ngoại chứa cả UID để không thể nối dữ liệu của hai tài khoản. Dùng UUID chuỗi cho `recipe_id` từ backend; nguyên liệu dùng UUID được tạo ở client trong lúc lưu.

```mermaid
erDiagram
    RECIPE_SNAPSHOTS ||--|{ RECIPE_INGREDIENTS : contains
    INGREDIENTS ||--o{ RECIPE_INGREDIENTS : used_by
    RECIPE_SNAPSHOTS ||--|{ RECIPE_STEPS : contains
    RECOMMENDATION_SESSIONS ||--|{ SESSION_INPUTS : receives
    RECOMMENDATION_SESSIONS ||--|{ SESSION_RECIPES : returns
    RECIPE_SNAPSHOTS ||--o{ SESSION_RECIPES : appears_in
```

Một công thức hợp lệ phải có ít nhất một nguyên liệu và một bước. Bội số tối thiểu này do validation/transaction của repository bảo đảm, không phải chỉ nhờ FK.

### DDL mục tiêu

Đơn vị thời gian SQLite: epoch milliseconds, UTC. Thời gian nấu: phút. `quantity_text` là chuỗi hiển thị như “1/2”, không dùng để tính toán dinh dưỡng.

```sql
PRAGMA foreign_keys = ON;

CREATE TABLE recipe_snapshots (
    owner_uid TEXT NOT NULL CHECK(length(owner_uid) > 0),
    recipe_id TEXT NOT NULL,
    title TEXT NOT NULL CHECK(length(trim(title)) BETWEEN 1 AND 120),
    cook_time_minutes INTEGER CHECK(cook_time_minutes BETWEEN 1 AND 1440),
    servings INTEGER NOT NULL CHECK(servings BETWEEN 1 AND 6),
    source_type TEXT NOT NULL
        CHECK(source_type IN ('AI_GENERATED', 'DEMO_FIXTURE')),
    generated_at INTEGER NOT NULL CHECK(generated_at > 0),
    is_favorite INTEGER NOT NULL DEFAULT 0 CHECK(is_favorite IN (0, 1)),
    saved_at INTEGER CHECK(saved_at > 0),
    cached_at INTEGER NOT NULL CHECK(cached_at > 0),
    last_viewed_at INTEGER,
    PRIMARY KEY(owner_uid, recipe_id),
    CHECK((is_favorite = 0 AND saved_at IS NULL)
       OR (is_favorite = 1 AND saved_at IS NOT NULL))
);

CREATE TABLE ingredients (
    owner_uid TEXT NOT NULL,
    ingredient_id TEXT NOT NULL,
    name_key TEXT NOT NULL CHECK(length(trim(name_key)) BETWEEN 1 AND 80),
    display_name TEXT NOT NULL CHECK(length(trim(display_name)) BETWEEN 1 AND 80),
    PRIMARY KEY(owner_uid, ingredient_id),
    UNIQUE(owner_uid, name_key)
);

CREATE TABLE recipe_ingredients (
    owner_uid TEXT NOT NULL,
    recipe_id TEXT NOT NULL,
    ingredient_id TEXT NOT NULL,
    position INTEGER NOT NULL CHECK(position BETWEEN 1 AND 30),
    quantity_text TEXT NOT NULL CHECK(length(quantity_text) <= 80),
    unit TEXT NOT NULL CHECK(length(unit) <= 30),
    availability TEXT NOT NULL
        CHECK(availability IN ('AVAILABLE', 'MISSING', 'UNKNOWN')),
    PRIMARY KEY(owner_uid, recipe_id, ingredient_id),
    UNIQUE(owner_uid, recipe_id, position),
    FOREIGN KEY(owner_uid, recipe_id)
        REFERENCES recipe_snapshots(owner_uid, recipe_id) ON DELETE CASCADE,
    FOREIGN KEY(owner_uid, ingredient_id)
        REFERENCES ingredients(owner_uid, ingredient_id)
);

CREATE TABLE recipe_steps (
    owner_uid TEXT NOT NULL,
    recipe_id TEXT NOT NULL,
    step_number INTEGER NOT NULL CHECK(step_number BETWEEN 1 AND 15),
    instruction TEXT NOT NULL
        CHECK(length(trim(instruction)) BETWEEN 1 AND 500),
    PRIMARY KEY(owner_uid, recipe_id, step_number),
    FOREIGN KEY(owner_uid, recipe_id)
        REFERENCES recipe_snapshots(owner_uid, recipe_id) ON DELETE CASCADE
);

CREATE INDEX idx_favorites_owner_saved
    ON recipe_snapshots(owner_uid, saved_at DESC, recipe_id);

CREATE INDEX idx_links_owner_ingredient
    ON recipe_ingredients(owner_uid, ingredient_id);

CREATE TABLE recommendation_sessions (
    owner_uid TEXT NOT NULL,
    session_id TEXT NOT NULL,
    api_request_id TEXT NOT NULL,
    created_at INTEGER NOT NULL CHECK(created_at > 0),
    servings INTEGER NOT NULL CHECK(servings BETWEEN 1 AND 6),
    PRIMARY KEY(owner_uid, session_id),
    UNIQUE(owner_uid, api_request_id)
);

CREATE TABLE session_inputs (
    owner_uid TEXT NOT NULL,
    session_id TEXT NOT NULL,
    name_key TEXT NOT NULL CHECK(length(trim(name_key)) BETWEEN 1 AND 80),
    display_name TEXT NOT NULL CHECK(length(trim(display_name)) BETWEEN 1 AND 80),
    position INTEGER NOT NULL CHECK(position BETWEEN 1 AND 20),
    PRIMARY KEY(owner_uid, session_id, name_key),
    UNIQUE(owner_uid, session_id, position),
    FOREIGN KEY(owner_uid, session_id)
        REFERENCES recommendation_sessions(owner_uid, session_id) ON DELETE CASCADE
);

CREATE TABLE session_recipes (
    owner_uid TEXT NOT NULL,
    session_id TEXT NOT NULL,
    recipe_id TEXT NOT NULL,
    position INTEGER NOT NULL CHECK(position BETWEEN 1 AND 3),
    PRIMARY KEY(owner_uid, session_id, recipe_id),
    UNIQUE(owner_uid, session_id, position),
    FOREIGN KEY(owner_uid, session_id)
        REFERENCES recommendation_sessions(owner_uid, session_id) ON DELETE CASCADE,
    FOREIGN KEY(owner_uid, recipe_id)
        REFERENCES recipe_snapshots(owner_uid, recipe_id) ON DELETE CASCADE
);

CREATE INDEX idx_sessions_owner_created
    ON recommendation_sessions(owner_uid, created_at DESC, session_id);

CREATE INDEX idx_session_recipes_owner_recipe
    ON session_recipes(owner_uid, recipe_id);
```

Tổng cộng 7 bảng SQLite sau khi bổ sung gợi ý từ lịch sử. `recipe_snapshots` chứa cả lịch sử và yêu thích, cờ `is_favorite` tránh nhân đôi nội dung. Session lưu input của từng lượt AI, session_recipes giữ thứ tự kết quả. Chỉ session online thành công được ghi, không nhân đôi lịch sử khi xếp hạng offline.

`availability` là snapshot so với danh sách đầu vào tại lúc sinh công thức, không thể hiện lượng tồn kho hiện tại. `generated_at` và dữ liệu nguồn thuộc snapshot. Mở lại món không gọi AI để tái tạo nội dung.

### Chuẩn hóa tên

- `name_key`: Unicode NFC, trim, gộp khoảng trắng, lowercase theo quy tắc cố định không phụ thuộc locale máy.
- Giữ dấu tiếng Việt. “Cà chua” và “cà  chua” chung key; không tự coi “cà” và “cà chua” là một.
- Backend trả `name_key` chuẩn hóa. Android áp dụng cùng quy tắc khi lưu dữ liệu mẫu và nhập liệu, có fixture chung để so sánh.
- Không dùng tên làm ID công thức. Cùng món được AI sinh ở hai lượt khác nhau vẫn có thể là hai snapshot.

## 2. Các thao tác SQL

### Danh sách và tìm kiếm

```sql
SELECT recipe_id, title, cook_time_minutes, servings, source_type
FROM recipe_snapshots
WHERE owner_uid = ? AND is_favorite = 1 AND title LIKE ? ESCAPE '\'
ORDER BY saved_at DESC, recipe_id
LIMIT ? OFFSET ?;
```

Android escape `\`, `%`, `_` trong từ khóa trước khi bao `%...%`. Bind giới hạn trang sau khi kiểm tra 1–50. Tìm theo dấu trong MVP; chưa hỗ trợ tìm tiếng Việt không dấu. Index owner/saved hỗ trợ phân trang; không tuyên bố tăng tốc toàn bộ `LIKE '%...%'`.

### Đọc chi tiết và nguyên liệu

```sql
SELECT * FROM recipe_snapshots
WHERE owner_uid = ? AND recipe_id = ?;

SELECT i.display_name, ri.quantity_text, ri.unit, ri.availability
FROM recipe_ingredients ri
JOIN ingredients i
  ON i.owner_uid = ri.owner_uid
 AND i.ingredient_id = ri.ingredient_id
WHERE ri.owner_uid = ? AND ri.recipe_id = ?
ORDER BY ri.position;

SELECT instruction FROM recipe_steps
WHERE owner_uid = ? AND recipe_id = ?
ORDER BY step_number;
```

Không đọc theo recipe_id rồi kiểm tra owner sau. Phạm vi quyền nằm ngay trong WHERE và JOIN.

### Lưu lịch sử sau khi AI thành công

1. Chụp `SessionSnapshot`; validate toàn bộ công thức trước khi ghi.
2. Mở transaction.
3. Nếu cặp `(owner_uid, recipe_id)` đã có do replay API: dùng lại snapshot, không tạo bản sao. Một idempotency key chỉ tạo một session lịch sử.
4. Insert công thức mới bằng `insertOrThrow()` với is_favorite=0, saved_at=NULL, cached_at=thời điểm lưu cache.
5. Tra hoặc insert nguyên liệu theo `(owner_uid, name_key)`.
6. Insert liên kết theo position, insert các bước với số thứ tự liên tục.
7. Ghi session, đầu vào và liên kết session_recipe rồi đánh dấu thành công; exception dẫn tới rollback.
8. Đọc lại dữ liệu từ SQLite để cập nhật state, chỉ khi phiên vẫn khớp.

Không dùng `INSERT OR REPLACE` cho bảng cha vì có thể xóa dòng cũ và kích hoạt cascade. Các lần lưu cùng khóa phải được serialize trên DB executor hoặc xử lý UNIQUE bằng cách đọc lại sau rollback. Không giữ khóa transaction khi gọi AI.

### Xem, đánh dấu và bỏ yêu thích

```sql
UPDATE recipe_snapshots SET last_viewed_at = ?
WHERE owner_uid = ? AND recipe_id = ?;

UPDATE recipe_snapshots SET is_favorite = 1, saved_at = ?
WHERE owner_uid = ? AND recipe_id = ?;

UPDATE recipe_snapshots SET is_favorite = 0, saved_at = NULL
WHERE owner_uid = ? AND recipe_id = ?;
```

Bỏ yêu thích chỉ thay cờ, không xóa snapshot còn trong lịch sử. Dọn snapshot không còn session tham chiếu và không phải yêu thích mới DELETE, cascade nguyên liệu liên kết/bước và giữ từ điển. Chi tiết retention nằm trong OFFLINE_RECOMMENDATIONS.md.

Xóa dữ liệu cục bộ của tài khoản: transaction xóa các session theo owner, xóa snapshot theo owner rồi xóa nguyên liệu theo owner. Không xóa tài khoản Firebase chỉ vì người dùng chọn xóa dữ liệu trên điện thoại.

## 3. Phiên bản và dữ liệu demo cũ

- App MVP dùng applicationId mới `vn.edu.pantrypal.mvp`, namespace Java có thể giữ `vn.edu.pantrypal`.
- Database mới `pantrypal_mvp.db`, version 1. Cài cạnh demo, tránh thay schema demo hoặc gán dữ liệu không có owner cho tài khoản đầu tiên.
- Thiết kế không tự nhập dữ liệu `pantrypal.db` cũ. Nếu cần import, làm chức năng riêng: chọn dữ liệu, preview và xác nhận tài khoản đích.
- Mọi nâng cấp về sau có migration tuần tự và test với dữ liệu cũ. Không dùng DROP toàn bộ hoặc fallback phá dữ liệu.
- `onConfigure()` bật FK trên mọi kết nối; không chỉ bật lúc tạo bảng.
- Helper dùng Application Context. Cursor đóng bằng try-with-resources; không đóng helper sau mỗi query.
- Backup/export SQLite tắt trong bản MVP để không khôi phục nhầm dữ liệu tài khoản sang cài đặt khác. Đây là lựa chọn sản phẩm: gỡ app/xóa dữ liệu có thể mất yêu thích.

SQLite trong sandbox không đồng nghĩa mã hóa cấp ứng dụng. Truy vấn theo UID bảo vệ luồng phần mềm thông thường, không bảo vệ trước thiết bị đã bị chiếm quyền.

## 4. PostgreSQL: quota và idempotency

Không có bảng password, công thức cloud hoặc ảnh. UID tham chiếu danh tính ngoài Firebase nên không có FK SQL tới bảng users.

```sql
CREATE TABLE ai_requests (
    uid VARCHAR(128) NOT NULL,
    idempotency_key UUID NOT NULL,
    request_id UUID NOT NULL UNIQUE,
    operation VARCHAR(20) NOT NULL
        CHECK(operation IN ('recognize', 'suggest')),
    request_hash CHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL
        CHECK(status IN ('IN_PROGRESS', 'SUCCEEDED', 'FAILED', 'UNKNOWN')),
    http_status SMALLINT,
    response_json JSONB,
    error_code VARCHAR(60),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    deadline_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY(uid, idempotency_key),
    CHECK(deadline_at > created_at),
    CHECK(expires_at > deadline_at)
);

CREATE INDEX idx_ai_requests_expiry ON ai_requests(expires_at);

CREATE TABLE usage_counters (
    scope_key VARCHAR(160) NOT NULL,
    window_start TIMESTAMPTZ NOT NULL,
    window_seconds INTEGER NOT NULL CHECK(window_seconds IN (60, 86400)),
    used_units INTEGER NOT NULL DEFAULT 0 CHECK(used_units >= 0),
    limit_units INTEGER NOT NULL CHECK(limit_units > 0),
    PRIMARY KEY(scope_key, window_start, window_seconds),
    CHECK(used_units <= limit_units)
);
```

Scope `global:ai`, `user:<uid>:ai` và `user:<uid>:requests`. Tất cả instance dùng chung database và cùng quy tắc UTC cho đầu cửa sổ.

### Cấu hình khởi đầu cho beta

| Chính sách | Mặc định đề xuất |
|---|---|
| Nhận diện một ảnh | 2 đơn vị |
| Gợi ý một lần | 1 đơn vị |
| Một UID trong ngày UTC | 20 đơn vị |
| Toàn dịch vụ trong ngày UTC | 1.000 đơn vị |
| Request mới của một UID/phút | 6 request |
| Cache kết quả idempotency | 24 giờ |
| Deadline request nội bộ | 60 giây |

Giới hạn theo đơn vị request chỉ chặn số lần xử lý, không phải trần chi phí tiền tuyệt đối. Cần thêm giới hạn output token, concurrency, giới hạn chi phí/quota phía nhà cung cấp nếu hỗ trợ và công tắc tắt AI. Không gửi key/limit override từ app.

### Cạnh tranh và atomicity

Trong một transaction ngắn:

1. Insert ai_requests bằng `ON CONFLICT DO NOTHING`. Nếu đã tồn tại, đọc trạng thái và không trừ lượt lần nữa.
2. Tạo các counter cửa sổ nếu chưa có.
3. Lock counter theo thứ tự cố định: global, user-day, user-minute.
4. Kiểm tra đủ hạn mức rồi tăng tất cả counter và commit bản ghi IN_PROGRESS.
5. Nếu vượt một hạn mức, rollback cả transaction và trả 429, không gọi provider.
6. Sau commit mới gọi AI, không giữ transaction/connection lock trong thời gian chờ provider.
7. Hoàn tất thì ghi SUCCEEDED/FAILED và response JSON đã chuẩn hóa trong transaction mới.

Đếm cả lượt đã gửi upstream nhưng timeout/lỗi vì có thể đã phát sinh chi phí. Không tự refund khi không chắc provider chưa xử lý. Validation và auth lỗi trước reservation không tốn đơn vị AI. Duplicate/replay vẫn bị giới hạn tần suất tại gateway để tránh lạm dụng DB.

`IN_PROGRESS` quá deadline được đánh dấu UNKNOWN, không tự chạy lại AI. Backend có thể đã gọi upstream trước khi crash; không thể bảo đảm exactly-once đối với nhà cung cấp ngoài. Cùng key trả trạng thái chưa rõ, người dùng chủ động tạo lượt mới nếu cần.

### Dữ liệu giữ tạm

- `response_json` có công thức hoặc danh sách tên sau nhận diện; đây là dữ liệu người dùng giữ tối đa 24 giờ để replay, không được mô tả backend là hoàn toàn không lưu dữ liệu.
- Không lưu ảnh gốc, base64 hoặc prompt trong hai bảng này.
- Xóa request/counter hết hạn bằng scheduled cleanup. Counter cũ giữ tối đa 7 ngày theo mặc định vận hành.
- Backup của PostgreSQL có thể còn dữ liệu tới hết vòng đời backup; công bố thời hạn thực tế của hosting, không hứa xóa ngay mọi bản sao.
- Role chạy app chỉ có quyền DML cần thiết; migration dùng role riêng; TLS khi kết nối database qua mạng.

## 5. Kiểm thử bắt buộc

- Tài khoản A/B cùng recipe_id không lẫn dữ liệu và không liên kết chéo owner.
- Replay cùng API request không tạo session/snapshot mới. Đánh dấu yêu thích hai lần không tăng số dòng.
- Lỗi khi ghi bước cuối rollback công thức và mọi thay đổi trong transaction đó.
- Bỏ yêu thích không làm mất lịch sử. Dọn snapshot mồ côi cascade liên kết/bước, không xóa từ điển đang dùng.
- Lượng/khẩu phần/thời gian không hợp lệ bị từ chối.
- Mở lại helper còn dữ liệu, thay version không làm mất món.
- Hai request song song cùng idempotency key chỉ có một reservation.
- Nhiều request sát giới hạn không vượt quota, một scope hết làm rollback các counter khác.
- Restart backend không reset hạn mức và không tự gọi lại request UNKNOWN.
