package vn.edu.pantrypal.data.remote;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import vn.edu.pantrypal.data.local.SuggestionHistory;
import vn.edu.pantrypal.recommendation.IngredientNormalizer;

/** Strict v1 contract validation before any response is rendered or persisted. */
public final class SuggestionContractMapper {
    public SuggestionModels.Request request(List<String> rawIngredients, int servings, int maxRecipes) {
        if (servings < 1 || servings > 6 || maxRecipes < 1 || maxRecipes > 3) {
            throw new IllegalArgumentException("servings/maxRecipes out of range");
        }
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String raw : rawIngredients) {
            String display = raw == null ? "" : raw.trim().replaceAll("[\\p{Z}\\s]+", " ");
            String key = IngredientNormalizer.normalize(display);
            if (!key.isEmpty() && unique.stream()
                    .map(IngredientNormalizer::normalize)
                    .noneMatch(key::equals)) {
                if (display.length() > 80) {
                    throw new IllegalArgumentException("ingredient too long");
                }
                unique.add(display);
            }
        }
        if (unique.isEmpty() || unique.size() > 20) {
            throw new IllegalArgumentException("ingredients size out of range");
        }
        return new SuggestionModels.Request(new ArrayList<>(unique), servings, maxRecipes);
    }

    public SuggestionHistory.Session response(
            SuggestionModels.Request request,
            SuggestionModels.Response response,
            String responseHeaderRequestId) {
        require(response != null, "missing response");
        UUID requestId = parseUuid(response.requestId, "request_id");
        if (responseHeaderRequestId != null && !responseHeaderRequestId.isBlank()) {
            require(requestId.equals(parseUuid(responseHeaderRequestId, "X-Request-ID")),
                    "request id mismatch");
        }
        require("AI_GENERATED".equals(response.source), "invalid source");
        long generatedAt = parseUtc(response.generatedAt);
        require(response.recipes != null
                        && !response.recipes.isEmpty()
                        && response.recipes.size() <= request.maxRecipes,
                "recipes size invalid");

        List<SuggestionHistory.Input> inputs = request.ingredients.stream()
                .map(name -> new SuggestionHistory.Input(
                        IngredientNormalizer.normalize(name), name))
                .collect(Collectors.toList());
        Set<String> inputKeys = inputs.stream()
                .map(SuggestionHistory.Input::nameKey)
                .collect(Collectors.toSet());
        List<SuggestionHistory.Recipe> recipes = new ArrayList<>();
        Set<String> recipeIds = new LinkedHashSet<>();
        for (SuggestionModels.Recipe wire : response.recipes) {
            UUID recipeId = parseUuid(wire.recipeId, "recipe_id");
            require(recipeIds.add(recipeId.toString()), "duplicate recipe id");
            requireText(wire.title, 120, "title");
            require(wire.cookTimeMinutes == null
                            || (wire.cookTimeMinutes >= 1 && wire.cookTimeMinutes <= 1440),
                    "cook time invalid");
            require(wire.servings == request.servings, "servings mismatch");
            require(wire.ingredients != null
                            && !wire.ingredients.isEmpty()
                            && wire.ingredients.size() <= 30,
                    "recipe ingredients invalid");
            List<SuggestionHistory.Ingredient> ingredients = new ArrayList<>();
            Set<String> nameKeys = new LinkedHashSet<>();
            for (SuggestionModels.Ingredient ingredient : wire.ingredients) {
                requireText(ingredient.name, 80, "ingredient name");
                requireText(ingredient.nameKey, 80, "ingredient name_key");
                require(IngredientNormalizer.normalize(ingredient.name).equals(ingredient.nameKey),
                        "ingredient key mismatch");
                require(nameKeys.add(ingredient.nameKey), "duplicate ingredient key");
                require(ingredient.quantityText != null && ingredient.quantityText.length() <= 80,
                        "quantity invalid");
                require(ingredient.unit != null && ingredient.unit.length() <= 30, "unit invalid");
                require(Set.of("AVAILABLE", "MISSING", "UNKNOWN").contains(ingredient.availability),
                        "availability invalid");
                String expectedAvailability = inputKeys.contains(ingredient.nameKey)
                        ? "AVAILABLE" : "MISSING";
                require(expectedAvailability.equals(ingredient.availability),
                        "availability does not match confirmed input");
                ingredients.add(new SuggestionHistory.Ingredient(
                        UUID.randomUUID().toString(),
                        ingredient.nameKey,
                        ingredient.name.trim(),
                        ingredient.quantityText,
                        ingredient.unit,
                        ingredient.availability));
            }
            require(wire.steps != null && !wire.steps.isEmpty() && wire.steps.size() <= 15,
                    "steps size invalid");
            List<String> steps = new ArrayList<>();
            for (int index = 0; index < wire.steps.size(); index++) {
                SuggestionModels.Step step = wire.steps.get(index);
                require(step.stepNumber == index + 1, "steps not contiguous");
                requireText(step.instruction, 500, "step instruction");
                steps.add(step.instruction.trim());
            }
            recipes.add(new SuggestionHistory.Recipe(
                    recipeId.toString(),
                    wire.title.trim(),
                    wire.cookTimeMinutes,
                    wire.servings,
                    response.source,
                    generatedAt,
                    ingredients,
                    steps));
        }
        return new SuggestionHistory.Session(
                requestId.toString(), requestId.toString(), generatedAt,
                request.servings, inputs, recipes);
    }

    private static UUID parseUuid(String value, String field) {
        require(value != null, field + " missing");
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException(field + " invalid", error);
        }
    }

    private static long parseUtc(String value) {
        require(value != null, "generated_at missing");
        try {
            OffsetDateTime timestamp = OffsetDateTime.parse(value);
            require(timestamp.getOffset().equals(ZoneOffset.UTC), "generated_at must be UTC");
            return Instant.from(timestamp).toEpochMilli();
        } catch (RuntimeException error) {
            throw new IllegalArgumentException("generated_at invalid", error);
        }
    }

    private static void requireText(String value, int maxLength, String field) {
        require(value != null && !value.trim().isEmpty() && value.trim().length() <= maxLength,
                field + " invalid");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
