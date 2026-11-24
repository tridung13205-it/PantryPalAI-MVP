from dataclasses import dataclass

from app.schemas.v1 import ErrorCode


@dataclass(frozen=True, slots=True)
class PolicyError(Exception):
    code: ErrorCode
    message: str
    status_code: int
    retryable: bool = False
    retry_after_seconds: int | None = None


def database_service_unavailable() -> PolicyError:
    return PolicyError(
        ErrorCode.SERVICE_UNAVAILABLE,
        "Database policy service is temporarily unavailable",
        503,
        retryable=True,
    )
