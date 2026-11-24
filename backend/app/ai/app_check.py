from collections.abc import Mapping
from functools import lru_cache
from hashlib import sha256
from threading import Lock
from typing import Annotated, Any, Protocol

from fastapi import Depends, Header
from fastapi.concurrency import run_in_threadpool

from app.auth.errors import (
    app_check_failed,
    authentication_service_unavailable,
)
from app.config import get_settings


class AppCheckVerifier(Protocol):
    async def verify(self, token: str) -> Mapping[str, Any]: ...


class FirebaseAdminAppCheckVerifier:
    _initialization_lock = Lock()

    def __init__(self, project_id: str) -> None:
        digest = sha256(project_id.encode("utf-8")).hexdigest()[:16]
        self._project_id = project_id
        self._app_name = f"pantrypal-app-check-{digest}"
        self._app: Any | None = None

    async def verify(self, token: str) -> Mapping[str, Any]:
        return await run_in_threadpool(self._verify_sync, token)

    def _verify_sync(self, token: str) -> Mapping[str, Any]:
        try:
            from firebase_admin import app_check, get_app, initialize_app
            from firebase_admin.credentials import ApplicationDefault

            if self._app is None:
                with self._initialization_lock:
                    if self._app is None:
                        try:
                            self._app = get_app(self._app_name)
                        except ValueError:
                            self._app = initialize_app(
                                ApplicationDefault(),
                                options={"projectId": self._project_id},
                                name=self._app_name,
                            )
            return app_check.verify_token(token, app=self._app)
        except (
            app_check.DecodeError,
            app_check.ExpiredSignatureError,
            app_check.InvalidAudienceError,
            app_check.InvalidIssuerError,
            app_check.InvalidSignatureError,
            app_check.InvalidTokenError,
        ) as exc:
            raise app_check_failed() from exc
        except Exception as exc:
            raise authentication_service_unavailable() from exc


@lru_cache
def get_app_check_verifier() -> AppCheckVerifier | None:
    settings = get_settings()
    if not settings.app_check_required:
        return None
    if not settings.firebase_project_id:
        raise authentication_service_unavailable()
    return FirebaseAdminAppCheckVerifier(settings.firebase_project_id)


async def require_app_check(
    token: Annotated[str | None, Header(alias="X-Firebase-AppCheck")] = None,
    verifier: Annotated[AppCheckVerifier | None, Depends(get_app_check_verifier)] = None,
) -> None:
    if verifier is None:
        return
    if token is None or not token.strip():
        raise app_check_failed()
    await verifier.verify(token)
