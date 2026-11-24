import asyncio
import time
from datetime import UTC, datetime
from threading import Event
from typing import Any
from uuid import UUID

from app.ai.models import (
    ProviderIngredient,
    ProviderRecipe,
    ProviderStep,
    ProviderSuggestion,
)
from app.ai.provider import AiProviderTimeout
from app.ai.service import AiAdmissionController, RecipeSuggestionService
from app.config import Settings
from app.policy.errors import PolicyError
from app.policy.reservation import Reservation, ReservationKind
from app.schemas.v1 import ErrorCode, RecipeSuggestionRequest

REQUEST_ID = UUID("3951d2fc-14bf-4c30-8a24-68fb0e14d0ee")
RECIPE_ID = UUID("c3c0948a-986b-48a4-983f-d6d7d1dca6a2")
KEY = UUID("df9f0867-8ffe-4137-9fd5-df7ce4853150")
NOW = datetime(2026, 11, 24, 3, 0, tzinfo=UTC)


class MemoryReservations:
    def __init__(self) -> None:
        self.completed: tuple[str, int, dict[str, Any], str | None] | None = None

    def reserve(self, **kwargs: Any) -> Reservation:
        if self.completed is None:
            return Reservation(ReservationKind.NEW, REQUEST_ID)
        status, http_status, body, error_code = self.completed
        return Reservation(
            ReservationKind.REPLAY,
            REQUEST_ID,
            http_status,
            body,
            error_code,
        )

    def complete(
        self,
        *,
        status: str,
        http_status: int,
        response_json: dict[str, Any],
        error_code: str | None = None,
        **kwargs: Any,
    ) -> None:
        self.completed = (status, http_status, response_json, error_code)


class StaticProvider:
    def __init__(self, output: ProviderSuggestion | Exception) -> None:
        self.output = output
        self.call_count = 0

    async def suggest(self, ingredients: list[str], servings: int, max_recipes: int) -> Any:
        self.call_count += 1
        if isinstance(self.output, Exception):
            raise self.output
        return self.output


class CompletionFailReservations(MemoryReservations):
    def __init__(self) -> None:
        super().__init__()
        self.reserve_calls = 0

    def reserve(self, **kwargs: Any) -> Reservation:
        self.reserve_calls += 1
        if self.reserve_calls > 1:
            raise PolicyError(
                ErrorCode.REQUEST_IN_PROGRESS,
                "Request is still being processed",
                409,
                request_id=REQUEST_ID,
            )
        return Reservation(ReservationKind.NEW, REQUEST_ID)

    def complete(self, **kwargs: Any) -> None:
        raise PolicyError(
            ErrorCode.SERVICE_UNAVAILABLE,
            "Database policy service is temporarily unavailable",
            503,
        )


class SlowReservations(MemoryReservations):
    def __init__(self, started: Event, release: Event) -> None:
        super().__init__()
        self._started = started
        self._release = release

    def reserve(self, **kwargs: Any) -> Reservation:
        self._started.set()
        self._release.wait(timeout=0.5)
        return super().reserve(**kwargs)


def settings(**overrides: Any) -> Settings:
    return Settings(
        app_env="test",
        database_url="postgresql+psycopg://unused",
        ai_provider="fake",
        **overrides,
    )


def request() -> RecipeSuggestionRequest:
    return RecipeSuggestionRequest(
        ingredients=["Trứng", "Cà chua"],
        servings=2,
        max_recipes=3,
    )


def provider_output(*, servings: int = 2) -> ProviderSuggestion:
    return ProviderSuggestion(
        recipes=[
            ProviderRecipe(
                title="Trứng xào cà chua",
                cook_time_minutes=15,
                servings=servings,
                ingredients=[
                    ProviderIngredient(name="Trứng", quantity_text="2", unit="quả"),
                    ProviderIngredient(name="Dầu ăn", quantity_text="1", unit="thìa"),
                ],
                steps=[ProviderStep(instruction="Nấu chín các nguyên liệu.")],
            )
        ]
    )


def make_service(
    provider: StaticProvider,
    reservations: MemoryReservations,
    **setting_overrides: Any,
) -> RecipeSuggestionService:
    return RecipeSuggestionService(
        provider,
        reservations,  # type: ignore[arg-type]
        AiAdmissionController(4),
        settings(**setting_overrides),
        lambda: NOW,
        lambda: RECIPE_ID,
    )


