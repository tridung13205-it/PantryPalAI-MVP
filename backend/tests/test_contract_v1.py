import json
from pathlib import Path
from typing import Any

import pytest
from pydantic import BaseModel, ValidationError

from app.schemas.v1 import (
    ErrorEnvelope,
    IngredientRecognitionResponse,
    RecipeSuggestionRequest,
    RecipeSuggestionResponse,
    UsageResponse,
    validate_suggestion_exchange,
)

FIXTURE_ROOT = Path(__file__).parents[2] / "contracts" / "fixtures" / "v1"


def load_fixture(relative_path: str) -> dict[str, Any]:
    with (FIXTURE_ROOT / relative_path).open(encoding="utf-8") as fixture_file:
        return json.load(fixture_file)


@pytest.mark.parametrize(
    ("fixture_name", "model"),
    [
        ("recognition_response.json", IngredientRecognitionResponse),
        ("suggestion_request.json", RecipeSuggestionRequest),
        ("suggestion_response.json", RecipeSuggestionResponse),
        ("usage_response.json", UsageResponse),
        ("error_response.json", ErrorEnvelope),
    ],
)
def test_valid_contract_fixtures_are_accepted(
    fixture_name: str,
    model: type[BaseModel],
) -> None:
    parsed = model.model_validate(load_fixture(f"valid/{fixture_name}"))

    assert parsed is not None


@pytest.mark.parametrize(
    ("fixture_name", "model"),
    [
        ("recognition_response_duplicate_key.json", IngredientRecognitionResponse),
        ("recognition_response_false_confirmation.json", IngredientRecognitionResponse),
        ("suggestion_request_bool_servings.json", RecipeSuggestionRequest),
        ("suggestion_request_unknown_field.json", RecipeSuggestionRequest),
        ("suggestion_response_non_contiguous_steps.json", RecipeSuggestionResponse),
        ("usage_response_inconsistent_remaining.json", UsageResponse),
        ("usage_response_non_utc_reset.json", UsageResponse),
        ("usage_response_numeric_reset.json", UsageResponse),
        ("usage_response_missing_timezone.json", UsageResponse),
        ("error_response_empty_message.json", ErrorEnvelope),
        ("error_response_non_boolean_retryable.json", ErrorEnvelope),
    ],
)
def test_invalid_contract_fixtures_are_rejected(
    fixture_name: str,
    model: type[BaseModel],
) -> None:
    with pytest.raises(ValidationError):
        model.model_validate(load_fixture(f"invalid/{fixture_name}"))


def test_suggestion_request_normalizes_spacing_and_removes_duplicates() -> None:
    parsed = RecipeSuggestionRequest.model_validate(
        {
            "ingredients": ["  Cà   chua ", "cà chua", "Trứng"],
            "servings": 2,
            "max_recipes": 3,
        }
    )

    assert parsed.ingredients == ["Cà chua", "Trứng"]


def test_suggestion_request_applies_limit_after_deduplication() -> None:
    repeated = RecipeSuggestionRequest.model_validate(
        {"ingredients": ["Trứng"] * 21, "servings": 2, "max_recipes": 3}
    )
    assert repeated.ingredients == ["Trứng"]

    with pytest.raises(ValidationError):
        RecipeSuggestionRequest.model_validate(
            {
                "ingredients": [f"Nguyên liệu {index}" for index in range(21)],
                "servings": 2,
                "max_recipes": 3,
            }
        )


def test_suggestion_request_rejects_excessive_raw_duplicate_entries() -> None:
    with pytest.raises(ValidationError):
        RecipeSuggestionRequest.model_validate(
            {"ingredients": ["Trứng"] * 101, "servings": 2, "max_recipes": 3}
        )


def test_all_contract_models_reject_unknown_fields() -> None:
    payload = load_fixture("valid/error_response.json")
    payload["debug"] = True

    with pytest.raises(ValidationError):
        ErrorEnvelope.model_validate(payload)


def test_suggestion_response_is_validated_against_request() -> None:
    request = RecipeSuggestionRequest.model_validate(load_fixture("valid/suggestion_request.json"))
    response = RecipeSuggestionResponse.model_validate(
        load_fixture("valid/suggestion_response.json")
    )

    assert validate_suggestion_exchange(request, response) is response


@pytest.mark.parametrize("generated_at", [0, "2026-11-09T10:00:00+07:00"])
def test_suggestion_response_requires_iso_utc_timestamp(generated_at: object) -> None:
    payload = load_fixture("valid/suggestion_response.json")
    payload["generated_at"] = generated_at

    with pytest.raises(ValidationError):
        RecipeSuggestionResponse.model_validate(payload)


@pytest.mark.parametrize("mutation", ["max_recipes", "servings", "availability"])
def test_suggestion_exchange_rejects_request_response_mismatch(mutation: str) -> None:
    request_payload = load_fixture("valid/suggestion_request.json")
    response_payload = load_fixture("valid/suggestion_response.json")
    if mutation == "max_recipes":
        request_payload["max_recipes"] = 1
        response_payload["recipes"].append(
            {**response_payload["recipes"][0], "recipe_id": "8bdad22f-4635-47d8-8220-22a8dd049ba3"}
        )
    elif mutation == "servings":
        response_payload["recipes"][0]["servings"] = 3
    else:
        response_payload["recipes"][0]["ingredients"][0]["availability"] = "MISSING"

    request = RecipeSuggestionRequest.model_validate(request_payload)
    response = RecipeSuggestionResponse.model_validate(response_payload)
    with pytest.raises(ValueError):
        validate_suggestion_exchange(request, response)
