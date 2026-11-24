import os
from concurrent.futures import ThreadPoolExecutor
from datetime import UTC, datetime, timedelta
from threading import Barrier
from uuid import uuid4

import pytest
from sqlalchemy import create_engine, func, select
from sqlalchemy.orm import Session, sessionmaker

from app.config import Settings
from app.db.models import AiRequest, Base, UsageCounter
from app.policy.errors import PolicyError
from app.policy.reservation import (
    Operation,
    RequestReservationService,
    ReservationKind,
    canonical_request_hash,
    utc_day_start,
)
from app.schemas.v1 import ErrorCode

DATABASE_URL = os.getenv("TEST_DATABASE_URL")
pytestmark = pytest.mark.skipif(not DATABASE_URL, reason="TEST_DATABASE_URL is not configured")


@pytest.fixture
def session_factory() -> sessionmaker[Session]:
    assert DATABASE_URL is not None
    engine = create_engine(DATABASE_URL, pool_pre_ping=True)
    Base.metadata.create_all(engine)
    with engine.begin() as connection:
        connection.exec_driver_sql("TRUNCATE ai_requests, usage_counters")
    yield sessionmaker(engine, expire_on_commit=False)
    engine.dispose()


@pytest.fixture
def now() -> datetime:
    return datetime(2026, 11, 23, 17, 42, tzinfo=UTC)


def settings(**overrides: int | str) -> Settings:
    return Settings(
        app_env="test",
        database_url=DATABASE_URL,
        daily_user_units=overrides.get("daily_user_units", 20),
        daily_global_units=overrides.get("daily_global_units", 1000),
        requests_per_minute=overrides.get("requests_per_minute", 6),
        recognition_cost_units=2,
        suggestion_cost_units=1,
        request_deadline_seconds=overrides.get("request_deadline_seconds", 60),
        idempotency_ttl_seconds=86400,
    )


def test_duplicate_replays_without_consuming_quota_twice(
    session_factory: sessionmaker[Session], now: datetime
) -> None:
    service = RequestReservationService(session_factory, settings(), lambda: now)
    key = uuid4()
    request_hash = canonical_request_hash(Operation.SUGGEST, {"ingredients": ["egg"]})

    first = service.reserve(
        uid="user-a",
        idempotency_key=key,
        operation=Operation.SUGGEST,
        request_hash=request_hash,
    )
    service.complete(
        uid="user-a",
        idempotency_key=key,
        status="SUCCEEDED",
        http_status=200,
        response_json={"recipes": []},
    )
    replay = service.reserve(
        uid="user-a",
        idempotency_key=key,
        operation=Operation.SUGGEST,
        request_hash=request_hash,
    )

    assert first.kind == ReservationKind.NEW
    assert replay.kind == ReservationKind.REPLAY
    assert replay.request_id == first.request_id
    assert replay.response_json == {"recipes": []}
    with session_factory() as session:
        counters = session.scalars(select(UsageCounter)).all()
    assert sorted(counter.used_units for counter in counters) == [1, 1, 1]


def test_same_key_with_different_payload_conflicts(
    session_factory: sessionmaker[Session], now: datetime
) -> None:
    service = RequestReservationService(session_factory, settings(), lambda: now)
    key = uuid4()
    service.reserve(
        uid="user-a",
        idempotency_key=key,
        operation=Operation.SUGGEST,
        request_hash=canonical_request_hash(Operation.SUGGEST, {"servings": 1}),
    )

    with pytest.raises(PolicyError) as raised:
        service.reserve(
            uid="user-a",
            idempotency_key=key,
            operation=Operation.SUGGEST,
            request_hash=canonical_request_hash(Operation.SUGGEST, {"servings": 2}),
        )

    assert raised.value.code == ErrorCode.IDEMPOTENCY_CONFLICT


def test_same_key_with_different_operation_conflicts(
    session_factory: sessionmaker[Session], now: datetime
) -> None:
    service = RequestReservationService(session_factory, settings(), lambda: now)
    key = uuid4()
    same_hash = "a" * 64
    service.reserve(
        uid="user-a",
        idempotency_key=key,
        operation=Operation.SUGGEST,
        request_hash=same_hash,
    )

    with pytest.raises(PolicyError) as raised:
        service.reserve(
            uid="user-a",
            idempotency_key=key,
            operation=Operation.RECOGNIZE,
            request_hash=same_hash,
        )

    assert raised.value.code == ErrorCode.IDEMPOTENCY_CONFLICT


