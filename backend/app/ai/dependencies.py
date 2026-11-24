from functools import lru_cache

from app.ai.fake import FakeRecipeAiProvider
from app.ai.gemini import GeminiRecipeAiProvider
from app.ai.provider import RecipeAiProvider
from app.ai.recognition_service import IngredientRecognitionService
from app.ai.service import AiAdmissionController, RecipeSuggestionService
from app.config import get_settings
from app.policy.dependencies import get_reservation_service


@lru_cache
def get_ai_provider() -> RecipeAiProvider:
    settings = get_settings()
    if settings.ai_provider == "fake":
        return FakeRecipeAiProvider()
    if settings.gemini_api_key is None or settings.gemini_model is None:
        raise RuntimeError("Gemini provider is not configured")
    return GeminiRecipeAiProvider(
        api_key=settings.gemini_api_key.get_secret_value(),
        model=settings.gemini_model,
        connect_timeout_seconds=settings.ai_connect_timeout_seconds,
        total_timeout_seconds=settings.ai_timeout_seconds,
        max_output_tokens=settings.ai_max_output_tokens,
    )


@lru_cache
def get_admission_controller() -> AiAdmissionController:
    return AiAdmissionController(get_settings().ai_max_concurrency)


@lru_cache
def get_suggestion_service() -> RecipeSuggestionService:
    return RecipeSuggestionService(
        get_ai_provider(),
        get_reservation_service(),
        get_admission_controller(),
        get_settings(),
    )


@lru_cache
def get_recognition_service() -> IngredientRecognitionService:
    return IngredientRecognitionService(
        get_ai_provider(),
        get_reservation_service(),
        get_admission_controller(),
    )
