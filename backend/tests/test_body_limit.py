import asyncio
import json
from typing import Any

from app.middleware.body_limit import RequestBodyLimitMiddleware


async def downstream(scope: Any, receive: Any, send: Any) -> None:
    while True:
        message = await receive()
        if not message.get("more_body", False):
            break
    await send({"type": "http.response.start", "status": 204, "headers": []})
    await send({"type": "http.response.body", "body": b""})


async def exercise(
    chunks: list[bytes],
    content_length: int | None = None,
    *,
    path: str = "/v1/recipe-suggestions",
    max_bytes: int = 16 * 1024,
) -> list[Any]:
    messages = [
        {
            "type": "http.request",
            "body": chunk,
            "more_body": index < len(chunks) - 1,
        }
        for index, chunk in enumerate(chunks)
    ]
    sent: list[Any] = []

    async def receive() -> Any:
        return messages.pop(0)

    async def send(message: Any) -> None:
        sent.append(message)

    headers = []
    if content_length is not None:
        headers.append((b"content-length", str(content_length).encode("ascii")))
    scope = {
        "type": "http",
        "method": "POST",
        "path": path,
        "headers": headers,
    }
    middleware = RequestBodyLimitMiddleware(
        downstream,  # type: ignore[arg-type]
        path=path,
        max_bytes=max_bytes,
    )
    await middleware(scope, receive, send)  # type: ignore[arg-type]
    return sent


def response_status(messages: list[Any]) -> int:
    return next(
        message["status"]
        for message in messages
        if message["type"] == "http.response.start"
    )


def response_json(messages: list[Any]) -> dict[str, Any]:
    body = b"".join(
        message.get("body", b"")
        for message in messages
        if message["type"] == "http.response.body"
    )
    return json.loads(body)


def test_exact_16_kib_body_is_allowed() -> None:
    messages = asyncio.run(exercise([b"a" * (16 * 1024)], 16 * 1024))

    assert response_status(messages) == 204


def test_content_length_over_16_kib_is_rejected() -> None:
    messages = asyncio.run(exercise([b"ignored"], 16 * 1024 + 1))

    assert response_status(messages) == 413
    assert response_json(messages)["error"]["code"] == "PAYLOAD_TOO_LARGE"


def test_chunked_body_is_counted_and_rejected_after_crossing_limit() -> None:
    messages = asyncio.run(exercise([b"a" * 9000, b"b" * 8000]))

    assert response_status(messages) == 413
    body = response_json(messages)
    assert body["error"]["code"] == "PAYLOAD_TOO_LARGE"
    assert body["request_id"]


def test_recognition_chunked_body_is_limited_to_three_mib() -> None:
    messages = asyncio.run(
        exercise(
            [b"a" * (2 * 1024 * 1024), b"b" * (1024 * 1024 + 1)],
            path="/v1/ingredient-recognitions",
            max_bytes=3 * 1024 * 1024,
        )
    )

    assert response_status(messages) == 413
    assert response_json(messages)["error"]["code"] == "PAYLOAD_TOO_LARGE"
