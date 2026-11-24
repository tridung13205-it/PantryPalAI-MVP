import asyncio
from typing import Any
from uuid import UUID

from app.ai.models import ProviderRecognition, ProviderRecognizedIngredient
from app.ai.provider import AiProviderTimeout
from app.ai.recognition_service import IngredientRecognitionService
from app.ai.service import AiAdmissionController
from app.media.image_validator import ValidatedImage
from app.policy.reservation import (
    Reservation,
    ReservationKind,
    image_request_hash,
)

REQUEST_ID = UUID("1d30321f-e3c3-4bfb-a9c2-d4e5f0c8c1aa")
KEY = UUID("df9f0867-8ffe-4137-9fd5-df7ce4853150")
RAW = b"raw-upload-bytes"
IMAGE = ValidatedImage(b"sanitized-image", "image/jpeg", 8, 6)


class MemoryReservations:
    def __init__(self) -> None:
        self.completed: tuple[int, dict[str, Any]] | None = None
        self.request_hash: str | None = None

    def reserve(self, **kwargs: Any) -> Reservation:
        self.request_hash = kwargs["request_hash"]
        if self.completed is None:
            return Reservation(ReservationKind.NEW, REQUEST_ID)
        status, body = self.completed
        return Reservation(ReservationKind.REPLAY, REQUEST_ID, status, body)

    def complete(
        self,
        *,
        http_status: int,
        response_json: dict[str, Any],
        **kwargs: Any,
    ) -> None:
        self.completed = (http_status, response_json)


class StaticProvider:
    def __init__(self, output: ProviderRecognition | Exception) -> None:
        self.output = output
        self.call_count = 0
        self.received: tuple[bytes, str] | None = None

    async def recognize(self, image_bytes: bytes, mime_type: str) -> ProviderRecognition:
        self.call_count += 1
        self.received = (image_bytes, mime_type)
        if isinstance(self.output, Exception):
            raise self.output
        return self.output


def service(
    provider: StaticProvider,
    reservations: MemoryReservations,
) -> IngredientRecognitionService:
    return IngredientRecognitionService(
        provider,  # type: ignore[arg-type]
        reservations,  # type: ignore[arg-type]
        AiAdmissionController(2),
    )


def test_success_deduplicates_names_and_replay_skips_provider() -> None:
    provider = StaticProvider(
        ProviderRecognition(
            ingredients=[
                ProviderRecognizedIngredient(name=" Cà   chua "),
                ProviderRecognizedIngredient(name="CÀ CHUA"),
                ProviderRecognizedIngredient(name="Trứng"),
            ]
        )
    )
    reservations = MemoryReservations()
    target = service(provider, reservations)

    async def run_twice() -> tuple[Any, Any]:
        first = await target.recognize(
            uid="user-a", idempotency_key=KEY, raw_image_bytes=RAW, image=IMAGE
        )
        replay = await target.recognize(
            uid="user-a", idempotency_key=KEY, raw_image_bytes=RAW, image=IMAGE
        )
        return first, replay

    first, replay = asyncio.run(run_twice())

    assert first.status_code == 200
    assert replay.body == first.body
    assert [item["name_key"] for item in first.body["ingredients"]] == ["cà chua", "trứng"]
    assert first.body["requires_confirmation"] is True
    assert provider.call_count == 1
    assert provider.received == (IMAGE.bytes, IMAGE.mime_type)
    assert reservations.request_hash == image_request_hash(RAW)


def test_empty_recognition_is_valid() -> None:
    target = service(StaticProvider(ProviderRecognition(ingredients=[])), MemoryReservations())

    result = asyncio.run(target.recognize(
        uid="user-a", idempotency_key=KEY, raw_image_bytes=RAW, image=IMAGE
    ))

    assert result.status_code == 200
    assert result.body["ingredients"] == []


def test_timeout_is_persisted_and_replayed() -> None:
    provider = StaticProvider(AiProviderTimeout())
    reservations = MemoryReservations()
    target = service(provider, reservations)

    async def run_twice() -> tuple[Any, Any]:
        first = await target.recognize(
            uid="user-a", idempotency_key=KEY, raw_image_bytes=RAW, image=IMAGE
        )
        replay = await target.recognize(
            uid="user-a", idempotency_key=KEY, raw_image_bytes=RAW, image=IMAGE
        )
        return first, replay

    first, replay = asyncio.run(run_twice())
    assert first.status_code == 504
    assert replay.body == first.body
    assert provider.call_count == 1