def test_failed_request_replays_stored_error_without_new_quota(
    session_factory: sessionmaker[Session], now: datetime
) -> None:
    service = RequestReservationService(session_factory, settings(), lambda: now)
    key = uuid4()
    request_hash = canonical_request_hash(Operation.SUGGEST, {"ingredients": ["egg"]})
    first = service.reserve(
        uid="user-a",
        idempotency_key=key,
        operation=Operation.SUGGEST,
        request_hash=request_hash,
    )
    service.complete(
        uid="user-a",
        idempotency_key=key,
        status="FAILED",
        http_status=502,
        response_json={"error": {"code": "AI_UPSTREAM_ERROR"}},
        error_code="AI_UPSTREAM_ERROR",
    )

    replay = service.reserve(
        uid="user-a",
        idempotency_key=key,
        operation=Operation.SUGGEST,
        request_hash=request_hash,
    )

    assert replay.kind == ReservationKind.REPLAY
    assert replay.request_id == first.request_id
    assert replay.http_status == 502
    assert replay.error_code == "AI_UPSTREAM_ERROR"
    with session_factory() as session:
        counters = session.scalars(select(UsageCounter)).all()
    assert sorted(counter.used_units for counter in counters) == [1, 1, 1]


def test_fresh_in_progress_request_returns_retry_after(
    session_factory: sessionmaker[Session], now: datetime
) -> None:
    service = RequestReservationService(session_factory, settings(), lambda: now)
    key = uuid4()
    request_hash = canonical_request_hash(Operation.SUGGEST, {"ingredients": ["egg"]})
    service.reserve(
        uid="user-a",
        idempotency_key=key,
        operation=Operation.SUGGEST,
        request_hash=request_hash,
    )

    with pytest.raises(PolicyError) as raised:
        service.reserve(
            uid="user-a",
            idempotency_key=key,
            operation=Operation.SUGGEST,
            request_hash=request_hash,
        )

    assert raised.value.code == ErrorCode.REQUEST_IN_PROGRESS
    assert raised.value.retry_after_seconds == 2


def test_two_concurrent_requests_with_same_key_create_one_reservation(
    session_factory: sessionmaker[Session], now: datetime
) -> None:
    service = RequestReservationService(session_factory, settings(), lambda: now)
    key = uuid4()
    request_hash = canonical_request_hash(Operation.SUGGEST, {"ingredients": ["egg"]})
    barrier = Barrier(2)

    def reserve() -> str:
        barrier.wait()
        try:
            return service.reserve(
                uid="user-a",
                idempotency_key=key,
                operation=Operation.SUGGEST,
                request_hash=request_hash,
            ).kind.value
        except PolicyError as exc:
            return exc.code.value

    with ThreadPoolExecutor(max_workers=2) as executor:
        results = list(executor.map(lambda _: reserve(), range(2)))

    assert sorted(results) == ["NEW", "REQUEST_IN_PROGRESS"]
    with session_factory() as session:
        assert session.scalar(select(func.count()).select_from(AiRequest)) == 1
        counters = session.scalars(select(UsageCounter)).all()
    assert sorted(counter.used_units for counter in counters) == [1, 1, 1]


def test_concurrent_requests_cannot_exceed_daily_user_quota(
    session_factory: sessionmaker[Session], now: datetime
) -> None:
    service = RequestReservationService(
        session_factory,
        settings(daily_user_units=2, daily_global_units=10, requests_per_minute=10),
        lambda: now,
    )
    barrier = Barrier(4)

    def reserve(index: int) -> str:
        barrier.wait()
        try:
            service.reserve(
                uid="user-a",
                idempotency_key=uuid4(),
                operation=Operation.SUGGEST,
                request_hash=canonical_request_hash(Operation.SUGGEST, {"index": index}),
            )
            return "NEW"
        except PolicyError as exc:
            return exc.code.value

    with ThreadPoolExecutor(max_workers=4) as executor:
        results = list(executor.map(reserve, range(4)))

    assert results.count("NEW") == 2
    assert results.count("QUOTA_EXCEEDED") == 2
    with session_factory() as session:
        user_counter = session.scalar(
            select(UsageCounter).where(UsageCounter.scope_key == "user:user-a:ai")
        )
        assert user_counter is not None and user_counter.used_units == 2
        assert session.scalar(select(func.count()).select_from(AiRequest)) == 2


