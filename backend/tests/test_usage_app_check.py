import asyncio
from datetime import UTC, datetime
from typing import Any

from httpx import ASGITransport, AsyncClient

from app.ai.app_check import require_app_check
from app.auth.dependencies import AuthenticatedUser, require_verified_user
from app.main import create_app
from app.policy.dependencies import get_reservation_service
from app.policy.reservation import UsageSnapshot


class StubUsageService:
    def get_usage(self, uid: str) -> UsageSnapshot:
        assert uid == "user-a"
        return UsageSnapshot(20, 3, 17, 2, 1, datetime(2026, 11, 25, tzinfo=UTC))


def test_usage_endpoint_executes_app_check_dependency() -> None:
    checked: list[bool] = []
    app = create_app()
    app.dependency_overrides[require_verified_user] = lambda: AuthenticatedUser(uid="user-a")
    app.dependency_overrides[require_app_check] = lambda: checked.append(True)
    app.dependency_overrides[get_reservation_service] = StubUsageService

    async def get_usage() -> Any:
        transport = ASGITransport(app=app)
        async with AsyncClient(transport=transport, base_url="http://test") as client:
            return await client.get("/v1/usage")

    response = asyncio.run(get_usage())

    assert response.status_code == 200
    assert response.json()["used_units"] == 3
    assert checked == [True]
