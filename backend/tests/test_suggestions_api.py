import asyncio
from typing import Any
from uuid import UUID

from httpx import ASGITransport, AsyncClient

from app.ai.app_check import require_app_check
from app.ai.dependencies import get_suggestion_service
from app.ai.service import SuggestionResult
from app.auth.dependencies import AuthenticatedUser, require_verified_user
from app.main import create_app

REQUEST_ID = UUID("3951d2fc-14bf-4c30-8a24-68fb0e14d0ee")
KEY = "df9f0867-8ffe-4137-9fd5-df7ce4853150"


class StubService:
    def __init__(self) -> None:
        self.calls: list[dict[str, Any]] = []

    async def suggest(self, **kwargs: Any) -> SuggestionResult:
        self.calls.append(kwargs)
        return SuggestionResult(
            200,
            REQUEST_ID,
            {
                "request_id": str(REQUEST_ID),
                "source": "AI_GENERATED",
                "generated_at": "2026-11-24T03:00:00Z",
                "recipes": [],
            },
        )


async def post(body: dict[str, Any], service: StubService) -> Any:
    app = create_app()
    app.dependency_overrides[require_verified_user] = lambda: AuthenticatedUser(uid="user-a")
    app.dependency_overrides[require_app_check] = lambda: None
    app.dependency_overrides[get_suggestion_service] = lambda: service
    transport = ASGITransport(app=app)
    async with AsyncClient(transport=transport, base_url="http://test") as client:
        return await client.post(
            "/v1/recipe-suggestions",
            headers={"Idempotency-Key": KEY},
            json=body,
        )


def test_endpoint_uses_authenticated_uid_and_returns_request_id_header() -> None:
    service = StubService()

    response = asyncio.run(
        post(
            {"ingredients": ["Trứng"], "servings": 2, "max_recipes": 1},
            service,
        )
    )

    assert response.status_code == 200
    assert response.headers["X-Request-ID"] == str(REQUEST_ID)
    assert service.calls[0]["uid"] == "user-a"
    assert str(service.calls[0]["idempotency_key"]) == KEY


def test_endpoint_returns_standard_validation_envelope() -> None:
    service = StubService()

    response = asyncio.run(
        post(
            {"ingredients": ["Trứng"], "servings": 2, "max_recipes": 4},
            service,
        )
    )

    assert response.status_code == 422
    assert response.headers["X-Request-ID"] == response.json()["request_id"]
    assert response.json()["error"]["code"] == "VALIDATION_ERROR"
    assert service.calls == []