def test_exhausted_scope_rolls_back_other_counters_and_request(
    session_factory: sessionmaker[Session], now: datetime
) -> None:
    day = utc_day_start(now)
    with session_factory.begin() as session:
        session.add(
            UsageCounter(
                scope_key="user:user-a:ai",
                window_start=day,
                window_seconds=86400,
                used_units=1,
                limit_units=1,
            )
        )
    service = RequestReservationService(
        session_factory, settings(daily_user_units=1), lambda: now
    )

    with pytest.raises(PolicyError) as raised:
        service.reserve(
            uid="user-a",
            idempotency_key=uuid4(),
            operation=Operation.SUGGEST,
            request_hash=canonical_request_hash(Operation.SUGGEST, {"ingredients": ["egg"]}),
        )

    assert raised.value.code == ErrorCode.QUOTA_EXCEEDED
    with session_factory() as session:
        assert session.scalar(select(func.count()).select_from(AiRequest)) == 0
        counters = session.scalars(select(UsageCounter)).all()
    assert [(counter.scope_key, counter.used_units) for counter in counters] == [
        ("user:user-a:ai", 1)
    ]


def test_overdue_in_progress_becomes_unknown(
    session_factory: sessionmaker[Session], now: datetime
) -> None:
    current = [now]
    service = RequestReservationService(
        session_factory,
        settings(request_deadline_seconds=60),
        lambda: current[0],
    )
    key = uuid4()
    request_hash = canonical_request_hash(Operation.SUGGEST, {"ingredients": ["egg"]})
    service.reserve(
        uid="user-a",
        idempotency_key=key,
        operation=Operation.SUGGEST,
        request_hash=request_hash,
    )
    current[0] = now + timedelta(seconds=61)

    with pytest.raises(PolicyError) as raised:
        service.reserve(
            uid="user-a",
            idempotency_key=key,
            operation=Operation.SUGGEST,
            request_hash=request_hash,
        )

    assert raised.value.code == ErrorCode.REQUEST_OUTCOME_UNKNOWN
    with session_factory() as session:
        request = session.get(AiRequest, ("user-a", key))
    assert request is not None and request.status == "UNKNOWN"


def test_usage_snapshot_is_scoped_to_authenticated_uid(
    session_factory: sessionmaker[Session], now: datetime
) -> None:
    day = utc_day_start(now)
    with session_factory.begin() as session:
        session.add_all(
            [
                UsageCounter(
                    scope_key="user:user-a:ai",
                    window_start=day,
                    window_seconds=86400,
                    used_units=3,
                    limit_units=20,
                ),
                UsageCounter(
                    scope_key="user:user-b:ai",
                    window_start=day,
                    window_seconds=86400,
                    used_units=19,
                    limit_units=20,
                ),
            ]
        )
    service = RequestReservationService(session_factory, settings(), lambda: now)

    snapshot = service.get_usage("user-a")

    assert snapshot.used_units == 3
    assert snapshot.remaining_units == 17


def test_same_idempotency_key_is_isolated_by_uid(
    session_factory: sessionmaker[Session], now: datetime
) -> None:
    service = RequestReservationService(session_factory, settings(), lambda: now)
    key = uuid4()
    request_hash = canonical_request_hash(Operation.SUGGEST, {"ingredients": ["egg"]})

    first = service.reserve(
        uid="user-a",
        idempotency_key=key,
        operation=Operation.SUGGEST,
        request_hash=request_hash,
    )
    second = service.reserve(
        uid="user-b",
        idempotency_key=key,
        operation=Operation.SUGGEST,
        request_hash=request_hash,
    )

    assert first.kind == ReservationKind.NEW
    assert second.kind == ReservationKind.NEW
    assert first.request_id != second.request_id
    with session_factory() as session:
        requests = session.scalars(
            select(AiRequest).where(AiRequest.idempotency_key == key)
        ).all()
    assert {request.uid for request in requests} == {"user-a", "user-b"}


def test_cleanup_removes_expired_requests_and_old_counters_then_allows_new_reservation(
    session_factory: sessionmaker[Session], now: datetime
) -> None:
    current = [now]
    service = RequestReservationService(session_factory, settings(), lambda: current[0])
    key = uuid4()
    request_hash = canonical_request_hash(Operation.SUGGEST, {"ingredients": ["egg"]})
    service.reserve(
        uid="user-a",
        idempotency_key=key,
        operation=Operation.SUGGEST,
        request_hash=request_hash,
    )
    with session_factory.begin() as session:
        session.add(
            UsageCounter(
                scope_key="cleanup:old",
                window_start=now - timedelta(days=8),
                window_seconds=86400,
                used_units=1,
                limit_units=10,
            )
        )

    current[0] = now + timedelta(days=1)
    result = service.cleanup_expired()
    replacement = service.reserve(
        uid="user-a",
        idempotency_key=key,
        operation=Operation.SUGGEST,
        request_hash=request_hash,
    )

    assert result.deleted_requests == 1
    assert result.deleted_counters == 1
    assert replacement.kind == ReservationKind.NEW