def test_success_maps_server_owned_fields_and_replay_skips_provider() -> None:
    provider = StaticProvider(provider_output())
    reservations = MemoryReservations()
    service = make_service(provider, reservations)

    async def run_twice() -> tuple[Any, Any]:
        first_result = await service.suggest(
            uid="user-a", idempotency_key=KEY, request=request()
        )
        replay_result = await service.suggest(
            uid="user-a", idempotency_key=KEY, request=request()
        )
        return first_result, replay_result

    first, replay = asyncio.run(run_twice())

    assert first.status_code == 200
    assert first.request_id == REQUEST_ID
    assert replay.body == first.body
    assert provider.call_count == 1
    recipe = first.body["recipes"][0]
    assert recipe["recipe_id"] == str(RECIPE_ID)
    assert recipe["steps"][0]["step_number"] == 1
    assert [item["availability"] for item in recipe["ingredients"]] == [
        "AVAILABLE",
        "MISSING",
    ]
    assert reservations.completed is not None
    assert reservations.completed[0] == "SUCCEEDED"


def test_timeout_is_stored_and_replayed_without_second_provider_call() -> None:
    provider = StaticProvider(AiProviderTimeout())
    reservations = MemoryReservations()
    service = make_service(provider, reservations)

    async def run_twice() -> tuple[Any, Any]:
        first_result = await service.suggest(
            uid="user-a", idempotency_key=KEY, request=request()
        )
        replay_result = await service.suggest(
            uid="user-a", idempotency_key=KEY, request=request()
        )
        return first_result, replay_result

    first, replay = asyncio.run(run_twice())

    assert first.status_code == 504
    assert first.body["error"]["code"] == "AI_TIMEOUT"
    assert replay.body == first.body
    assert provider.call_count == 1
    assert reservations.completed is not None
    assert reservations.completed[0] == "FAILED"


def test_business_invalid_provider_output_is_normalized_to_502() -> None:
    provider = StaticProvider(provider_output(servings=4))
    reservations = MemoryReservations()
    service = make_service(provider, reservations)

    result = asyncio.run(service.suggest(uid="user-a", idempotency_key=KEY, request=request()))

    assert result.status_code == 502
    assert result.body["error"]["code"] == "AI_INVALID_RESPONSE"
    assert provider.call_count == 1


def test_response_larger_than_limit_is_rejected() -> None:
    provider = StaticProvider(provider_output())
    reservations = MemoryReservations()
    service = make_service(provider, reservations, ai_max_response_bytes=100)

    result = asyncio.run(service.suggest(uid="user-a", idempotency_key=KEY, request=request()))

    assert result.status_code == 502
    assert result.body["error"]["code"] == "AI_INVALID_RESPONSE"


def test_response_exactly_at_limit_is_accepted() -> None:
    async def exercise() -> None:
        first = make_service(StaticProvider(provider_output()), MemoryReservations())
        reference = await first.suggest(uid="user-a", idempotency_key=KEY, request=request())
        exact_size = RecipeSuggestionService._serialized_size(reference.body)
        exact = make_service(
            StaticProvider(provider_output()),
            MemoryReservations(),
            ai_max_response_bytes=exact_size,
        )

        result = await exact.suggest(uid="user-a", idempotency_key=KEY, request=request())

        assert result.status_code == 200

    asyncio.run(exercise())


def test_completion_failure_preserves_request_id_and_retry_skips_provider() -> None:
    provider = StaticProvider(provider_output())
    reservations = CompletionFailReservations()
    service = make_service(provider, reservations)

    async def exercise() -> None:
        try:
            await service.suggest(uid="user-a", idempotency_key=KEY, request=request())
        except PolicyError as exc:
            assert exc.request_id == REQUEST_ID
        else:  # pragma: no cover - required assertion branch
            raise AssertionError("completion failure must propagate")

        try:
            await service.suggest(uid="user-a", idempotency_key=KEY, request=request())
        except PolicyError as exc:
            assert exc.code == ErrorCode.REQUEST_IN_PROGRESS
        else:  # pragma: no cover - required assertion branch
            raise AssertionError("retry must remain in progress")

    asyncio.run(exercise())
    assert provider.call_count == 1


def test_synchronous_reservation_does_not_block_event_loop() -> None:
    started = Event()
    release = Event()
    reservations = SlowReservations(started, release)
    service = make_service(StaticProvider(provider_output()), reservations)

    async def exercise() -> None:
        task = asyncio.create_task(
            service.suggest(uid="user-a", idempotency_key=KEY, request=request())
        )
        deadline = time.monotonic() + 0.2
        while not started.is_set() and time.monotonic() < deadline:
            await asyncio.sleep(0)
        assert started.is_set()
        await asyncio.sleep(0.01)
        assert not task.done()
        release.set()
        await task

    asyncio.run(exercise())
