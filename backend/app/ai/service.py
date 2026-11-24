import asyncio
import json
from collections.abc import AsyncIterator, Callable
from contextlib import asynccontextmanager
from dataclasses import dataclass
from datetime import UTC, datetime
from functools import partial
from typing import Any
from uuid import UUID, uuid4

from anyio.to_thread import run_sync
from pydantic import ValidationError

from app.ai.provider import (
    AiProviderInvalidResponse,
    AiProviderTimeout,
    AiProviderUpstreamError,
    RecipeAiProvider,
)
from app.config import Settings
from app.policy.errors import PolicyError
from app.policy.reservation import (
    Operation,
    RequestReservationService,
    ReservationKind,
    canonical_request_hash,
)
from app.schemas.v1 import (
    ApiSource,
    Availability,
    ErrorCode,
    RecipeSuggestionRequest,
    RecipeSuggestionResponse,
    normalized_name_key,
    validate_suggestion_exchange,
)


@dataclass(frozen=True, slots=True)
class SuggestionResult:
    status_code: int
    request_id: UUID
    body: dict[str, Any]


class AiAdmissionController:
    def __init__(self, limit: int) -> None:
        self._limit = limit
        self._active = 0
        self._lock = asyncio.Lock()

    @asynccontextmanager
    async def slot(self) -> AsyncIterator[None]:
        async with self._lock:
            if self._active >= self._limit:
                raise PolicyError(
                    ErrorCode.SERVICE_UNAVAILABLE,
                    "AI service is temporarily busy",
                    503,
                    retryable=True,
                    retry_after_seconds=2,
                )
            self._active += 1
        try:
            yield
        finally:
            async with self._lock:
                self._active -= 1


