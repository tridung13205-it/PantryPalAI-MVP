from functools import partial
from typing import Annotated
from uuid import uuid4

from anyio.to_thread import run_sync
from fastapi import APIRouter, Depends, Response

from app.ai.app_check import require_app_check
from app.auth.dependencies import AuthenticatedUser, require_verified_user
from app.policy.dependencies import get_reservation_service
from app.policy.reservation import RequestReservationService
from app.schemas.v1 import UsageResponse

router = APIRouter(prefix="/v1", tags=["usage"])


@router.get("/usage", response_model=UsageResponse)
async def get_usage(
    response: Response,
    user: Annotated[AuthenticatedUser, Depends(require_verified_user)],
    service: Annotated[RequestReservationService, Depends(get_reservation_service)],
    _: Annotated[None, Depends(require_app_check)],
) -> UsageResponse:
    request_id = uuid4()
    snapshot = await run_sync(partial(service.get_usage, user.uid))
    response.headers["X-Request-ID"] = str(request_id)
    return UsageResponse(
        request_id=request_id,
        daily_limit_units=snapshot.daily_limit_units,
        used_units=snapshot.used_units,
        remaining_units=snapshot.remaining_units,
        recognition_cost_units=snapshot.recognition_cost_units,
        suggestion_cost_units=snapshot.suggestion_cost_units,
        resets_at=snapshot.resets_at.isoformat().replace("+00:00", "Z"),
    )
