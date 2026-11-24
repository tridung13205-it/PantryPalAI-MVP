from dataclasses import dataclass
from uuid import UUID

from app.schemas.v1 import ErrorCode


@dataclass(slots=True)
class PolicyError(Exception):
    code: ErrorCode
    message: str
    status_code: int
    retryable: bool = False
    retry_after_seconds: int | None = None
    request_id: UUID | None = None


def database_service_unavailable() -> PolicyError:
    return PolicyError(
        ErrorCode.SERVICE_UNAVAILABLE,
        "Database policy service is temporarily unavailable",
        503,
        retryable=True,
    )
