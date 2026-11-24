import asyncio
from typing import Any

import pytest

from app.ai.app_check import require_app_check
from app.auth.errors import AuthenticationError
from app.config import Settings
from app.schemas.v1 import ErrorCode


class FakeVerifier:
    def __init__(self) -> None:
        self.tokens: list[str] = []

    async def verify(self, token: str) -> dict[str, Any]:
        self.tokens.append(token)
        return {"app_id": "test-app"}


def test_optional_app_check_allows_local_request_without_token() -> None:
    asyncio.run(require_app_check(None, None))


def test_required_app_check_rejects_missing_token() -> None:
    with pytest.raises(AuthenticationError) as raised:
        asyncio.run(require_app_check(None, FakeVerifier()))

    assert raised.value.code == ErrorCode.APP_CHECK_FAILED


def test_required_app_check_verifies_token() -> None:
    verifier = FakeVerifier()

    asyncio.run(require_app_check("app-check-token", verifier))

    assert verifier.tokens == ["app-check-token"]


def test_staging_rejects_fake_provider_or_disabled_app_check() -> None:
    with pytest.raises(ValueError, match="Gemini provider"):
        Settings(app_env="staging", ai_provider="fake")
    with pytest.raises(ValueError, match="App Check"):
        Settings(
            app_env="staging",
            ai_provider="gemini",
            gemini_api_key="placeholder",
            gemini_model="configured-model",
            app_check_required=False,
        )
