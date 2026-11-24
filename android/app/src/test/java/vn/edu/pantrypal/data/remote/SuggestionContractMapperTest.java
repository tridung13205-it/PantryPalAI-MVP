package vn.edu.pantrypal.data.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import java.util.List;

import vn.edu.pantrypal.data.local.SuggestionHistory;

public final class SuggestionContractMapperTest {
    private final SuggestionContractMapper mapper = new SuggestionContractMapper();

    @Test
    public void mapsNullableCookTimeAndDeduplicatesNormalizedInput() {
        SuggestionModels.Request request = mapper.request(
                List.of(" Trứng ", "TRỨNG", "Cà chua"), 2, 3);
        SuggestionModels.Response response = validResponse();
        response.recipes.get(0).cookTimeMinutes = null;

        SuggestionHistory.Session session = mapper.response(
                request, response, response.requestId);

        assertEquals(List.of("Trứng", "Cà chua"), request.ingredients);
        assertNull(session.recipes().get(0).cookTimeMinutes());
        assertEquals("AI_GENERATED", session.recipes().get(0).sourceType());
    }

    @Test
    public void rejectsNonContiguousStepsAndMismatchedHeader() {
        SuggestionModels.Request request = mapper.request(List.of("Trứng"), 2, 3);
        SuggestionModels.Response invalidSteps = validResponse();
        invalidSteps.recipes.get(0).steps.get(0).stepNumber = 2;

        assertThrows(IllegalArgumentException.class,
                () -> mapper.response(request, invalidSteps, invalidSteps.requestId));

        SuggestionModels.Response valid = validResponse();
        assertThrows(IllegalArgumentException.class,
                () -> mapper.response(request, valid, "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"));
    }

    @Test
    public void rejectsAvailabilityThatDoesNotMatchConfirmedInput() {
        SuggestionModels.Request request = mapper.request(List.of("Trứng"), 2, 3);
        SuggestionModels.Response response = validResponse();
        response.recipes.get(0).ingredients.get(0).availability = "MISSING";

        assertThrows(IllegalArgumentException.class,
                () -> mapper.response(request, response, response.requestId));
    }

    static SuggestionModels.Response validResponse() {
        SuggestionModels.Response response = new SuggestionModels.Response();
        response.requestId = "3951d2fc-14bf-4c30-8a24-68fb0e14d0ee";
        response.source = "AI_GENERATED";
        response.generatedAt = "2026-11-09T03:00:00Z";
        SuggestionModels.Recipe recipe = new SuggestionModels.Recipe();
        recipe.recipeId = "c3c0948a-986b-48a4-983f-d6d7d1dca6a2";
        recipe.title = "Trứng hấp";
        recipe.cookTimeMinutes = 10;
        recipe.servings = 2;
        SuggestionModels.Ingredient ingredient = new SuggestionModels.Ingredient();
        ingredient.name = "Trứng";
        ingredient.nameKey = "trứng";
        ingredient.quantityText = "2";
        ingredient.unit = "quả";
        ingredient.availability = "AVAILABLE";
        recipe.ingredients = List.of(ingredient);
        SuggestionModels.Step step = new SuggestionModels.Step();
        step.stepNumber = 1;
        step.instruction = "Hấp chín trứng.";
        recipe.steps = List.of(step);
        response.recipes = List.of(recipe);
        return response;
    }
}
