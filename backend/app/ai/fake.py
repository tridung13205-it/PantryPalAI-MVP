from app.ai.models import (
    ProviderIngredient,
    ProviderRecipe,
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
