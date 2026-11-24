import asyncio
from io import BytesIO
from typing import Any
from uuid import UUID

from httpx import ASGITransport, AsyncClient
from PIL import Image

from app.ai.app_check import require_app_check
from app.ai.dependencies import get_recognition_service
from app.ai.recognition_service import RecognitionResult
from app.auth.dependencies import AuthenticatedUser, require_verified_user
from app.main import create_app

REQUEST_ID = UUID("1d30321f-e3c3-4bfb-a9c2-d4e5f0c8c1aa")
KEY = "df9f0867-8ffe-4137-9fd5-df7ce4853150"


def png_bytes() -> bytes:
    output = BytesIO()
    Image.new("RGB", (8, 6), (10, 120, 30)).save(output, format="PNG")
    return output.getvalue()


class StubService:
    def __init__(self) -> None:
        self.calls: list[dict[str, Any]] = []

    async def recognize(self, **kwargs: Any) -> RecognitionResult:
        self.calls.append(kwargs)
        return RecognitionResult(
            200,
            REQUEST_ID,
            {
                "request_id": str(REQUEST_ID),
                "source": "AI_GENERATED",
                "ingredients": [],
                "requires_confirmation": True,
            },
        )


async def post(
    service: StubService,
    *,
    files: list[tuple[str, tuple[str, bytes, str]]],
    data: dict[str, str] | None = None,
) -> Any:
    app = create_app()
    app.dependency_overrides[require_verified_user] = lambda: AuthenticatedUser(uid="user-a")
    app.dependency_overrides[require_app_check] = lambda: None
    app.dependency_overrides[get_recognition_service] = lambda: service
    transport = ASGITransport(app=app)
    async with AsyncClient(transport=transport, base_url="http://test") as client:
        return await client.post(
            "/v1/ingredient-recognitions",
            headers={"Idempotency-Key": KEY},
            files=files,
            data=data,
        )


async def post_malformed(service: StubService) -> Any:
    app = create_app()
    app.dependency_overrides[require_verified_user] = lambda: AuthenticatedUser(uid="user-a")
    app.dependency_overrides[require_app_check] = lambda: None
    app.dependency_overrides[get_recognition_service] = lambda: service
    transport = ASGITransport(app=app)
    async with AsyncClient(transport=transport, base_url="http://test") as client:
        return await client.post(
            "/v1/ingredient-recognitions",
            headers={
                "Idempotency-Key": KEY,
                "Content-Type": "multipart/form-data; boundary=broken",
            },
            content=b"--broken\r\ninvalid",
        )


def test_endpoint_accepts_exactly_one_valid_image() -> None:
    service = StubService()
    raw = png_bytes()

    response = asyncio.run(
        post(service, files=[("image", ("pantry.png", raw, "image/png"))])
    )

    assert response.status_code == 200
    assert response.headers["X-Request-ID"] == str(REQUEST_ID)
    assert service.calls[0]["uid"] == "user-a"
    assert service.calls[0]["raw_image_bytes"] == raw
    assert service.calls[0]["image"].mime_type == "image/png"
    assert (service.calls[0]["image"].width, service.calls[0]["image"].height) == (8, 6)


def test_endpoint_rejects_extra_field_and_spoofed_mime() -> None:
    extra_service = StubService()
    extra = asyncio.run(
        post(
            extra_service,
            files=[("image", ("pantry.png", png_bytes(), "image/png"))],
            data={"url": "https://example.invalid/image.png"},
        )
    )
    assert extra.status_code == 400
    assert extra.json()["error"]["code"] == "INVALID_REQUEST"
    assert extra_service.calls == []

    spoofed_service = StubService()
    spoofed = asyncio.run(
        post(
            spoofed_service,
            files=[("image", ("pantry.jpg", png_bytes(), "image/jpeg"))],
        )
    )
    assert spoofed.status_code == 415
    assert spoofed.json()["error"]["code"] == "UNSUPPORTED_MEDIA_TYPE"
    assert spoofed_service.calls == []


def test_endpoint_rejects_multiple_files_fields_and_malformed_multipart() -> None:
    multiple_service = StubService()
    multiple = asyncio.run(
        post(
            multiple_service,
            files=[
                ("image", ("one.png", png_bytes(), "image/png")),
                ("image", ("two.png", png_bytes(), "image/png")),
            ],
        )
    )
    assert multiple.status_code == 400
    assert multiple.json()["error"]["code"] == "INVALID_REQUEST"
    assert multiple_service.calls == []

    field_service = StubService()
    field = asyncio.run(
        post(
            field_service,
            files=[("image", ("one.png", png_bytes(), "image/png"))],
            data={"note": "not allowed"},
        )
    )
    assert field.status_code == 400
    assert field.json()["error"]["code"] == "INVALID_REQUEST"
    assert field_service.calls == []

    malformed_service = StubService()
    malformed = asyncio.run(post_malformed(malformed_service))
    assert malformed.status_code == 400
    assert malformed.json()["error"]["code"] == "INVALID_REQUEST"
    assert "multipart" in malformed.json()["error"]["message"].lower()
    assert malformed_service.calls == []


def test_endpoint_enforces_two_mib_file_boundary() -> None:
    valid_png = png_bytes()
    exact = valid_png + b"\x00" * (2 * 1024 * 1024 - len(valid_png))
    exact_service = StubService()
    exact_response = asyncio.run(
        post(exact_service, files=[("image", ("exact.png", exact, "image/png"))])
    )
    assert exact_response.status_code == 200
    assert exact_service.calls[0]["raw_image_bytes"] == exact

    oversized_service = StubService()
    oversized = exact + b"\x00"
    oversized_response = asyncio.run(
        post(
            oversized_service,
            files=[("image", ("oversized.png", oversized, "image/png"))],
        )
    )
    assert oversized_response.status_code == 413
    assert oversized_response.json()["error"]["code"] == "PAYLOAD_TOO_LARGE"
    assert oversized_service.calls == []
