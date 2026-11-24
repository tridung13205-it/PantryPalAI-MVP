import json
from dataclasses import dataclass
from functools import partial
from typing import Any
from uuid import UUID

from anyio.to_thread import run_sync
from pydantic import ValidationError

from app.ai.provider import (
    AiProviderInvalidResponse,
    AiProviderTimeout,
    AiProviderUpstreamError,
    RecipeAiProvider,
)
from app.ai.service import AiAdmissionController
from app.media.image_validator import ValidatedImage
from app.policy.errors import PolicyError
from app.policy.reservation import (
    Operation,
    RequestReservationService,
    ReservationKind,
    image_request_hash,
)
from app.schemas.v1 import (
    ApiSource,
    ErrorCode,
    IngredientRecognitionResponse,
    normalized_name_key,
)


@dataclass(frozen=True, slots=True)
class RecognitionResult:
    status_code: int
    request_id: UUID
    body: dict[str, Any]


class IngredientRecognitionService:
    def __init__(
        self,
        provider: RecipeAiProvider,
        reservations: RequestReservationService,
        admission: AiAdmissionController,
    ) -> None:
        self._provider = provider
        self._reservations = reservations
        self._admission = admission

    async def recognize(
        self,
        *,
        uid: str,
        idempotency_key: UUID,
        raw_image_bytes: bytes,
        image: ValidatedImage,
    ) -> RecognitionResult:
        request_hash = image_request_hash(raw_image_bytes)
        async with self._admission.slot():
            reservation = await run_sync(
                partial(
                    self._reservations.reserve,
                    uid=uid,
                    idempotency_key=idempotency_key,
                    operation=Operation.RECOGNIZE,
                    request_hash=request_hash,
                )
            )
            if reservation.kind == ReservationKind.REPLAY:
                if reservation.http_status is None or reservation.response_json is None:
                    raise PolicyError(
                        ErrorCode.INTERNAL_ERROR,
                        "Stored recognition response is incomplete",
                        500,
                        request_id=reservation.request_id,
                    )
                return RecognitionResult(
                    reservation.http_status,
                    reservation.request_id,
                    reservation.response_json,
                )

            try:
                provider_output = await self._provider.recognize(image.bytes, image.mime_type)
                response = self._build_response(reservation.request_id, provider_output)
                body = response.model_dump(mode="json")
            except AiProviderTimeout:
                return await self._complete_failure(
                    uid, idempotency_key, reservation.request_id,
                    504, ErrorCode.AI_TIMEOUT, "AI provider timed out",
                )
            except (AiProviderInvalidResponse, ValidationError, ValueError, TypeError):
                return await self._complete_failure(
                    uid, idempotency_key, reservation.request_id,
                    502, ErrorCode.AI_INVALID_RESPONSE,
                    "AI provider returned an invalid response",
                )
            except AiProviderUpstreamError:
                return await self._complete_failure(
                    uid, idempotency_key, reservation.request_id,
                    502, ErrorCode.AI_UPSTREAM_ERROR,
                    "AI provider is temporarily unavailable",
                )
            except Exception:
                return await self._complete_failure(
                    uid, idempotency_key, reservation.request_id,
                    502, ErrorCode.AI_UPSTREAM_ERROR,
                    "AI provider is temporarily unavailable",
                )

            await self._complete(
                uid=uid,
                idempotency_key=idempotency_key,
                request_id=reservation.request_id,
                status="SUCCEEDED",
                http_status=200,
                response_json=body,
            )
            return RecognitionResult(200, reservation.request_id, body)

    @staticmethod
    def _build_response(request_id: UUID, provider_output: Any) -> IngredientRecognitionResponse:
        ingredients: list[dict[str, str]] = []
        seen: set[str] = set()
        for item in provider_output.ingredients:
            name = " ".join(item.name.split())
            name_key = normalized_name_key(name)
            if name_key and name_key not in seen:
                ingredients.append({"name": name, "name_key": name_key})
                seen.add(name_key)
        return IngredientRecognitionResponse.model_validate(
            {
                "request_id": request_id,
                "source": ApiSource.AI_GENERATED,
                "ingredients": ingredients,
                "requires_confirmation": True,
            }
        )

    async def _complete_failure(
        self,
        uid: str,
        idempotency_key: UUID,
        request_id: UUID,
        status_code: int,
        code: ErrorCode,
        message: str,
    ) -> RecognitionResult:
        body = {
            "request_id": str(request_id),
            "error": {
                "code": code.value,
                "message": message,
                "retryable": False,
                "retry_after_seconds": None,
            },
        }
        if len(json.dumps(body, separators=(",", ":")).encode()) > 131072:
            raise PolicyError(ErrorCode.INTERNAL_ERROR, "Error response is too large", 500)
        await self._complete(
            uid=uid,
            idempotency_key=idempotency_key,
            request_id=request_id,
            status="FAILED",
            http_status=status_code,
            response_json=body,
            error_code=code.value,
        )
        return RecognitionResult(status_code, request_id, body)

    async def _complete(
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
