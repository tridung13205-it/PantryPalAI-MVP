from dataclasses import dataclass
from io import BytesIO

from PIL import Image, ImageOps, UnidentifiedImageError

from app.policy.errors import PolicyError
from app.schemas.v1 import ErrorCode

MAX_IMAGE_BYTES = 2 * 1024 * 1024
MAX_IMAGE_PIXELS = 12_000_000
MAX_IMAGE_SIDE = 4096
SUPPORTED_MIME_TYPES = {"image/jpeg": "JPEG", "image/png": "PNG"}


@dataclass(frozen=True, slots=True)
class ValidatedImage:
    bytes: bytes
    mime_type: str
    width: int
    height: int


def payload_too_large(message: str = "Image exceeds the allowed size") -> PolicyError:
    return PolicyError(ErrorCode.PAYLOAD_TOO_LARGE, message, 413)


def unsupported_media_type() -> PolicyError:
    return PolicyError(
        ErrorCode.UNSUPPORTED_MEDIA_TYPE,
        "Only JPEG and PNG images are supported",
        415,
    )


def invalid_image() -> PolicyError:
    return PolicyError(ErrorCode.VALIDATION_ERROR, "Image could not be decoded", 422)


def detect_image_format(data: bytes) -> str | None:
    if data.startswith(b"\x89PNG\r\n\x1a\n"):
        return "PNG"
    if data.startswith(b"\xff\xd8\xff"):
        return "JPEG"
    return None


def validate_and_sanitize_image(data: bytes, declared_mime_type: str | None) -> ValidatedImage:
    if not data:
        raise invalid_image()
    if len(data) > MAX_IMAGE_BYTES:
        raise payload_too_large()

    detected_format = detect_image_format(data)
    expected_format = SUPPORTED_MIME_TYPES.get((declared_mime_type or "").lower())
    if detected_format is None or expected_format != detected_format:
        raise unsupported_media_type()

    try:
        with Image.open(BytesIO(data)) as source:
            if source.format != detected_format:
                raise unsupported_media_type()
            width, height = source.size
            if (
                width <= 0
                or height <= 0
                or width > MAX_IMAGE_SIDE
                or height > MAX_IMAGE_SIDE
                or width * height > MAX_IMAGE_PIXELS
            ):
                raise payload_too_large("Decoded image dimensions exceed the allowed limit")
            source.load()
            oriented = ImageOps.exif_transpose(source)
            output = BytesIO()
            if detected_format == "JPEG":
                oriented.convert("RGB").save(output, format="JPEG", quality=90)
                sanitized_mime = "image/jpeg"
            else:
                if oriented.mode not in {"RGB", "RGBA", "L", "LA", "P"}:
                    oriented = oriented.convert("RGBA")
                oriented.save(output, format="PNG")
                sanitized_mime = "image/png"
    except PolicyError:
        raise
    except (UnidentifiedImageError, OSError, ValueError, Image.DecompressionBombError) as exc:
        raise invalid_image() from exc

    sanitized = output.getvalue()
    return ValidatedImage(sanitized, sanitized_mime, oriented.width, oriented.height)
