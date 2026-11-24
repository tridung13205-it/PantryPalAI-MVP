import json
from collections.abc import Callable
from contextlib import contextmanager
from dataclasses import dataclass
from datetime import UTC, datetime, timedelta
from enum import StrEnum
from hashlib import sha256
from math import ceil
from typing import Any
from uuid import UUID, uuid4

from sqlalchemy import delete, select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Session, sessionmaker

from app.config import Settings
from app.db.models import AiRequest, UsageCounter
from app.policy.errors import PolicyError, database_service_unavailable
from app.schemas.v1 import ErrorCode


class Operation(StrEnum):
    RECOGNIZE = "recognize"
    SUGGEST = "suggest"


class ReservationKind(StrEnum):
    NEW = "NEW"
    REPLAY = "REPLAY"


@dataclass(frozen=True, slots=True)
class Reservation:
    kind: ReservationKind
    request_id: UUID
    http_status: int | None = None
    response_json: dict[str, Any] | None = None
    error_code: str | None = None


@dataclass(frozen=True, slots=True)
class UsageSnapshot:
    daily_limit_units: int
    used_units: int
    remaining_units: int
    recognition_cost_units: int
    suggestion_cost_units: int
    resets_at: datetime


@dataclass(frozen=True, slots=True)
class CleanupResult:
    deleted_requests: int
    deleted_counters: int


@dataclass(frozen=True, slots=True)
class _CounterSpec:
    scope_key: str
    window_start: datetime
    window_seconds: int
    limit_units: int
    increment: int
    error_code: ErrorCode
    retry_after_seconds: int


def canonical_request_hash(operation: Operation, payload: Any) -> str:
    canonical = json.dumps(
        {"operation": operation.value, "payload": payload},
        ensure_ascii=False,
        separators=(",", ":"),
        sort_keys=True,
        allow_nan=False,
    ).encode("utf-8")
    return sha256(canonical).hexdigest()


def image_request_hash(image_bytes: bytes) -> str:
    """Hash received bytes only; multipart filename and boundary are intentionally excluded."""
    return canonical_request_hash(Operation.RECOGNIZE, {"sha256": sha256(image_bytes).hexdigest()})


def utc_day_start(now: datetime) -> datetime:
    now = _as_utc(now)
    return now.replace(hour=0, minute=0, second=0, microsecond=0)


def utc_minute_start(now: datetime) -> datetime:
    now = _as_utc(now)
    return now.replace(second=0, microsecond=0)


