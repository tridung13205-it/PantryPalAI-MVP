from concurrent.futures import ThreadPoolExecutor
from time import sleep
from typing import Any

import pytest

from app.auth.errors import AuthenticationError
from app.auth.verifier import FirebaseAdminTokenVerifier


class InvalidIdTokenError(Exception):
    pass


class ExpiredIdTokenError(InvalidIdTokenError):
    pass


class RevokedIdTokenError(InvalidIdTokenError):
    pass


class UserDisabledError(InvalidIdTokenError):
    pass


class FakeAuth:
    InvalidIdTokenError = InvalidIdTokenError
    ExpiredIdTokenError = ExpiredIdTokenError
    RevokedIdTokenError = RevokedIdTokenError
    UserDisabledError = UserDisabledError

    def __init__(self, result: Any) -> None:
        self.result = result
        self.calls: list[tuple[str, Any, bool]] = []

    def verify_id_token(self, token: str, *, app: Any, check_revoked: bool) -> Any:
        self.calls.append((token, app, check_revoked))
        if isinstance(self.result, Exception):
            raise self.result
        return self.result


class FakeFirebaseSdk:
    def __init__(self, auth_result: Any) -> None:
        self.auth = FakeAuth(auth_result)
        self.apps: dict[str, object] = {}
        self.initialize_calls: list[tuple[Any, dict[str, str], str]] = []

    def get_app(self, name: str) -> object:
        try:
            return self.apps[name]
        except KeyError as exc:
            raise ValueError("missing app") from exc

    def initialize_app(
        self, credential: Any, *, options: dict[str, str], name: str
    ) -> object:
        sleep(0.005)
        app = object()
        self.apps[name] = app
        self.initialize_calls.append((credential, options, name))
        return app

    @staticmethod
    def application_default() -> str:
        return "adc"

    def install(self, verifier: FirebaseAdminTokenVerifier) -> None:
        verifier._load_firebase_sdk = lambda: (  # type: ignore[method-assign]
            self.auth,
            self.get_app,
            self.initialize_app,
            self.application_default,
        )


def test_uses_named_project_app_and_checks_revocation() -> None:
    sdk = FakeFirebaseSdk({"uid": "user-1"})
    verifier = FirebaseAdminTokenVerifier("project-a")
    sdk.install(verifier)

    claims = verifier._verify_sync("token")

    assert claims == {"uid": "user-1"}
    assert sdk.initialize_calls[0][1] == {"projectId": "project-a"}
    assert sdk.initialize_calls[0][2].startswith("pantrypal-auth-")
    assert sdk.auth.calls == [("token", verifier._app, True)]


def test_concurrent_first_use_initializes_named_app_once() -> None:
    sdk = FakeFirebaseSdk({"uid": "user-1"})
    verifier = FirebaseAdminTokenVerifier("project-a")
    sdk.install(verifier)

    with ThreadPoolExecutor(max_workers=8) as executor:
        results = list(executor.map(verifier._verify_sync, ["token"] * 8))

    assert results == [{"uid": "user-1"}] * 8
    assert len(sdk.initialize_calls) == 1


@pytest.mark.parametrize(
    "failure",
    [
        InvalidIdTokenError(),
        ExpiredIdTokenError(),
        RevokedIdTokenError(),
        UserDisabledError(),
    ],
)
def test_token_failures_map_to_unauthenticated(failure: Exception) -> None:
    sdk = FakeFirebaseSdk(failure)
    verifier = FirebaseAdminTokenVerifier("project-a")
    sdk.install(verifier)

    with pytest.raises(AuthenticationError) as raised:
        verifier._verify_sync("token")

    assert raised.value.status_code == 401
    assert raised.value.code.value == "UNAUTHENTICATED"


def test_sdk_infrastructure_failure_maps_to_service_unavailable() -> None:
    sdk = FakeFirebaseSdk(ConnectionError("certificate endpoint unavailable"))
    verifier = FirebaseAdminTokenVerifier("project-a")
    sdk.install(verifier)

    with pytest.raises(AuthenticationError) as raised:
        verifier._verify_sync("token")

    assert raised.value.status_code == 503
    assert raised.value.code.value == "SERVICE_UNAVAILABLE"
    assert raised.value.retryable is True
    assert "certificate" not in raised.value.message
