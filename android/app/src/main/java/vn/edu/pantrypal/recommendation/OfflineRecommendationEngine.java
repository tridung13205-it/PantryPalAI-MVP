package vn.edu.pantrypal.recommendation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Deterministic local ranking. This class has no Android, database or network dependency. */
public final class OfflineRecommendationEngine {
    public static final String SOURCE_MODE = "LOCAL_HISTORY";
    private static final int MAX_RESULTS = 3;

    public record Candidate(
            String ownerUid,
            String recipeId,
            String title,
            boolean favorite,
            long generatedAt,
            List<String> ingredientNameKeys,
            List<String> steps) {
        public Candidate {
            if (ownerUid == null || ownerUid.isBlank()
                    || recipeId == null || recipeId.isBlank()
                    || title == null || title.isBlank()) {
                throw new IllegalArgumentException("candidate identity must not be blank");
            }
            ingredientNameKeys = List.copyOf(ingredientNameKeys);
            steps = List.copyOf(steps);
        }
    }

    public record RecipeMatch(
            String recipeId,
            String title,
            List<String> matchedNames,
            List<String> missingNames,
            double score,
            String sourceMode) {
        public RecipeMatch {
            matchedNames = List.copyOf(matchedNames);
            missingNames = List.copyOf(missingNames);
        }
    }

    public List<RecipeMatch> recommend(
            String ownerUid,
            Collection<String> rawInputs,
            Collection<Candidate> candidates) {
        if (ownerUid == null || ownerUid.isBlank()) {
            throw new IllegalArgumentException("ownerUid must not be blank");
        }
        Set<String> inputs = normalizedSet(rawInputs);
        if (inputs.isEmpty() || inputs.size() > 20) {
            throw new IllegalArgumentException("input must contain 1 to 20 ingredients");
        }

        List<RankedMatch> ranked = new ArrayList<>();
        for (Candidate candidate : candidates) {
            if (!ownerUid.equals(candidate.ownerUid()) || !hasUsableStep(candidate.steps())) {
                continue;
            }
            Set<String> recipeIngredients = normalizedSet(candidate.ingredientNameKeys());
            if (recipeIngredients.isEmpty()) {
                continue;
            }

            List<String> matched = recipeIngredients.stream()
                    .filter(inputs::contains)
                    .sorted()
                    .collect(Collectors.toList());
            if (matched.isEmpty()) {
                continue;
            }
            double inputCoverage = (double) matched.size() / inputs.size();
            if (inputCoverage < 0.5d) {
                continue;
            }
            List<String> missing = recipeIngredients.stream()
                    .filter(name -> !inputs.contains(name))
                    .sorted()
                    .collect(Collectors.toList());
            double recipeCoverage = (double) matched.size() / recipeIngredients.size();
            double score = 0.7d * recipeCoverage + 0.3d * inputCoverage;
            ranked.add(new RankedMatch(candidate, matched, missing, score));
        }

        ranked.sort(RANKING);
        Set<String> seenTitles = new LinkedHashSet<>();
        List<RecipeMatch> results = new ArrayList<>();
        for (RankedMatch match : ranked) {
            String titleKey = IngredientNormalizer.normalize(match.candidate().title());
            if (titleKey.isEmpty() || !seenTitles.add(titleKey)) {
                continue;
            }
            results.add(new RecipeMatch(
                    match.candidate().recipeId(),
                    match.candidate().title(),
                    match.matched(),
                    match.missing(),
                    match.score(),
                    SOURCE_MODE));
            if (results.size() == MAX_RESULTS) {
                break;
            }
        }
        return List.copyOf(results);
    }

    private static Set<String> normalizedSet(Collection<String> values) {
        if (values == null) {
            return Set.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String value : values) {
            String key = IngredientNormalizer.normalize(value);
            if (!key.isEmpty()) {
                normalized.add(key);
            }
        }
        return normalized;
    }

    private static boolean hasUsableStep(List<String> steps) {
        for (String step : steps) {
            if (!IngredientNormalizer.normalize(step).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private record RankedMatch(
            Candidate candidate, List<String> matched, List<String> missing, double score) {}

    private static final Comparator<RankedMatch> RANKING = Comparator
            .comparing((RankedMatch match) -> !match.missing().isEmpty())
            .thenComparing(Comparator.comparingDouble(RankedMatch::score).reversed())
            .thenComparingInt(match -> match.missing().size())
            .thenComparing(match -> !match.candidate().favorite())
            .thenComparing(
                    Comparator.comparingLong(
                                    (RankedMatch match) -> match.candidate().generatedAt())
                            .reversed())
            .thenComparing(match -> match.candidate().recipeId());
}
