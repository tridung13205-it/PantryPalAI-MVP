package vn.edu.pantrypal.data.local;

import java.util.List;
import java.util.Objects;

/** Validated value objects used by the atomic history writer. */
public final class SuggestionHistory {
    private SuggestionHistory() {}

    public record Input(String nameKey, String displayName) {
        public Input {
            requireText(nameKey, "nameKey");
            requireText(displayName, "displayName");
        }
    }

    public record Ingredient(
            String ingredientId,
            String nameKey,
            String displayName,
            String quantityText,
            String unit,
            String availability) {
        public Ingredient {
            requireText(ingredientId, "ingredientId");
            requireText(nameKey, "nameKey");
            requireText(displayName, "displayName");
            quantityText = Objects.requireNonNull(quantityText, "quantityText");
            unit = Objects.requireNonNull(unit, "unit");
            if (!List.of("AVAILABLE", "MISSING", "UNKNOWN").contains(availability)) {
                throw new IllegalArgumentException("invalid availability");
            }
        }
    }

    public record Recipe(
            String recipeId,
            String title,
            Integer cookTimeMinutes,
            int servings,
            String sourceType,
            long generatedAt,
            List<Ingredient> ingredients,
            List<String> steps) {
        public Recipe {
            requireText(recipeId, "recipeId");
            requireText(title, "title");
            if (cookTimeMinutes != null
                    && (cookTimeMinutes < 1 || cookTimeMinutes > 1440)) {
                throw new IllegalArgumentException("cookTimeMinutes out of range");
            }
            if (servings < 1 || servings > 6) {
                throw new IllegalArgumentException("servings out of range");
            }
            if (!List.of("AI_GENERATED", "DEMO_FIXTURE").contains(sourceType)) {
                throw new IllegalArgumentException("invalid sourceType");
            }
            if (generatedAt <= 0) {
                throw new IllegalArgumentException("generatedAt must be positive");
            }
            ingredients = List.copyOf(ingredients);
            steps = List.copyOf(steps);
            if (ingredients.isEmpty() || ingredients.size() > 30) {
                throw new IllegalArgumentException("ingredients size out of range");
            }
            if (steps.isEmpty() || steps.size() > 15 || steps.stream().anyMatch(String::isBlank)) {
                throw new IllegalArgumentException("steps size/content invalid");
            }
        }
    }

    public record Session(
            String sessionId,
            String apiRequestId,
            long createdAt,
            int servings,
            List<Input> inputs,
            List<Recipe> recipes) {
        public Session {
            requireText(sessionId, "sessionId");
            requireText(apiRequestId, "apiRequestId");
            if (createdAt <= 0) {
                throw new IllegalArgumentException("createdAt must be positive");
            }
            if (servings < 1 || servings > 6) {
                throw new IllegalArgumentException("servings out of range");
            }
            inputs = List.copyOf(inputs);
            recipes = List.copyOf(recipes);
            if (inputs.isEmpty() || inputs.size() > 20) {
                throw new IllegalArgumentException("inputs size out of range");
            }
            if (recipes.isEmpty() || recipes.size() > 3) {
                throw new IllegalArgumentException("recipes size out of range");
            }
            if (recipes.stream().anyMatch(recipe -> recipe.servings() != servings)) {
                throw new IllegalArgumentException("recipe servings do not match session");
            }
        }
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
    }
}
