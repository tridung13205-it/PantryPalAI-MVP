import asyncio
from typing import Any

from app.ai.gemini import GeminiRecipeAiProvider


class FakeModels:
    def __init__(self, captured: dict[str, Any]) -> None:
        self._captured = captured

    async def generate_content(self, **kwargs: Any) -> Any:
        self._captured["generate"] = kwargs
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

    async def aclose(self) -> None:
        self.closed = True


class FakeClient:
    def __init__(self, captured: dict[str, Any], **kwargs: Any) -> None:
        captured["client"] = kwargs
        self.aio = FakeAsyncClient(captured)


def test_gemini_adapter_disables_retry_tools_and_continuation(monkeypatch: Any) -> None:
    captured: dict[str, Any] = {}
    monkeypatch.setattr(
        "app.ai.gemini.genai.Client",
        lambda **kwargs: FakeClient(captured, **kwargs),
    )
    provider = GeminiRecipeAiProvider(
        api_key="not-a-real-key",
        model="configured-model",
        connect_timeout_seconds=5,
        total_timeout_seconds=40,
        max_output_tokens=2048,
    )

    result = asyncio.run(provider.suggest(["Trứng"], 2, 3))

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
