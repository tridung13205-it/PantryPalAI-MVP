from fastapi import FastAPI

from app.api.health import router as health_router
from app.config import get_settings


def create_app() -> FastAPI:
    settings = get_settings()
    application = FastAPI(
        title=settings.app_name,
        version=settings.api_version,
        docs_url="/docs" if settings.app_env != "production" else None,
        redoc_url=None,
    )
    application.include_router(health_router)
    return application


app = create_app()
