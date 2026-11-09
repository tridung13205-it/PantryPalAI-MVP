# Gợi ý từ lịch sử khi không có Internet

Quyết định bổ sung ngày 09/11/2026 theo tình huống giảng viên đặt ra. Đây là chức năng bắt buộc của MVP sau cập nhật, thay cho phạm vi trước đó chỉ đọc yêu thích offline.

## 1. Trả lời đúng bản chất

**Không có Internet, bản MVP không gọi được Gemini để sinh công thức mới hoặc nhận diện ảnh. Tuy nhiên, ứng dụng vẫn có thể gợi ý món từ các công thức AI đã tạo và lưu trong lịch sử trên thiết bị.**

App chạy thuật toán so khớp nguyên liệu trên máy, xếp hạng rồi hiển thị lại công thức có sẵn. Tên chức năng trên UI là **“Gợi ý từ lịch sử ngoại tuyến”**. Nhãn nguồn công thức vẫn là AI đã tạo trước đây, kèm thời điểm sinh; nguồn của lượt đề xuất hiện tại là LOCAL_HISTORY.

Không cần nhúng mô hình AI vào APK. Chạy model trên thiết bị là một hướng khác, có yêu cầu dung lượng, RAM, hiệu năng và kiểm định riêng, ngoài MVP này.

## 2. Bốn trường hợp sử dụng

| Internet | Dữ liệu trên máy | Hành vi |
|---|---|---|
| Có | Bất kỳ | Người dùng chọn AI mới hoặc dùng lịch sử để tiết kiệm lượt |
| Không | Có công thức phù hợp | Nhập tên nguyên liệu, xếp hạng công thức cũ và gợi ý tối đa 3 món |
| Không | Có lịch sử nhưng không phù hợp | Báo chưa có món phù hợp, cho xem lịch sử/yêu thích |
| Không | Chưa có lịch sử/yêu thích | Báo cần kết nối để tạo công thức lần đầu; không sinh món giả |

Kết quả nhận diện cũ chỉ dùng khi người dùng chủ động chọn lại danh sách đã lưu. Ảnh mới khi offline phải yêu cầu nhập tên bằng tay, không giả vờ nhận diện ảnh.

## 3. Luồng online tạo dữ liệu offline

1. Người dùng xác nhận danh sách nguyên liệu rồi gọi AI.
2. Backend trả 1–3 công thức hợp lệ với UUID và timestamp.
3. Android validate DTO và ghi một session lịch sử, danh sách input, snapshot công thức và các bảng con trong **một transaction**.
4. Sau commit, hiển thị kết quả. Nếu ghi thất bại do hết dung lượng, vẫn có thể hiển thị response trong RAM nhưng báo “Chưa lưu được lịch sử”, không cam kết dùng lại offline.
5. Nút yêu thích cập nhật cờ trên cùng snapshot, không tạo bản sao nội dung.
6. Replay cùng request_id chỉ dùng lại session/snapshot cũ, không tạo nhiều lượt lịch sử.

Lịch sử được lưu tự động sau gợi ý thành công, không phụ thuộc việc bấm yêu thích. Những lượt gọi AI lỗi hoặc bị hủy trước khi có response hợp lệ không có công thức để cache.

## 4. Luồng offline

```mermaid
flowchart TD
    Input[Nhập tên nguyên liệu] --> Normalize[Chuẩn hóa và bỏ trùng]
    Normalize --> Local[Đọc snapshot đúng UID từ SQLite]
    Local --> Any{Có dữ liệu?}
    Any -- Không --> Empty[Thông báo cần tạo lịch sử khi có mạng]
    Any -- Có --> Match[So khớp nguyên liệu và tính điểm]
    Match --> Qualified{Có ứng viên đạt ngưỡng?}
    Qualified -- Không --> Browse[Cho xem lịch sử hoặc đổi nguyên liệu]
    Qualified -- Có --> Rank[Xếp hạng, chọn tối đa 3 món]
    Rank --> UI[Hiển thị nguồn lịch sử và nguyên liệu có/thiếu hiện tại]
```

`OfflineRecommendationEngine` là lớp Java thuần nhận input và danh sách candidate, trả kết quả xác định. Không phụ thuộc Android Context, Firebase, HTTP hoặc database để dễ unit test.

Lấy toàn bộ nguyên liệu của các candidate bằng một query JOIN theo UID rồi nhóm trong bộ nhớ; không chạy một query riêng cho mỗi món. Tập dữ liệu có giới hạn retention, chưa cần search engine hoặc embeddings.