class RecipeSuggestionService:
    def __init__(
        self,
        provider: RecipeAiProvider,
        reservations: RequestReservationService,
        admission: AiAdmissionController,
        settings: Settings,
        clock: Callable[[], datetime] | None = None,
        uuid_factory: Callable[[], UUID] | None = None,
    ) -> None:
        self._provider = provider
        self._reservations = reservations
        self._admission = admission
        self._settings = settings
        self._clock = clock or (lambda: datetime.now(UTC))
        self._uuid_factory = uuid_factory or uuid4

    async def suggest(
        self,
        *,
        uid: str,
        idempotency_key: UUID,
        request: RecipeSuggestionRequest,
    ) -> SuggestionResult:
        payload = request.model_dump(mode="json")
        request_hash = canonical_request_hash(Operation.SUGGEST, payload)
        async with self._admission.slot():
            reservation = await run_sync(
                partial(
                    self._reservations.reserve,
                    uid=uid,
                    idempotency_key=idempotency_key,
                    operation=Operation.SUGGEST,
                    request_hash=request_hash,
                )
            )
            if reservation.kind == ReservationKind.REPLAY:
                if reservation.http_status is None or reservation.response_json is None:
                    raise PolicyError(
                        ErrorCode.SERVICE_UNAVAILABLE,
                        "Stored request result is unavailable",
                        503,
                        retryable=True,
                    )
                return SuggestionResult(
                    reservation.http_status,
                    reservation.request_id,
                    reservation.response_json,
                )

            try:
                provider_output = await self._provider.suggest(
                    request.ingredients,
                    request.servings,
                    request.max_recipes,
                )
                response = self._build_response(reservation.request_id, request, provider_output)
                body = response.model_dump(mode="json")
                if self._serialized_size(body) > self._settings.ai_max_response_bytes:
                    raise AiProviderInvalidResponse()
            except AiProviderTimeout:
                return await self._complete_failure(
                    uid,
                    idempotency_key,
                    reservation.request_id,
                    504,
                    ErrorCode.AI_TIMEOUT,
                    "AI provider timed out",
                )
            except (AiProviderInvalidResponse, ValidationError, ValueError, TypeError):
                return await self._complete_failure(
                    uid,
                    idempotency_key,
                    reservation.request_id,
                    502,
                    ErrorCode.AI_INVALID_RESPONSE,
                    "AI provider returned an invalid response",
                )
            except AiProviderUpstreamError:
                return await self._complete_failure(
                    uid,
                    idempotency_key,
                    reservation.request_id,
                    502,
                    ErrorCode.AI_UPSTREAM_ERROR,
                    "AI provider is temporarily unavailable",
                )
            except Exception:
                return await self._complete_failure(
                    uid,
                    idempotency_key,
                    reservation.request_id,
                    502,
                    ErrorCode.AI_UPSTREAM_ERROR,
                    "AI provider is temporarily unavailable",
                )

            await self._complete_reservation(
                uid=uid,
                idempotency_key=idempotency_key,
                request_id=reservation.request_id,
                status="SUCCEEDED",
                http_status=200,
                response_json=body,
            )
            return SuggestionResult(200, reservation.request_id, body)

    def _build_response(
        self,
        request_id: UUID,
        request: RecipeSuggestionRequest,
        provider_output: Any,
    ) -> RecipeSuggestionResponse:
        available_keys = {normalized_name_key(item) for item in request.ingredients}
        recipes: list[dict[str, Any]] = []
        for provider_recipe in provider_output.recipes:
            ingredients = []
            for item in provider_recipe.ingredients:
                name_key = normalized_name_key(item.name)
                ingredients.append(
                    {
                        "name": " ".join(item.name.split()),
                        "name_key": name_key,
                        "quantity_text": item.quantity_text,
                        "unit": item.unit,
                        "availability": (
                            Availability.AVAILABLE
                            if name_key in available_keys
                            else Availability.MISSING
                        ),
                    }
                )
            recipes.append(
                {
                    "recipe_id": self._uuid_factory(),
                    "title": provider_recipe.title,
                    "cook_time_minutes": provider_recipe.cook_time_minutes,
                    "servings": provider_recipe.servings,
                    "ingredients": ingredients,
                    "steps": [
                        {"step_number": index, "instruction": step.instruction}
                        for index, step in enumerate(provider_recipe.steps, start=1)
                    ],
                }
            )
        generated_at = self._clock().astimezone(UTC).isoformat().replace("+00:00", "Z")
        response = RecipeSuggestionResponse.model_validate(
            {
                "request_id": request_id,
                "source": ApiSource.AI_GENERATED,
                "generated_at": generated_at,
                "recipes": recipes,
            }
        )
        return validate_suggestion_exchange(request, response)

    async def _complete_failure(
        self,
        uid: str,
        idempotency_key: UUID,
        request_id: UUID,
        status_code: int,
        code: ErrorCode,
        message: str,
    ) -> SuggestionResult:
        body = {
            "request_id": str(request_id),
            "error": {
                "code": code.value,
                "message": message,
                "retryable": False,
                "retry_after_seconds": None,
            },
        }
        await self._complete_reservation(
            uid=uid,
            idempotency_key=idempotency_key,
            request_id=request_id,
            status="FAILED",
            http_status=status_code,
            response_json=body,
            error_code=code.value,
        )
        return SuggestionResult(status_code, request_id, body)

    async def _complete_reservation(
        self,
        *,
        uid: str,
        idempotency_key: UUID,
        request_id: UUID,
        status: str,
        http_status: int,
        response_json: dict[str, Any],
        error_code: str | None = None,
    ) -> None:
        try:
            await run_sync(
                partial(
                    self._reservations.complete,
                    uid=uid,
                    idempotency_key=idempotency_key,
                    status=status,
                    http_status=http_status,
                    response_json=response_json,
                    error_code=error_code,
                )
            )
        except PolicyError as exc:
            if exc.request_id is None:
                exc.request_id = request_id
            raise

    @staticmethod
    def _serialized_size(body: dict[str, Any]) -> int:
        return len(
            json.dumps(body, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
        )
