from collections.abc import Mapping
from hashlib import sha256
from threading import Lock
from typing import Any, Protocol

from fastapi.concurrency import run_in_threadpool

from app.auth.errors import authentication_service_unavailable, unauthenticated


class TokenVerifier(Protocol):
    async def verify(self, token: str) -> Mapping[str, Any]: ...


class FirebaseAdminTokenVerifier:
    """Verify Firebase ID tokens for exactly one configured project."""

    _initialization_lock = Lock()

    def __init__(self, project_id: str) -> None:
        project_id = project_id.strip()
        if not project_id:
            raise ValueError("firebase_project_id must not be empty")
        self._project_id = project_id
        digest = sha256(project_id.encode("utf-8")).hexdigest()[:16]
        self._app_name = f"pantrypal-auth-{digest}"
        self._app: Any | None = None

    async def verify(self, token: str) -> Mapping[str, Any]:
        return await run_in_threadpool(self._verify_sync, token)

    @staticmethod
    def _load_firebase_sdk() -> tuple[Any, Any, Any, Any]:
        from firebase_admin import auth, get_app, initialize_app
        from firebase_admin.credentials import ApplicationDefault

        return auth, get_app, initialize_app, ApplicationDefault

    def _get_or_initialize_app(
        self,
        get_app: Any,
        initialize_app: Any,
        application_default: Any,
    ) -> Any:
        if self._app is not None:
            return self._app

        with self._initialization_lock:
            if self._app is not None:
                return self._app
            try:
                app = get_app(self._app_name)
            except ValueError:
                app = initialize_app(
                    application_default(),
                    options={"projectId": self._project_id},
                    name=self._app_name,
                )
            self._app = app
            return app

    def _verify_sync(self, token: str) -> Mapping[str, Any]:
        try:
            auth, get_app, initialize_app, application_default = self._load_firebase_sdk()
            app = self._get_or_initialize_app(get_app, initialize_app, application_default)
        except Exception as exc:
            raise authentication_service_unavailable() from exc

        token_error_types = tuple(
            error_type
            for name in (
                "InvalidIdTokenError",
                "ExpiredIdTokenError",
                "RevokedIdTokenError",
                "UserDisabledError",
            )
            if isinstance((error_type := getattr(auth, name, None)), type)
        )
        try:
            return auth.verify_id_token(token, app=app, check_revoked=True)
        except token_error_types as exc:
            raise unauthenticated() from exc
        except Exception as exc:
            raise authentication_service_unavailable() from exc
