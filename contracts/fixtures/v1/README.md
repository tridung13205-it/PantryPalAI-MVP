# API v1 contract fixtures

Các file trong `valid/` phải được backend Pydantic models chấp nhận và các file trong `invalid/` phải bị từ chối. Tên file invalid mô tả quy tắc bị vi phạm.

Android DTO/parser phải sử dụng trực tiếp bộ fixture này khi được triển khai ở Issue #11. T02 chốt dữ liệu chuẩn nhưng chưa tuyên bố Android parity khi parser chưa tồn tại.

| Fixture | Model |
|---|---|
| `recognition_response*.json` | `IngredientRecognitionResponse` |
| `suggestion_request*.json` | `RecipeSuggestionRequest` |
| `suggestion_response*.json` | `RecipeSuggestionResponse` |
| `usage_response*.json` | `UsageResponse` |
| `error_response*.json` | `ErrorEnvelope` |

Fixtures không chứng minh Gemini hoặc endpoint live hoạt động. Chúng chỉ khóa cấu trúc JSON v1.
