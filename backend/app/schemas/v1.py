from datetime import datetime, timedelta
from enum import StrEnum
from typing import Annotated, Literal
from unicodedata import normalize
from uuid import UUID

from pydantic import (
    BaseModel,
    ConfigDict,
    Field,
    StrictBool,
    StringConstraints,
    field_validator,
    model_validator,
)

DisplayName = Annotated[
    str,
    StringConstraints(strip_whitespace=True, min_length=1, max_length=80),
]
NameKey = Annotated[
    str,
    StringConstraints(strip_whitespace=True, min_length=1, max_length=80),
]
StrictServings = Annotated[int, Field(strict=True, ge=1, le=6)]


def normalized_name_key(value: str) -> str:
    return " ".join(normalize("NFC", value).casefold().split())


def require_utc(value: datetime, field_name: str) -> None:
    if value.tzinfo is None or value.utcoffset() != timedelta(0):
        raise ValueError(f"{field_name} must use UTC")


class ContractModel(BaseModel):
    model_config = ConfigDict(extra="forbid")


class ApiSource(StrEnum):
    AI_GENERATED = "AI_GENERATED"


class Availability(StrEnum):
    AVAILABLE = "AVAILABLE"
    MISSING = "MISSING"
    UNKNOWN = "UNKNOWN"


class ErrorCode(StrEnum):
    INVALID_REQUEST = "INVALID_REQUEST"
    UNAUTHENTICATED = "UNAUTHENTICATED"
    EMAIL_NOT_VERIFIED = "EMAIL_NOT_VERIFIED"
    APP_CHECK_FAILED = "APP_CHECK_FAILED"
    IDEMPOTENCY_CONFLICT = "IDEMPOTENCY_CONFLICT"
    REQUEST_IN_PROGRESS = "REQUEST_IN_PROGRESS"
    REQUEST_OUTCOME_UNKNOWN = "REQUEST_OUTCOME_UNKNOWN"
    PAYLOAD_TOO_LARGE = "PAYLOAD_TOO_LARGE"
    UNSUPPORTED_MEDIA_TYPE = "UNSUPPORTED_MEDIA_TYPE"
    VALIDATION_ERROR = "VALIDATION_ERROR"
    RATE_LIMITED = "RATE_LIMITED"
    QUOTA_EXCEEDED = "QUOTA_EXCEEDED"
    AI_INVALID_RESPONSE = "AI_INVALID_RESPONSE"
    AI_UPSTREAM_ERROR = "AI_UPSTREAM_ERROR"
    SERVICE_UNAVAILABLE = "SERVICE_UNAVAILABLE"
    AI_TIMEOUT = "AI_TIMEOUT"
    INTERNAL_ERROR = "INTERNAL_ERROR"


class Ingredient(ContractModel):
    name: DisplayName
    name_key: NameKey

    @model_validator(mode="after")
    def validate_name_key(self) -> "Ingredient":
        if self.name_key != normalized_name_key(self.name):
            raise ValueError("name_key must be the normalized form of name")
        return self


class IngredientRecognitionResponse(ContractModel):
    request_id: UUID
    source: Literal[ApiSource.AI_GENERATED]
    ingredients: Annotated[list[Ingredient], Field(max_length=20)]
    requires_confirmation: StrictBool

    @model_validator(mode="after")
    def reject_duplicate_ingredients(self) -> "IngredientRecognitionResponse":
        if self.requires_confirmation is not True:
            raise ValueError("requires_confirmation must be true")
        keys = [item.name_key for item in self.ingredients]
        if len(keys) != len(set(keys)):
            raise ValueError("ingredients must have unique name_key values")
        return self


class RecipeSuggestionRequest(ContractModel):
    ingredients: Annotated[list[DisplayName], Field(min_length=1)]
    servings: StrictServings
    max_recipes: Annotated[int, Field(strict=True, ge=1, le=3)] = 3

    @field_validator("ingredients", mode="before")
    @classmethod
    def limit_raw_ingredient_entries(cls, value: object) -> object:
        if isinstance(value, list) and len(value) > 100:
            raise ValueError("ingredients contains too many raw entries")
        return value

    @model_validator(mode="after")
    def normalize_and_deduplicate_ingredients(self) -> "RecipeSuggestionRequest":
        unique: list[str] = []
        seen: set[str] = set()
        for ingredient in self.ingredients:
            display_name = " ".join(ingredient.split())
            key = normalized_name_key(display_name)
            if key not in seen:
                unique.append(display_name)
                seen.add(key)
        if len(unique) > 20:
            raise ValueError("ingredients must contain at most 20 unique names")
        self.ingredients = unique
        return self


