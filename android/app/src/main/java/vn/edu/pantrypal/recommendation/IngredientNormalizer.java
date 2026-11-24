package vn.edu.pantrypal.recommendation;

import java.text.Normalizer;
import java.util.Locale;

public final class IngredientNormalizer {
    private IngredientNormalizer() {}

    public static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return Normalizer.normalize(value, Normalizer.Form.NFC)
                .replaceAll("[\\p{Z}\\s]+", " ")
                .trim()
                .toLowerCase(Locale.ROOT);
    }
}
