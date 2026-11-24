from dataclasses import dataclass
from typing import Protocol

from app.ai.models import ProviderSuggestion


class RecipeAiProvider(Protocol):
    async def suggest(
        self,
        ingredients: list[str],
        servings: int,
        max_recipes: int,
    ) -> ProviderSuggestion: ...


@dataclass(slots=True)
class AiProviderError(Exception):
    """Sanitized provider failure. Raw provider details must not cross this boundary."""


class AiProviderTimeout(AiProviderError):
    pass


class AiProviderInvalidResponse(AiProviderError):
    pass


class AiProviderUpstreamError(AiProviderError):
    pass
