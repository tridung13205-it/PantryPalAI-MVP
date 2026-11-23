from uuid import uuid4

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

from app.api.health import router as health_router
from app.auth.errors import AuthenticationError
from app.config import get_settings


def create_app() -> FastAPI:
    settings = get_settings()
    application = FastAPI(
        title=settings.app_name,
        version=settings.api_version,
        docs_url="/docs" if settings.app_env != "production" else None,
        redoc_url=None,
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

    application.include_router(health_router)
    return application


app = create_app()
