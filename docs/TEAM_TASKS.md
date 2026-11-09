# Phân chia công việc nhóm PantryPal AI MVP

Backlog chính thức được quản lý bằng [GitHub Issues](https://github.com/tridung13205-it/PantryPalAI-MVP/issues) và 4 milestone. Tài liệu này giúp nhóm nhìn nhanh ownership và dependency.

## 1. Vai trò

| Thành viên | Ownership chính |
|---|---|
| TV1 | SQLite, repository, lịch sử, yêu thích, offline recommendation, data tests |
| TV2 | FastAPI, Firebase verification, PostgreSQL quota, Gemini, staging |
| TV3 | Android UI, Firebase client, Retrofit, camera, CI và tài liệu phát hành |

Thay `TV1`, `TV2`, `TV3` bằng tên và GitHub username sau khi các thành viên chấp nhận lời mời vào repository.

## 2. Backlog chính thức

### M1 — Foundation and Offline Core

| Issue | Owner | Phụ thuộc |
|---|---|---|
| [#1 — Khởi tạo monorepo Android và FastAPI](https://github.com/tridung13205-it/PantryPalAI-MVP/issues/1) | TV3 | — |
| [#2 — Chốt API v1 và contract fixtures](https://github.com/tridung13205-it/PantryPalAI-MVP/issues/2) | TV2 | #1 |
| [#3 — Tạo schema SQLite 7 bảng và migration](https://github.com/tridung13205-it/PantryPalAI-MVP/issues/3) | TV1 | #1 |
| [#4 — Lưu lịch sử AI bằng transaction](https://github.com/tridung13205-it/PantryPalAI-MVP/issues/4) | TV1 | #2, #3 |
| [#5 — Xây dựng OfflineRecommendationEngine](https://github.com/tridung13205-it/PantryPalAI-MVP/issues/5) | TV1 | #3, #4 |
| [#6 — Thiết lập CI và bảo vệ nhánh main](https://github.com/tridung13205-it/PantryPalAI-MVP/issues/6) | TV3 | #1 |

### M2 — Secure Backend and Live Text AI

| Issue | Owner | Phụ thuộc |
|---|---|---|
| [#7 — Tích hợp Firebase Auth trên Android](https://github.com/tridung13205-it/PantryPalAI-MVP/issues/7) | TV3 | #1 |
| [#8 — Bảo vệ FastAPI bằng Firebase token](https://github.com/tridung13205-it/PantryPalAI-MVP/issues/8) | TV2 | #2 |
| [#9 — Cài quota và idempotency PostgreSQL](https://github.com/tridung13205-it/PantryPalAI-MVP/issues/9) | TV2 | #8 |
| [#10 — Tích hợp Gemini gợi ý món ăn](https://github.com/tridung13205-it/PantryPalAI-MVP/issues/10) | TV2 | #2, #8, #9 |
| [#11 — Hoàn thiện luồng nhập tay online](https://github.com/tridung13205-it/PantryPalAI-MVP/issues/11) | TV3 | #4, #7, #8, #10 |

### M3 — Offline UI, Image and Quality

| Issue | Owner | Phụ thuộc |
|---|---|---|
| [#12 — History, Favorites và Offline UI](https://github.com/tridung13205-it/PantryPalAI-MVP/issues/12) | TV1 + TV3 | #5, #11 |
| [#13 — AI nhận diện nguyên liệu từ ảnh](https://github.com/tridung13205-it/PantryPalAI-MVP/issues/13) | TV2 | #8, #9, #10 |
| [#14 — Camera, Photo Picker và luồng ảnh](https://github.com/tridung13205-it/PantryPalAI-MVP/issues/14) | TV3 | #11, #13 |
| [#15 — Chạy ma trận kiểm thử MVP](https://github.com/tridung13205-it/PantryPalAI-MVP/issues/15) | TV1 điều phối | #12, #14 |

### M4 — Staging, Delivery and Submission

| Issue | Owner | Phụ thuộc |
|---|---|---|
| [#16 — Tự động triển khai backend staging](https://github.com/tridung13205-it/PantryPalAI-MVP/issues/16) | TV2 | #10, #13, #15 |
| [#17 — Đóng gói APK và tài liệu đồ án](https://github.com/tridung13205-it/PantryPalAI-MVP/issues/17) | TV3 điều phối | #15, #16 |

## 3. Thứ tự triển khai

```text
#1 Monorepo
 ├─> #2 API contract ─> #8 Auth backend ─> #9 Quota ─> #10 Gemini
 ├─> #3 SQLite ─> #4 Transaction ─> #5 Offline engine
 ├─> #6 CI/main protection
 └─> #7 Firebase Android

#4 + #7 + #8 + #10 ─> #11 Online text flow
#5 + #11 ─> #12 Offline UI
#10 ─> #13 Image AI ─> #14 Camera flow
#12 + #14 ─> #15 QA ─> #16 Staging ─> #17 Release
```

## 4. Cách nhận task

1. Mỗi người chỉ nhận tối đa một Issue ở trạng thái đang làm.
2. Tự gán Assignee và ghi comment `Bắt đầu: ngày ...`.
3. Tạo branch từ `main`: `feat/issue-05-offline-engine`.
4. Mỗi Pull Request giải quyết một Issue và ghi `Closes #5`.
5. PR phải có kết quả test; thay đổi UI phải có ảnh hoặc video.
6. Chỉ merge khi CI thành công và có ít nhất một người khác review.

## 5. Sprint đầu tiên

- TV3 nhận #1: tạo Android/FastAPI skeleton.
- Khi #1 có cấu trúc ổn định, TV1 nhận #3 và TV2 nhận #2 để làm song song.
- TV3 tiếp tục #6 sau khi lệnh build/test thật đã tồn tại.
- Không bắt đầu tích hợp Gemini hoặc camera trước khi API contract và luồng nhập tay ổn định.
