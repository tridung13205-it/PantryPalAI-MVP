import asyncio
from typing import Any

import pytest
from google.genai import errors

from app.ai.gemini import GeminiRecipeAiProvider
from app.ai.models import ProviderRecognition
from app.ai.provider import AiProviderInvalidResponse, AiProviderUpstreamError


class FakeModels:
    def __init__(self, captured: dict[str, Any]) -> None:
        self._captured = captured

    async def generate_content(self, **kwargs: Any) -> Any:
        self._captured["generate"] = kwargs
        outcome = self._captured.get("outcome")
        if isinstance(outcome, BaseException):
            raise outcome
        if outcome is not None:
            return outcome
        return type(
            "Response",
            (),
            {
                "parsed": {
                    "recipes": [
                        {
                            "title": "Trứng hấp",
                            "cook_time_minutes": 10,
                            "servings": 2,
                            "ingredients": [{"name": "Trứng"}],
                            "steps": [{"instruction": "Hấp chín trứng."}],
                        }
                    ]
                },
                "text": None,
            },
        )()


class FakeAsyncClient:
    def __init__(self, captured: dict[str, Any]) -> None:
        self.models = FakeModels(captured)
        self.closed = False
        self._captured = captured

    async def aclose(self) -> None:
        self.closed = True
        close_error = self._captured.get("close_error")
        if isinstance(close_error, BaseException):
            raise close_error


class FakeClient:
    def __init__(self, captured: dict[str, Any], **kwargs: Any) -> None:
        captured["client"] = kwargs
        self.aio = FakeAsyncClient(captured)


def provider() -> GeminiRecipeAiProvider:
    return GeminiRecipeAiProvider(
        api_key="not-a-real-key",
        model="configured-model",
        connect_timeout_seconds=5,
        total_timeout_seconds=40,
        max_output_tokens=2048,
    )


def test_gemini_adapter_disables_retry_tools_and_continuation(monkeypatch: Any) -> None:
    captured: dict[str, Any] = {}
    monkeypatch.setattr(
        "app.ai.gemini.genai.Client",
        lambda **kwargs: FakeClient(captured, **kwargs),
    )
    adapter = provider()

    result = asyncio.run(adapter.suggest(["Trứng"], 2, 3))

    assert result.recipes[0].title == "Trứng hấp"
    http_options = captured["client"]["http_options"]
    assert http_options.retry_options.attempts == 1
    timeout = http_options.async_client_args["timeout"]
    assert timeout.connect == 5
    assert timeout.read == 40
    config = captured["generate"]["config"]
    assert config.tools == []
    assert config.automatic_function_calling.disable is True
    assert config.automatic_continuation is False
    assert captured["generate"]["model"] == "configured-model"


def test_gemini_api_error_is_sanitized_as_upstream_error(monkeypatch: Any) -> None:
    captured: dict[str, Any] = {"outcome": errors.APIError(503, {"secret": "detail"})}
    monkeypatch.setattr(
        "app.ai.gemini.genai.Client",
        lambda **kwargs: FakeClient(captured, **kwargs),
    )

    with pytest.raises(AiProviderUpstreamError):
        asyncio.run(provider().suggest(["Trứng"], 2, 1))


def test_malformed_structured_output_is_rejected(monkeypatch: Any) -> None:
    captured: dict[str, Any] = {
        "outcome": type("Response", (), {"parsed": {"recipes": []}, "text": None})()
    }
    monkeypatch.setattr(
        "app.ai.gemini.genai.Client",
        lambda **kwargs: FakeClient(captured, **kwargs),
    )

    with pytest.raises(AiProviderInvalidResponse):
        asyncio.run(provider().suggest(["Trứng"], 2, 1))


def test_cancellation_is_not_converted_to_upstream_error(monkeypatch: Any) -> None:
    captured: dict[str, Any] = {"outcome": asyncio.CancelledError()}
    monkeypatch.setattr(
        "app.ai.gemini.genai.Client",
        lambda **kwargs: FakeClient(captured, **kwargs),
    )

    with pytest.raises(asyncio.CancelledError):
        asyncio.run(provider().suggest(["Trứng"], 2, 1))


def test_client_close_failure_does_not_hide_valid_response(monkeypatch: Any) -> None:
    captured: dict[str, Any] = {"close_error": RuntimeError("close failed")}
    monkeypatch.setattr(
        "app.ai.gemini.genai.Client",
        lambda **kwargs: FakeClient(captured, **kwargs),
    )

    result = asyncio.run(provider().suggest(["Trứng"], 2, 1))

    assert result.recipes[0].title == "Trứng hấp"


def test_gemini_recognition_sends_inline_image_with_strict_config(monkeypatch: Any) -> None:
    captured: dict[str, Any] = {
        "outcome": type(
            "Response",
            (),
            {"parsed": {"ingredients": [{"name": "Cà chua"}]}, "text": None},
        )()
    }
    monkeypatch.setattr(
        "app.ai.gemini.genai.Client",
        lambda **kwargs: FakeClient(captured, **kwargs),
    )

    result = asyncio.run(provider().recognize(b"sanitized-image", "image/jpeg"))

    assert result.ingredients[0].name == "Cà chua"
    config = captured["generate"]["config"]
    assert config.response_schema is ProviderRecognition
    assert config.tools == []
    assert config.automatic_function_calling.disable is True
    assert config.automatic_continuation is False
    contents = captured["generate"]["contents"]
    assert contents[1].inline_data.mime_type == "image/jpeg"
    assert contents[1].inline_data.data == b"sanitized-image"
    assert captured["client"]["http_options"].retry_options.attempts == 1