class RequestReservationService:
    def __init__(
        self,
        session_factory: sessionmaker[Session],
        settings: Settings,
        clock: Callable[[], datetime] | None = None,
    ) -> None:
        self._session_factory = session_factory
        self._settings = settings
        self._clock = clock or (lambda: datetime.now(UTC))

    def reserve(
        self,
        *,
        uid: str,
        idempotency_key: UUID,
        operation: Operation,
        request_hash: str,
    ) -> Reservation:
        now = _as_utc(self._clock())
        request_id = uuid4()
        pending_error: PolicyError | None = None
        reservation: Reservation | None = None

        with _translate_database_errors(), self._session_factory() as session, session.begin():
            inserted_request_id = session.execute(
                insert(AiRequest)
                .values(
                    uid=uid,
                    idempotency_key=idempotency_key,
                    request_id=request_id,
                    operation=operation.value,
                    request_hash=request_hash,
                    status="IN_PROGRESS",
                    created_at=now,
                    deadline_at=(
                        now + timedelta(seconds=self._settings.request_deadline_seconds)
                    ),
                    expires_at=(now + timedelta(seconds=self._settings.idempotency_ttl_seconds)),
                )
                .on_conflict_do_nothing(
                    index_elements=[AiRequest.uid, AiRequest.idempotency_key]
                )
                .returning(AiRequest.request_id)
            ).scalar_one_or_none()

            if inserted_request_id is None:
                existing = session.execute(
                    select(AiRequest)
                    .where(
                        AiRequest.uid == uid,
                        AiRequest.idempotency_key == idempotency_key,
                    )
                    .with_for_update()
                ).scalar_one()
                reservation, pending_error = self._classify_existing(
                    existing, operation, request_hash, now
                )
            else:
                self._consume_quota(session, uid, operation, now)
                reservation = Reservation(ReservationKind.NEW, inserted_request_id)

        if pending_error is not None:
            raise pending_error
        if reservation is None:  # pragma: no cover - defensive invariant
            raise RuntimeError("reservation transaction produced no result")
        return reservation

    def complete(
        self,
        *,
        uid: str,
        idempotency_key: UUID,
        status: str,
        http_status: int,
        response_json: dict[str, Any],
        error_code: str | None = None,
    ) -> None:
        if status not in {"SUCCEEDED", "FAILED"}:
            raise ValueError("completion status must be SUCCEEDED or FAILED")
        with _translate_database_errors(), self._session_factory() as session, session.begin():
            request = session.execute(
                select(AiRequest)
                .where(
                    AiRequest.uid == uid,
                    AiRequest.idempotency_key == idempotency_key,
                )
                .with_for_update()
            ).scalar_one()
            if request.status != "IN_PROGRESS":
                raise ValueError("only IN_PROGRESS requests can be completed")
            request.status = status
            request.http_status = http_status
            request.response_json = response_json
            request.error_code = error_code

    def get_usage(self, uid: str) -> UsageSnapshot:
        now = _as_utc(self._clock())
        start = utc_day_start(now)
        with _translate_database_errors(), self._session_factory() as session:
            counter = session.execute(
                select(UsageCounter.used_units, UsageCounter.limit_units).where(
                    UsageCounter.scope_key == f"user:{uid}:ai",
                    UsageCounter.window_start == start,
                    UsageCounter.window_seconds == 86400,
                )
            ).one_or_none()
        used_units = counter.used_units if counter is not None else 0
        limit = counter.limit_units if counter is not None else self._settings.daily_user_units
        return UsageSnapshot(
            daily_limit_units=limit,
            used_units=min(used_units, limit),
            remaining_units=max(0, limit - used_units),
            recognition_cost_units=self._settings.recognition_cost_units,
            suggestion_cost_units=self._settings.suggestion_cost_units,
            resets_at=start + timedelta(days=1),
        )

    def cleanup_expired(self) -> CleanupResult:
        now = _as_utc(self._clock())
        counter_cutoff = now - timedelta(days=7)
        with _translate_database_errors(), self._session_factory() as session, session.begin():
            deleted_requests = session.execute(
                delete(AiRequest).where(AiRequest.expires_at <= now)
            ).rowcount
            deleted_counters = session.execute(
                delete(UsageCounter).where(UsageCounter.window_start < counter_cutoff)
            ).rowcount
        return CleanupResult(deleted_requests or 0, deleted_counters or 0)

    def _classify_existing(
        self,
        request: AiRequest,
        operation: Operation,
        request_hash: str,
        now: datetime,
    ) -> tuple[Reservation | None, PolicyError | None]:
        if request.operation != operation.value or request.request_hash != request_hash:
            return None, PolicyError(
                ErrorCode.IDEMPOTENCY_CONFLICT,
                "Idempotency key was already used with a different request",
                409,
                request_id=request.request_id,
            )
        if request.status in {"SUCCEEDED", "FAILED"}:
            return (
                Reservation(
                    ReservationKind.REPLAY,
                    request.request_id,
                    request.http_status,
                    request.response_json,
                    request.error_code,
                ),
                None,
            )
        if request.status == "IN_PROGRESS" and request.deadline_at <= now:
            request.status = "UNKNOWN"
        if request.status == "IN_PROGRESS":
            return None, PolicyError(
                ErrorCode.REQUEST_IN_PROGRESS,
                "Request is still being processed",
                409,
                retryable=True,
                retry_after_seconds=2,
                request_id=request.request_id,
            )
        return None, PolicyError(
            ErrorCode.REQUEST_OUTCOME_UNKNOWN,
            "The previous request outcome is unknown",
            409,
            request_id=request.request_id,
        )

    def _consume_quota(
        self, session: Session, uid: str, operation: Operation, now: datetime
    ) -> None:
        specs = self._counter_specs(uid, operation, now)
        for spec in specs:
            session.execute(
                insert(UsageCounter)
                .values(
                    scope_key=spec.scope_key,
                    window_start=spec.window_start,
                    window_seconds=spec.window_seconds,
                    used_units=0,
                    limit_units=spec.limit_units,
                )
                .on_conflict_do_nothing(
                    index_elements=[
                        UsageCounter.scope_key,
                        UsageCounter.window_start,
                        UsageCounter.window_seconds,
                    ]
                )
            )

        counters: list[tuple[UsageCounter, _CounterSpec]] = []
        for spec in specs:
            counter = session.execute(
                select(UsageCounter)
                .where(
                    UsageCounter.scope_key == spec.scope_key,
                    UsageCounter.window_start == spec.window_start,
                    UsageCounter.window_seconds == spec.window_seconds,
                )
                .with_for_update()
            ).scalar_one()
            counters.append((counter, spec))

        for counter, spec in counters:
            if counter.used_units + spec.increment > counter.limit_units:
                raise PolicyError(
                    spec.error_code,
                    "Request limit exceeded"
                    if spec.error_code == ErrorCode.RATE_LIMITED
                    else "AI quota exceeded",
                    429,
                    retryable=True,
                    retry_after_seconds=spec.retry_after_seconds,
                )
        for counter, spec in counters:
            counter.used_units += spec.increment

    def _counter_specs(
        self, uid: str, operation: Operation, now: datetime
    ) -> list[_CounterSpec]:
        day = utc_day_start(now)
        minute = utc_minute_start(now)
        cost = (
            self._settings.recognition_cost_units
            if operation == Operation.RECOGNIZE
            else self._settings.suggestion_cost_units
        )
        day_retry = max(1, ceil((day + timedelta(days=1) - now).total_seconds()))
        minute_retry = max(1, ceil((minute + timedelta(minutes=1) - now).total_seconds()))
        return [
            _CounterSpec(
                "global:ai",
                day,
                86400,
                self._settings.daily_global_units,
                cost,
                ErrorCode.QUOTA_EXCEEDED,
                day_retry,
            ),
            _CounterSpec(
                f"user:{uid}:ai",
                day,
                86400,
                self._settings.daily_user_units,
                cost,
                ErrorCode.QUOTA_EXCEEDED,
                day_retry,
            ),
            _CounterSpec(
                f"user:{uid}:requests",
                minute,
                60,
                self._settings.requests_per_minute,
                1,
                ErrorCode.RATE_LIMITED,
                minute_retry,
            ),
        ]


def _as_utc(value: datetime) -> datetime:
    if value.tzinfo is None:
        raise ValueError("clock must return a timezone-aware datetime")
    return value.astimezone(UTC)


@contextmanager
def _translate_database_errors() -> Any:
    try:
        yield
    except SQLAlchemyError:
        raise database_service_unavailable() from None
