from dataclasses import dataclass

from app.schemas.v1 import ErrorCode


@dataclass(frozen=True, slots=True)
class AuthenticationError(Exception):
    code: ErrorCode
    message: str
    status_code: int
    retryable: bool = False


def unauthenticated(message: str = "Firebase ID token is invalid") -> AuthenticationError:
    return AuthenticationError(ErrorCode.UNAUTHENTICATED, message, 401)


def email_not_verified() -> AuthenticationError:
    return AuthenticationError(
        ErrorCode.EMAIL_NOT_VERIFIED,
        "Email address must be verified before using AI features",
        403,
    )


def authentication_service_unavailable() -> AuthenticationError:
    return AuthenticationError(
        ErrorCode.SERVICE_UNAVAILABLE,
        "Authentication service is temporarily unavailable",
        503,
        retryable=True,
    )


def app_check_failed() -> AuthenticationError:
    return AuthenticationError(
        ErrorCode.APP_CHECK_FAILED,
        "Firebase App Check token is invalid",
        403,
    )
