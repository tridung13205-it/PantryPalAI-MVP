import json
from datetime import UTC, datetime

import pytest
from sqlalchemy.exc import SQLAlchemyError

from app.config import Settings
from app.db.session import check_database_readiness
from app.main import policy_error_response
from app.policy import dependencies
from app.policy.errors import PolicyError, database_service_unavailable
from app.policy.reservation import (
    Operation,
    RequestReservationService,
    _translate_database_errors,
)
from app.schemas.v1 import ErrorCode


class _ScalarResult:
    def scalar_one(self) -> int:
        return 1


class _Connection:
    def __enter__(self) -> "_Connection":
        return self

    def __exit__(self, *args: object) -> None:
        return None

    def execute(self, statement: object) -> _ScalarResult:
        return _ScalarResult()


class _ReadyEngine:
    def connect(self) -> _Connection:
        return _Connection()


class _BrokenEngine:
    def connect(self) -> _Connection:
        raise SQLAlchemyError("postgresql://user:secret@database/internal")


def test_readiness_executes_database_probe() -> None:
    check_database_readiness(_ReadyEngine())  # type: ignore[arg-type]


def test_database_failure_is_sanitized_as_service_unavailable() -> None:
    with pytest.raises(PolicyError) as raised:
        check_database_readiness(_BrokenEngine())  # type: ignore[arg-type]

    assert raised.value.code == ErrorCode.SERVICE_UNAVAILABLE
    assert raised.value.status_code == 503
    assert raised.value.retryable is True
    assert "secret" not in raised.value.message
    assert "postgresql" not in raised.value.message


def test_service_unavailable_response_uses_standard_envelope_without_db_details() -> None:
    response = policy_error_response(database_service_unavailable(), "request-123")
    body = json.loads(response.body)

    assert response.status_code == 503
    assert response.headers["X-Request-ID"] == "request-123"
    assert body == {
        "request_id": "request-123",
        "error": {
            "code": "SERVICE_UNAVAILABLE",
            "message": "Database policy service is temporarily unavailable",
            "retryable": True,
            "retry_after_seconds": None,
        },
    }


def test_policy_service_translates_session_failure_without_leaking_dsn() -> None:
    def broken_session_factory() -> object:
        raise SQLAlchemyError("postgresql://user:secret@database/internal")

    service = RequestReservationService(
        broken_session_factory,  # type: ignore[arg-type]
        Settings(app_env="test", database_url="postgresql+psycopg://unused"),
    )

    with pytest.raises(PolicyError) as raised:
        service.get_usage("user-a")

    assert raised.value.code == ErrorCode.SERVICE_UNAVAILABLE
    assert "secret" not in raised.value.message


def test_policy_dependency_translates_malformed_database_url(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    def malformed_database_url() -> object:
        raise SQLAlchemyError("malformed postgresql://user:secret@database/internal")

    dependencies.get_reservation_service.cache_clear()
    monkeypatch.setattr(dependencies, "get_session_factory", malformed_database_url)

    with pytest.raises(PolicyError) as raised:
        dependencies.get_reservation_service()

    dependencies.get_reservation_service.cache_clear()
    assert raised.value.code == ErrorCode.SERVICE_UNAVAILABLE
    assert raised.value.status_code == 503
    assert "secret" not in raised.value.message


def test_retry_after_rounds_up_fractional_seconds() -> None:
    now = datetime(2026, 11, 24, 10, 15, 0, 100_000, tzinfo=UTC)
    service = RequestReservationService(
        lambda: None,  # type: ignore[arg-type]
        Settings(app_env="test", database_url="postgresql+psycopg://unused"),
        lambda: now,
    )

    specs = service._counter_specs("user-a", Operation.SUGGEST, now)

    assert specs[2].retry_after_seconds == 60


def test_policy_error_passes_through_database_error_boundary() -> None:
    expected = PolicyError(ErrorCode.QUOTA_EXCEEDED, "AI quota exceeded", 429)

    with pytest.raises(PolicyError) as raised, _translate_database_errors():
        raise expected

    assert raised.value is expected
