package vn.edu.pantrypal.recommendation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public final class OfflineRecommendationEngineTest {
    private final OfflineRecommendationEngine engine = new OfflineRecommendationEngine();

    @Test
    public void ranksCompleteThenScoreAndReturnsLocalProvenance() {
        List<OfflineRecommendationEngine.Candidate> candidates = List.of(
                candidate("owner-a", "partial", "Trứng hấp", false, 10,
                        List.of("TRỨNG", " nước ")),
                candidate("owner-a", "best", "Trứng xào cà chua", false, 9,
                        List.of("trứng", "cà chua", "dầu ăn")),
                candidate("owner-a", "complete", "Trứng cà chua", false, 8,
                        List.of("trứng", "cà chua")));

        List<OfflineRecommendationEngine.RecipeMatch> result = engine.recommend(
                "owner-a", List.of(" trứng ", "CÀ CHUA"), candidates);

        assertEquals(List.of("complete", "best", "partial"),
                result.stream().map(OfflineRecommendationEngine.RecipeMatch::recipeId).toList());
        assertEquals(OfflineRecommendationEngine.SOURCE_MODE, result.get(0).sourceMode());
        assertEquals(List.of("dầu ăn"), result.get(1).missingNames());
    }

    @Test
    public void filtersOtherOwnersAndUnqualifiedCandidates() {
        List<OfflineRecommendationEngine.RecipeMatch> result = engine.recommend(
                "owner-b",
                List.of("trứng", "cà chua", "hành"),
                List.of(
                        candidate("owner-a", "foreign", "Món A", true, 20, List.of("trứng")),
                        candidate("owner-b", "unrelated", "Món B", true, 20, List.of("rau")),
                        candidate("owner-b", "low-coverage", "Món C", true, 20, List.of("trứng"))));

        assertTrue(result.isEmpty());
    }

    @Test
    public void deduplicatesNormalizedTitleAndReturnsAtMostThree() {
        List<OfflineRecommendationEngine.RecipeMatch> result = engine.recommend(
                "owner-a",
                List.of("trứng"),
                List.of(
                        candidate("owner-a", "new", " Trứng hấp ", true, 30, List.of("trứng")),
                        candidate("owner-a", "old", "TRỨNG HẤP", false, 10, List.of("trứng")),
                        candidate("owner-a", "two", "Món 2", false, 9, List.of("trứng")),
                        candidate("owner-a", "three", "Món 3", false, 8, List.of("trứng")),
                        candidate("owner-a", "four", "Món 4", false, 7, List.of("trứng"))));

        assertEquals(3, result.size());
        assertEquals("new", result.get(0).recipeId());
        assertTrue(result.stream().noneMatch(match -> match.recipeId().equals("old")));
    }

    @Test
    public void rejectsEmptyInputAndCandidatesWithoutSteps() {
        assertThrows(
                IllegalArgumentException.class,
                () -> engine.recommend("owner-a", List.of(" "), List.of()));

        OfflineRecommendationEngine.Candidate noSteps = new OfflineRecommendationEngine.Candidate(
                "owner-a", "recipe", "Món", false, 1, List.of("trứng"), List.of());
        assertTrue(engine.recommend("owner-a", List.of("trứng"), List.of(noSteps)).isEmpty());

        OfflineRecommendationEngine.Candidate blankSteps = new OfflineRecommendationEngine.Candidate(
                "owner-a", "blank", "Món trống", false, 1,
                List.of("trứng"), List.of(" ", "\t", "\u00a0"));
        assertTrue(engine.recommend("owner-a", List.of("trứng"), List.of(blankSteps)).isEmpty());
    }

    @Test
    public void acceptsExactHalfCoverageAndReturnsImmutableSnapshot() {
        List<OfflineRecommendationEngine.RecipeMatch> result = engine.recommend(
                "owner-a",
                List.of("trứng", "cà chua"),
                List.of(candidate("owner-a", "half", "Trứng hấp", false, 1, List.of("trứng"))));

        assertEquals(1, result.size());
        assertThrows(
                UnsupportedOperationException.class,
                () -> result.get(0).matchedNames().add("không được sửa"));
    }

    @Test
    public void normalizesNfcAndUnicodeWhitespace() {
        assertEquals("cà chua", IngredientNormalizer.normalize("  CA\u0300\u00a0\tCHUA  "));
    }

    private static OfflineRecommendationEngine.Candidate candidate(
            String owner,
            String recipeId,
            String title,
            boolean favorite,
            long generatedAt,
            List<String> ingredients) {
        return new OfflineRecommendationEngine.Candidate(
                owner, recipeId, title, favorite, generatedAt, ingredients, List.of("Nấu chín"));
    }
}