## 5. Thuật toán v1

### Đầu vào

- I: tập name_key của 1–20 nguyên liệu người dùng vừa xác nhận.
- R: tập name_key của toàn bộ nguyên liệu trong một snapshot công thức.
- M: giao của I và R.
- Mỗi candidate phải có ít nhất một nguyên liệu và một bước hợp lệ.

### Điều kiện ứng viên

- `matched_count = |M|` phải >= 1.
- `input_coverage = |M| / |I|` phải >= 0,5.
- Các phép chia dùng số thực. Nếu I rỗng, trả lỗi validation, không trả mọi công thức.

### Điểm và sắp xếp

```text
recipe_coverage = matched_count / số nguyên liệu của công thức
input_coverage  = matched_count / số nguyên liệu người dùng nhập
missing_count  = số nguyên liệu công thức - matched_count
score          = 0,7 * recipe_coverage + 0,3 * input_coverage
```

Sắp xếp theo:

1. Công thức không thiếu nguyên liệu trước các công thức còn thiếu.
2. Score giảm dần.
3. missing_count tăng dần.
4. Công thức yêu thích trước nếu vẫn bằng điểm.
5. generated_at mới hơn, cuối cùng recipe_id tăng dần để kết quả ổn định.

Lấy tối đa 3 snapshot. Nếu tên món chuẩn hóa giống nhau, chỉ giữ snapshot xếp hạng cao nhất để danh sách đầu không có ba phiên bản cùng tên; đây là khử trùng hiển thị gần đúng, không gộp hoặc xóa dữ liệu DB.

Trọng số/ngưỡng là heuristic của MVP, cần điều chỉnh dựa trên tập ví dụ thực tế. Chưa tuyên bố đây là mô hình học máy, độ chính xác đo được hay khả năng hiểu mọi từ đồng nghĩa.

### Ví dụ

Người dùng nhập `trứng, cà chua`:

| Công thức từng lưu | Nguyên liệu của món | matched | missing | Score |
|---|---|---:|---:|---:|
| Trứng hấp | trứng, nước | 1 | 1 | 0,50 |
| Trứng xào cà chua | trứng, cà chua, dầu ăn | 2 | 1 | xấp xỉ 0,77 |
| Rau cải luộc | rau cải, nước | 0 | 2 | Loại |

Trứng xào cà chua xếp trước trứng hấp. UI ghi “Có 2/3 nguyên liệu, cần bổ sung dầu ăn”, không ghi “77% đủ dinh dưỡng” hoặc “chắc chắn nấu được”. Điểm là tiêu chí xếp hạng, không cần hiển thị phần trăm cho người dùng.

Gia vị cũng tính là nguyên liệu trong v1. Người dùng có thể thêm dầu, muối vào input; không mặc định nhà nào cũng có. Không suy luận đủ định lượng từ việc trùng tên.

## 6. Không dùng lại nhãn có/thiếu cũ

`recipe_ingredients.availability` trong DB phản ánh lần sinh online ban đầu. Khi gợi ý offline, engine phải tạo `RecipeMatch` mới gồm matched_names, missing_names, score và source_mode=LOCAL_HISTORY.

Không sửa snapshot, định lượng hoặc hướng dẫn gốc. Không ghi đè availability cũ bằng kết quả của lần input hiện tại. Khi mở từ lịch sử thông thường, hiển thị input cũ; khi mở từ kết quả offline, hiển thị so khớp input hiện tại.

Một công thức từng được sinh từ “trứng, cà chua” vẫn có thể xuất hiện khi người dùng nhập “trứng, hành”, nhưng cà chua phải chuyển thành nguyên liệu cần bổ sung trong ViewModel của lần đề xuất đó.

## 7. Chuyển chế độ khi mạng lỗi

- Có lựa chọn rõ ràng “AI trực tuyến” / “Từ lịch sử trên máy”. Chế độ local dùng được cả khi có Internet.
- Khi xác nhận mất mạng, hiển thị gợi ý chuyển local và giữ nguyên input.
- Khi request online timeout hoặc lỗi dịch vụ, hiện nút “Dùng lịch sử trên máy”. Không âm thầm gắn kết quả cũ vào nhãn “AI vừa gợi ý”.
- Connectivity indicator chỉ là tín hiệu hỗ trợ; mạng có kết nối vẫn có thể không truy cập backend. Vẫn phải bắt lỗi HTTP/timeout.
- Retry online giữ idempotency key; chuyển local không tiêu thụ quota và không tạo session AI online giả.
- Không tạo bản sao lịch sử cho mỗi lần xếp hạng offline. Có thể giữ lượt offline trong ViewModel, không cần analytics hay bảng mới ở MVP.

