package vn.edu.pantrypal.data.remote;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

public final class RecognitionContractMapper {
    public record Result(UUID requestId, List<String> ingredients) {
        public Result {
            ingredients = List.copyOf(ingredients);
        }
    }

    public Result response(RecognitionModels.Response response, String headerRequestId) {
        if (response == null || response.requestId == null || response.source == null
                || response.ingredients == null || response.requiresConfirmation == null) {
            throw new IllegalArgumentException("Incomplete recognition response");
        }
        UUID requestId = UUID.fromString(response.requestId);
        if (headerRequestId != null && !headerRequestId.equals(response.requestId)) {
            throw new IllegalArgumentException("Request id mismatch");
        }
        if (!"AI_GENERATED".equals(response.source)
                || !Boolean.TRUE.equals(response.requiresConfirmation)
                || response.ingredients.size() > 20) {
            throw new IllegalArgumentException("Recognition response violates contract");
        }
        List<String> ingredients = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        for (RecognitionModels.Ingredient ingredient : response.ingredients) {
            if (ingredient == null || ingredient.name == null || ingredient.nameKey == null) {
                throw new IllegalArgumentException("Invalid recognized ingredient");
            }
            String displayName = collapseWhitespace(ingredient.name);
            String expectedKey = normalizeKey(displayName);
            if (displayName.isEmpty() || displayName.length() > 80
                    || !expectedKey.equals(ingredient.nameKey) || !keys.add(expectedKey)) {
                throw new IllegalArgumentException("Invalid recognized ingredient");
            }
            ingredients.add(displayName);
        }
        return new Result(requestId, ingredients);
    }

    static String normalizeKey(String value) {
        return Normalizer.normalize(collapseWhitespace(value), Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT);
    }

    private static String collapseWhitespace(String value) {
        return value == null ? "" : value.trim().replaceAll("[\\p{Z}\\s]+", " ");
    }
}
