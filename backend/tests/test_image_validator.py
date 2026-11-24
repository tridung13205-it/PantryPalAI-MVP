from io import BytesIO

import pytest
from PIL import Image

from app.media.image_validator import (
    MAX_IMAGE_BYTES,
    validate_and_sanitize_image,
)
from app.policy.errors import PolicyError
from app.schemas.v1 import ErrorCode


def image_bytes(
    image_format: str,
    size: tuple[int, int] = (8, 6),
    *,
    orientation: int | None = None,
) -> bytes:
    output = BytesIO()
    image = Image.new("RGB", size, (220, 30, 30))
    exif = Image.Exif()
    if orientation is not None:
        exif[274] = orientation
    image.save(output, format=image_format, exif=exif)
    return output.getvalue()


@pytest.mark.parametrize(
    ("image_format", "mime_type"),
    [("JPEG", "image/jpeg"), ("PNG", "image/png")],
)
def test_accepts_supported_images_and_strips_metadata(
    image_format: str, mime_type: str
) -> None:
    result = validate_and_sanitize_image(
        image_bytes(image_format, orientation=6),
        mime_type,
    )

    assert (result.width, result.height) == (6, 8)
    with Image.open(BytesIO(result.bytes)) as sanitized:
        assert sanitized.getexif().get(274) is None


def test_rejects_spoofed_mime_and_corrupt_file() -> None:
    with pytest.raises(PolicyError) as spoofed:
        validate_and_sanitize_image(image_bytes("PNG"), "image/jpeg")
    assert spoofed.value.code == ErrorCode.UNSUPPORTED_MEDIA_TYPE

    with pytest.raises(PolicyError) as corrupt:
        validate_and_sanitize_image(b"\xff\xd8\xffnot-an-image", "image/jpeg")
    assert corrupt.value.code == ErrorCode.VALIDATION_ERROR


@pytest.mark.parametrize("size", [(4097, 1), (4000, 4000)])
def test_rejects_dimension_and_pixel_bombs(size: tuple[int, int]) -> None:
    with pytest.raises(PolicyError) as raised:
        validate_and_sanitize_image(image_bytes("PNG", size), "image/png")

    assert raised.value.code == ErrorCode.PAYLOAD_TOO_LARGE


def test_rejects_file_larger_than_two_mib() -> None:
    with pytest.raises(PolicyError) as raised:
        validate_and_sanitize_image(
            b"\xff\xd8\xff" + b"x" * MAX_IMAGE_BYTES,
            "image/jpeg",
        )
    assert raised.value.status_code == 413
