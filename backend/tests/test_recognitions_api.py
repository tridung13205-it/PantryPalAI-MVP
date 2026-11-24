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
