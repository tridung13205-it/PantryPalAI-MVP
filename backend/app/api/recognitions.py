from typing import Annotated
from uuid import UUID

from anyio.to_thread import run_sync
from fastapi import APIRouter, Depends, Header, Request
from fastapi.responses import JSONResponse
from starlette.datastructures import UploadFile
from starlette.exceptions import HTTPException as StarletteHttpException
from starlette.formparsers import MultiPartException

from app.ai.app_check import require_app_check
from app.ai.dependencies import get_recognition_service
from app.ai.recognition_service import IngredientRecognitionService
from app.auth.dependencies import AuthenticatedUser, require_verified_user
from app.media.image_validator import (
    MAX_IMAGE_BYTES,
    payload_too_large,
    validate_and_sanitize_image,
)
from app.policy.errors import PolicyError
from app.schemas.v1 import ErrorCode

router = APIRouter(prefix="/v1", tags=["recognitions"])


@router.post("/ingredient-recognitions")
async def create_ingredient_recognition(
    request: Request,
    user: Annotated[AuthenticatedUser, Depends(require_verified_user)],
    service: Annotated[IngredientRecognitionService, Depends(get_recognition_service)],
    idempotency_key: Annotated[UUID, Header(alias="Idempotency-Key")],
    _: Annotated[None, Depends(require_app_check)],
) -> JSONResponse:
    try:
        async with request.form(
            max_files=1,
            max_fields=0,
            max_part_size=MAX_IMAGE_BYTES,
        ) as form:
            items = list(form.multi_items())
            if (
                len(items) != 1
                or items[0][0] != "image"
                or not isinstance(items[0][1], UploadFile)
            ):
                raise PolicyError(
                    ErrorCode.INVALID_REQUEST,
                    "Multipart request must contain exactly one image file",
                    400,
                )

            upload = items[0][1]
            declared_mime_type = upload.content_type
            raw = bytearray()
            while chunk := await upload.read(64 * 1024):
                raw.extend(chunk)
                if len(raw) > MAX_IMAGE_BYTES:
                    raise payload_too_large()
    except (MultiPartException, StarletteHttpException) as exc:
        raise PolicyError(
            ErrorCode.INVALID_REQUEST,
            "Malformed or unsupported multipart request",
            400,
        ) from exc

    raw_bytes = bytes(raw)
    image = await run_sync(validate_and_sanitize_image, raw_bytes, declared_mime_type)
    result = await service.recognize(
        uid=user.uid,
        idempotency_key=idempotency_key,
        raw_image_bytes=raw_bytes,
        image=image,
    )
    return JSONResponse(
        status_code=result.status_code,
        content=result.body,
        headers={"X-Request-ID": str(result.request_id)},
    )
