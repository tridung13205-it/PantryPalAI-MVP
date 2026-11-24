from typing import Annotated

from pydantic import BaseModel, ConfigDict, Field, StringConstraints, model_validator


class ProviderModel(BaseModel):
    model_config = ConfigDict(extra="forbid")


class ProviderIngredient(ProviderModel):
    name: Annotated[
        str,
        StringConstraints(strip_whitespace=True, min_length=1, max_length=80),
    ]
    quantity_text: Annotated[
        str,
        StringConstraints(strip_whitespace=True, max_length=80),
    ] = ""
    unit: Annotated[
        str,
        StringConstraints(strip_whitespace=True, max_length=30),
    ] = ""


class ProviderStep(ProviderModel):
    instruction: Annotated[
        str,
        StringConstraints(strip_whitespace=True, min_length=1, max_length=500),
    ]


class ProviderRecipe(ProviderModel):
    title: Annotated[
        str,
        StringConstraints(strip_whitespace=True, min_length=1, max_length=120),
    ]
    cook_time_minutes: Annotated[int, Field(strict=True, ge=1, le=1440)] | None = None
    servings: Annotated[int, Field(strict=True, ge=1, le=6)]
    ingredients: Annotated[list[ProviderIngredient], Field(min_length=1, max_length=30)]
    steps: Annotated[list[ProviderStep], Field(min_length=1, max_length=15)]

    @model_validator(mode="after")
    def reject_duplicate_ingredient_names(self) -> "ProviderRecipe":
        keys = [" ".join(item.name.casefold().split()) for item in self.ingredients]
        if len(keys) != len(set(keys)):
            raise ValueError("recipe ingredient names must be unique")
        return self


class ProviderSuggestion(ProviderModel):
    recipes: Annotated[list[ProviderRecipe], Field(min_length=1, max_length=3)]


class ProviderRecognizedIngredient(ProviderModel):
    name: Annotated[
        str,
        StringConstraints(strip_whitespace=True, min_length=1, max_length=80),
    ]


class ProviderRecognition(ProviderModel):
    ingredients: Annotated[list[ProviderRecognizedIngredient], Field(max_length=20)]
