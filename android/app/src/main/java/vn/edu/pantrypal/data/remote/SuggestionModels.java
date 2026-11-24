package vn.edu.pantrypal.data.remote;

import com.squareup.moshi.Json;

import java.util.List;

/** Wire-only DTOs for API v1. Business validation lives in SuggestionContractMapper. */
public final class SuggestionModels {
    private SuggestionModels() {}

    public static final class Request {
        public final List<String> ingredients;
        public final int servings;
        @Json(name = "max_recipes") public final int maxRecipes;

        public Request(List<String> ingredients, int servings, int maxRecipes) {
            this.ingredients = List.copyOf(ingredients);
            this.servings = servings;
            this.maxRecipes = maxRecipes;
        }
    }

    public static final class Response {
        @Json(name = "request_id") public String requestId;
        public String source;
        @Json(name = "generated_at") public String generatedAt;
        public List<Recipe> recipes;
    }

    public static final class Recipe {
        @Json(name = "recipe_id") public String recipeId;
        public String title;
        @Json(name = "cook_time_minutes") public Integer cookTimeMinutes;
        public int servings;
        public List<Ingredient> ingredients;
        public List<Step> steps;
    }

    public static final class Ingredient {
        public String name;
        @Json(name = "name_key") public String nameKey;
        @Json(name = "quantity_text") public String quantityText;
        public String unit;
        public String availability;
    }

    public static final class Step {
        @Json(name = "step_number") public int stepNumber;
        public String instruction;
    }

    public static final class ErrorEnvelope {
        @Json(name = "request_id") public String requestId;
        public ApiError error;
    }

    public static final class ApiError {
        public String code;
        public String message;
        public Boolean retryable;
        @Json(name = "retry_after_seconds") public Integer retryAfterSeconds;
    }
}