class RecipeIngredient(Ingredient):
    quantity_text: Annotated[str, StringConstraints(strip_whitespace=True, max_length=80)] = ""
    unit: Annotated[str, StringConstraints(strip_whitespace=True, max_length=30)] = ""
    availability: Availability


class RecipeStep(ContractModel):
    step_number: Annotated[int, Field(strict=True, ge=1, le=15)]
    instruction: Annotated[
        str,
        StringConstraints(strip_whitespace=True, min_length=1, max_length=500),
    ]


class Recipe(ContractModel):
    recipe_id: UUID
    title: Annotated[
        str,
        StringConstraints(strip_whitespace=True, min_length=1, max_length=120),
    ]
    cook_time_minutes: Annotated[int, Field(strict=True, ge=1, le=1440)] | None = None
    servings: StrictServings
    ingredients: Annotated[list[RecipeIngredient], Field(min_length=1, max_length=30)]
    steps: Annotated[list[RecipeStep], Field(min_length=1, max_length=15)]

    @model_validator(mode="after")
    def validate_recipe_collections(self) -> "Recipe":
        ingredient_keys = [item.name_key for item in self.ingredients]
        if len(ingredient_keys) != len(set(ingredient_keys)):
            raise ValueError("recipe ingredients must have unique name_key values")

        actual_steps = [step.step_number for step in self.steps]
        expected_steps = list(range(1, len(self.steps) + 1))
        if actual_steps != expected_steps:
            raise ValueError("step_number values must be contiguous and start at 1")
        return self


class RecipeSuggestionResponse(ContractModel):
    request_id: UUID
    source: Literal[ApiSource.AI_GENERATED]
    generated_at: datetime
    recipes: Annotated[list[Recipe], Field(min_length=1, max_length=3)]

    @field_validator("generated_at", mode="before")
    @classmethod
    def require_generated_at_string(cls, value: object) -> object:
        if not isinstance(value, str):
            raise ValueError("generated_at must be an ISO-8601 string")
        return value

    @model_validator(mode="after")
    def validate_response(self) -> "RecipeSuggestionResponse":
        require_utc(self.generated_at, "generated_at")
        recipe_ids = [recipe.recipe_id for recipe in self.recipes]
        if len(recipe_ids) != len(set(recipe_ids)):
            raise ValueError("recipes must have unique recipe_id values")
        return self


class UsageResponse(ContractModel):
    request_id: UUID
    daily_limit_units: Annotated[int, Field(strict=True, ge=0)]
    used_units: Annotated[int, Field(strict=True, ge=0)]
    remaining_units: Annotated[int, Field(strict=True, ge=0)]
    recognition_cost_units: Annotated[int, Field(strict=True, ge=0)]
    suggestion_cost_units: Annotated[int, Field(strict=True, ge=0)]
    resets_at: datetime

    @field_validator("resets_at", mode="before")
    @classmethod
    def require_resets_at_string(cls, value: object) -> object:
        if not isinstance(value, str):
            raise ValueError("resets_at must be an ISO-8601 string")
        return value

    @model_validator(mode="after")
    def validate_usage_snapshot(self) -> "UsageResponse":
        require_utc(self.resets_at, "resets_at")
        if self.used_units > self.daily_limit_units:
            raise ValueError("used_units cannot exceed daily_limit_units")
        expected_remaining = self.daily_limit_units - self.used_units
        if self.remaining_units != expected_remaining:
            raise ValueError("remaining_units must match daily_limit_units minus used_units")
        return self


class ErrorDetail(ContractModel):
    code: ErrorCode
    message: Annotated[
        str,
        StringConstraints(strip_whitespace=True, min_length=1, max_length=300),
    ]
    retryable: StrictBool
    retry_after_seconds: Annotated[int, Field(strict=True, ge=0)] | None = None


class ErrorEnvelope(ContractModel):
    request_id: UUID
    error: ErrorDetail


def validate_suggestion_exchange(
    request: RecipeSuggestionRequest,
    response: RecipeSuggestionResponse,
) -> RecipeSuggestionResponse:
    if len(response.recipes) > request.max_recipes:
        raise ValueError("response recipes cannot exceed request max_recipes")

    available_keys = {normalized_name_key(item) for item in request.ingredients}
    for recipe in response.recipes:
        if recipe.servings != request.servings:
            raise ValueError("recipe servings must match request servings")
        for ingredient in recipe.ingredients:
            expected = (
                Availability.AVAILABLE
                if ingredient.name_key in available_keys
                else Availability.MISSING
            )
            if ingredient.availability != expected:
                raise ValueError("ingredient availability must match request ingredients")
    return response