## 8. Retention và quyền sở hữu

- Mọi query lịch sử/candidate phải lọc owner_uid hiện tại.
- Giữ tối đa 100 session online gần nhất, đồng thời bỏ session cũ hơn 90 ngày.
- Sau khi dọn session, xóa snapshot không còn session tham chiếu và is_favorite=0. Món yêu thích không bị xóa theo tuổi lịch sử.
- Bỏ yêu thích không xóa món vẫn thuộc lịch sử còn giữ.
- Xóa lịch sử là thao tác có xác nhận; xóa session/input/link và dọn snapshot mồ côi, giữ yêu thích.
- Xóa toàn bộ dữ liệu tài khoản trên máy là thao tác riêng, có xác nhận.
- Cài mới/gỡ ứng dụng không có lịch sử trên máy khác vì MVP chưa đồng bộ cloud.
- Công thức cũ không hết hiệu lực thực phẩm theo tuổi cache. Timestamp chỉ nói khi nào AI sinh công thức, không nói nguyên liệu còn tươi.

## 9. Bổ sung cấu trúc code

```text
model/
    RecommendationSession.java
    RecipeMatch.java
    RecommendationMode.java       # ONLINE_AI, LOCAL_HISTORY
recommendation/
    IngredientNormalizer.java
    OfflineRecommendationEngine.java
data/local/
    HistoryLocalDataSource.java
data/repository/
    HistoryRepository.java
ui/history/
    HistoryFragment.java
    HistoryViewModel.java
    HistoryAdapter.java
```

`SuggestionViewModel` chọn AI repository hoặc HistoryRepository theo mode, chuyển dữ liệu thành chung kiểu `SuggestionUiState`. Lớp offline không gọi AiRepository.

## 10. Kiểm thử và demo cho giảng viên

| Ca | Expected Result |
|---|---|
| AI online thành công, chưa bấm yêu thích | Có session và snapshot; dùng lại offline được |
| Tắt mạng, nhập tên trùng món cũ | Có kết quả LOCAL_HISTORY, không có request HTTP |
| Input khác lần sinh đầu | Tính lại nguyên liệu thiếu, không dùng nhãn availability cũ |
| Không có lịch sử | Báo rõ, không tạo công thức hoặc giả AI |
| Có dữ liệu nhưng không giao nguyên liệu | Không gợi ý món không liên quan |
| Tên khác hoa/thường hoặc khoảng trắng | Match sau chuẩn hóa |
| Tên viết không dấu hoặc đồng nghĩa khác | Không tự cam kết match trong v1 |
| Chỉ có ảnh mới khi offline | Yêu cầu nhập tên, không gọi nhận diện |
| Tài khoản B mở khi A có lịch sử | Không dùng dữ liệu A làm candidate |
| Xóa lịch sử có món yêu thích | Giữ snapshot yêu thích, vẫn gợi ý offline từ món đó |
| Replay cùng response online | Không nhân đôi session/snapshot |
| Xoay màn hình và mở lại app offline | Không gửi AI lặp, lịch sử đã commit vẫn còn |

Kịch bản bảo vệ:

1. Có mạng, nhập “trứng, cà chua”, gọi AI thật.
2. Mở Lịch sử, chứng minh công thức đã lưu tự động dù chưa bấm yêu thích.
3. Tắt Wi-Fi/dữ liệu di động, không chỉ đổi nhãn trên app.
4. Nhập lại nguyên liệu, bấm Gợi ý từ lịch sử.
5. Chỉ rõ nhãn offline, thời điểm AI tạo và nguyên liệu cần bổ sung hiện tại.
6. Đổi input để chứng minh có tính toán lại, không trả một danh sách cố định.
7. Thử nguyên liệu không liên quan hoặc tài khoản chưa có cache để minh họa giới hạn.

Câu trả lời ngắn khi vấn đáp:

> Khi không có Internet, ứng dụng không gọi AI cloud để tạo công thức mới. Em lưu các công thức AI đã gợi ý vào SQLite, rồi dùng thuật toán so khớp nguyên liệu để xếp hạng và gợi ý lại trên máy. Vì vậy chức năng gợi ý vẫn hoạt động trong phạm vi dữ liệu đã có. Nếu chưa có công thức phù hợp thì ứng dụng thông báo cần kết nối để lấy gợi ý mới.
