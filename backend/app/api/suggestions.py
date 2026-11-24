from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Depends, Header
from fastapi.responses import JSONResponse

from app.ai.app_check import require_app_check
from app.ai.dependencies import get_suggestion_service
from app.ai.service import RecipeSuggestionService
from app.auth.dependencies import AuthenticatedUser, require_verified_user
from app.schemas.v1 import RecipeSuggestionRequest

router = APIRouter(prefix="/v1", tags=["suggestions"])


@router.post("/recipe-suggestions")
async def create_recipe_suggestions(
    body: RecipeSuggestionRequest,
    user: Annotated[AuthenticatedUser, Depends(require_verified_user)],
    service: Annotated[RecipeSuggestionService, Depends(get_suggestion_service)],
    idempotency_key: Annotated[UUID, Header(alias="Idempotency-Key")],
    _: Annotated[None, Depends(require_app_check)],
) -> JSONResponse:
    result = await service.suggest(
        uid=user.uid,
        idempotency_key=idempotency_key,
        request=body,
    )
    return JSONResponse(
        status_code=result.status_code,
        content=result.body,
        headers={"X-Request-ID": str(result.request_id)},
    )
