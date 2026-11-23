import pytest
from fastapi.security import HTTPAuthorizationCredentials

from app.auth.dependencies import (
    AuthenticatedUser,
    authenticated_user_from_claims,
    require_bearer_token,
)
from app.auth.errors import AuthenticationError


def test_verified_email_returns_uid_from_verified_claims() -> None:
    user = authenticated_user_from_claims({"uid": "user-123", "email_verified": True})

    assert user == AuthenticatedUser(uid="user-123")


@pytest.mark.parametrize(
    "credentials",
    [None, HTTPAuthorizationCredentials(scheme="Basic", credentials="test-token")],
)
def test_missing_or_wrong_authorization_scheme_is_rejected(
    credentials: HTTPAuthorizationCredentials | None,
) -> None:
    with pytest.raises(AuthenticationError) as raised:
        require_bearer_token(credentials)

    assert raised.value.status_code == 401
    assert raised.value.code.value == "UNAUTHENTICATED"
    assert raised.value.retryable is False


def test_bearer_token_is_extracted_without_modification() -> None:
    credentials = HTTPAuthorizationCredentials(scheme="Bearer", credentials="test-token")

    assert require_bearer_token(credentials) == "test-token"


def test_unverified_email_is_forbidden() -> None:
    with pytest.raises(AuthenticationError) as raised:
        authenticated_user_from_claims({"uid": "user-123", "email_verified": False})

    assert raised.value.status_code == 403
    assert raised.value.code.value == "EMAIL_NOT_VERIFIED"
    assert raised.value.retryable is False


def test_missing_uid_is_rejected() -> None:
    with pytest.raises(AuthenticationError) as raised:
        authenticated_user_from_claims({"email_verified": True})

    assert raised.value.status_code == 401
    assert raised.value.code.value == "UNAUTHENTICATED"
