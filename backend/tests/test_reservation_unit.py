from datetime import UTC, datetime

from app.policy.reservation import (
    Operation,
    canonical_request_hash,
    image_request_hash,
    utc_day_start,
    utc_minute_start,
)


def test_canonical_hash_ignores_json_object_key_order() -> None:
    first = canonical_request_hash(Operation.SUGGEST, {"servings": 2, "ingredients": ["egg"]})
    second = canonical_request_hash(
        Operation.SUGGEST, {"ingredients": ["egg"], "servings": 2}
    )

    assert first == second
    assert first != canonical_request_hash(Operation.RECOGNIZE, {"ingredients": ["egg"]})


def test_image_hash_uses_received_bytes() -> None:
    assert image_request_hash(b"image-a") == image_request_hash(b"image-a")
    assert image_request_hash(b"image-a") != image_request_hash(b"image-b")


def test_utc_windows_are_deterministic() -> None:
    now = datetime(2026, 11, 23, 17, 42, 51, 123, tzinfo=UTC)

    assert utc_day_start(now) == datetime(2026, 11, 23, tzinfo=UTC)
    assert utc_minute_start(now) == datetime(2026, 11, 23, 17, 42, tzinfo=UTC)
