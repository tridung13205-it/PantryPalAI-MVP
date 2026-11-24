from uuid import uuid4

from starlette.responses import JSONResponse
from starlette.types import ASGIApp, Message, Receive, Scope, Send

from app.schemas.v1 import ErrorCode


class RequestBodyTooLarge(Exception):
    pass


class RequestBodyLimitMiddleware:
    """Count bytes received from ASGI, including requests without Content-Length."""

    def __init__(
        self,
        app: ASGIApp,
        *,
        path: str,
        max_bytes: int,
        message: str = "Request body exceeds the allowed limit",
    ) -> None:
        self._app = app
        self._path = path
        self._max_bytes = max_bytes
        self._message = message

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if not self._applies(scope):
            await self._app(scope, receive, send)
            return

        content_length = self._content_length(scope)
        if content_length is not None and content_length > self._max_bytes:
            await self._reject(scope, receive, send, self._message)
            return

        received = 0

        async def limited_receive() -> Message:
            nonlocal received
            message = await receive()
            if message["type"] == "http.request":
                received += len(message.get("body", b""))
                if received > self._max_bytes:
                    raise RequestBodyTooLarge
            return message

        try:
            await self._app(scope, limited_receive, send)
        except RequestBodyTooLarge:
            await self._reject(scope, receive, send, self._message)

    def _applies(self, scope: Scope) -> bool:
        return (
            scope["type"] == "http"
            and scope.get("method") == "POST"
            and scope.get("path") == self._path
        )

    @staticmethod
    def _content_length(scope: Scope) -> int | None:
        for name, value in scope.get("headers", []):
            if name.lower() == b"content-length":
                try:
                    return int(value)
                except ValueError:
                    return None
        return None

    @staticmethod
    async def _reject(
        scope: Scope,
        receive: Receive,
        send: Send,
        message: str,
    ) -> None:
        request_id = str(uuid4())
        response = JSONResponse(
            status_code=413,
            content={
                "request_id": request_id,
                "error": {
                    "code": ErrorCode.PAYLOAD_TOO_LARGE.value,
                    "message": message,
                    "retryable": False,
                    "retry_after_seconds": None,
                },
            },
            headers={"X-Request-ID": request_id},
        )
        await response(scope, receive, send)
