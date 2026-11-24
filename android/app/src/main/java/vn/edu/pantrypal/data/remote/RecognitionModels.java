package vn.edu.pantrypal.data.remote;

import com.squareup.moshi.Json;

import java.util.List;

/** Wire-only DTOs for POST /v1/ingredient-recognitions. */
public final class RecognitionModels {
    private RecognitionModels() {}

    public static final class Response {
        @Json(name = "request_id") public String requestId;
        public String source;
        public List<Ingredient> ingredients;
        @Json(name = "requires_confirmation") public Boolean requiresConfirmation;
    }

    public static final class Ingredient {
        public String name;
        @Json(name = "name_key") public String nameKey;
    }
}
