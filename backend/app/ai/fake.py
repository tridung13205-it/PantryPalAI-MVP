from app.ai.models import (
    ProviderIngredient,
    ProviderRecipe,
    ProviderRecognition,
    ProviderRecognizedIngredient,
    ProviderStep,
    ProviderSuggestion,
)


class FakeRecipeAiProvider:
    """Deterministic provider for tests and local development only."""

    def __init__(self) -> None:
        self.call_count = 0

    async def suggest(
        self,
        ingredients: list[str],
        servings: int,
        max_recipes: int,
    ) -> ProviderSuggestion:
        self.call_count += 1
        primary = ingredients[0]
        return ProviderSuggestion(
            recipes=[
                ProviderRecipe(
                    title=f"Món {primary}",
                    cook_time_minutes=15,
                    servings=servings,
                    ingredients=[
                        ProviderIngredient(name=primary, quantity_text="1", unit="phần")
                    ],
                    steps=[ProviderStep(instruction=f"Sơ chế và nấu chín {primary}.")],
                )
            ][:max_recipes]
        )

    async def recognize(
        self,
        image_bytes: bytes,
        mime_type: str,
    ) -> ProviderRecognition:
        self.call_count += 1
        return ProviderRecognition(
            ingredients=[ProviderRecognizedIngredient(name="Nguyên liệu mẫu")]
        )
