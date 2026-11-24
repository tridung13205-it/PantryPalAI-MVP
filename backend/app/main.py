from uuid import uuid4

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse

from app.api.health import router as health_router
from app.api.recognitions import router as recognitions_router
from app.api.suggestions import router as suggestions_router
from app.api.usage import router as usage_router
from app.auth.errors import AuthenticationError
from app.config import get_settings
from app.middleware.body_limit import RequestBodyLimitMiddleware
from app.policy.errors import PolicyError
from app.schemas.v1 import ErrorCode


def policy_error_response(exc: PolicyError, request_id: str) -> JSONResponse:
    headers = {"X-Request-ID": request_id}
    if exc.retry_after_seconds is not None:
        headers["Retry-After"] = str(exc.retry_after_seconds)
    return JSONResponse(
        status_code=exc.status_code,
        content={
            "request_id": request_id,
            "error": {
                "code": exc.code.value,
                "message": exc.message,
                "retryable": exc.retryable,
                "retry_after_seconds": exc.retry_after_seconds,
            },
        },
        headers=headers,
    )


def create_app() -> FastAPI:
    settings = get_settings()
    application = FastAPI(
        title=settings.app_name,
        version=settings.api_version,
        docs_url="/docs" if settings.app_env != "production" else None,
        redoc_url=None,
    )
    application.add_middleware(
        RequestBodyLimitMiddleware,
        path="/v1/recipe-suggestions",
        max_bytes=16 * 1024,
        message="Request body exceeds the 16 KiB limit",
    )
    application.add_middleware(
        RequestBodyLimitMiddleware,
        path="/v1/ingredient-recognitions",
        max_bytes=3 * 1024 * 1024,
        message="Multipart request body exceeds the 3 MiB limit",
    )

    @application.exception_handler(AuthenticationError)
    async def handle_authentication_error(
        request: Request, exc: AuthenticationError
    ) -> JSONResponse:
        request_id = str(uuid4())
        return JSONResponse(
            status_code=exc.status_code,
            content={
                "request_id": request_id,
                "error": {
                    "code": exc.code.value,
                    "message": exc.message,
                    "retryable": exc.retryable,
                    "retry_after_seconds": None,
                },
            },
            headers={"X-Request-ID": request_id},
        )

    @application.exception_handler(PolicyError)
    async def handle_policy_error(request: Request, exc: PolicyError) -> JSONResponse:
        return policy_error_response(exc, str(exc.request_id or uuid4()))

    @application.exception_handler(RequestValidationError)
    async def handle_validation_error(
        request: Request, exc: RequestValidationError
    ) -> JSONResponse:
        request_id = str(uuid4())
        return JSONResponse(
            status_code=422,
            content={
                "request_id": request_id,
                "error": {
                    "code": ErrorCode.VALIDATION_ERROR.value,
                    "message": "Request validation failed",
                    "retryable": False,
                    "retry_after_seconds": None,
                },
            },
            headers={"X-Request-ID": request_id},
        )

    application.include_router(health_router)
    application.include_router(usage_router)
    application.include_router(suggestions_router)
    application.include_router(recognitions_router)
    return application


app = create_app()
