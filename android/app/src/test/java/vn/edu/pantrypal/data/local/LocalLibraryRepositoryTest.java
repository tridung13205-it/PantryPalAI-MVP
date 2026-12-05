package vn.edu.pantrypal.data.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;
import java.util.stream.Collectors;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class LocalLibraryRepositoryTest {
    private static final long NOW = 2_000_000_000_000L;

    private Context context;
    private PantryPalDatabaseHelper helper;
    private SQLiteDatabase database;
    private SuggestionHistoryRepository writer;
    private LocalLibraryRepository repository;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        context.deleteDatabase(PantryPalDatabaseContract.DATABASE_NAME);
        helper = new PantryPalDatabaseHelper(context);
        database = helper.getWritableDatabase();
        writer = new SuggestionHistoryRepository(helper);
        repository = new LocalLibraryRepository(helper);
    }

    @After
    public void tearDown() {
        helper.close();
        context.deleteDatabase(PantryPalDatabaseContract.DATABASE_NAME);
    }

    @Test
    public void allReadsAndMutationsStayInsideOwner() {
        writer.save("owner-a", session("a", "Trứng hấp", "trung"), NOW);
        writer.save("owner-b", session("b", "Món bí mật", "trung"), NOW);

        assertEquals(1, repository.listHistory("owner-a", 50, 0).size());
        assertNull(repository.getRecipe("owner-a", "recipe-b"));
        assertFalse(repository.setFavorite("owner-a", "recipe-b", true, NOW));
        assertFalse(repository.deleteSession("owner-a", "session-b"));
        assertEquals(1, count("recommendation_sessions", "owner_uid=?", "owner-b"));
    }

    @Test
    public void favoriteSearchEscapesWildcardsAndSupportsPagination() {
        writer.save("owner-a", session("percent", "Canh 100%", "rau"), NOW);
        writer.save("owner-a", session("plain", "Canh 100 rau", "rau"), NOW + 1);
        writer.save("owner-a", session("underscore", "Món_A", "rau"), NOW + 2);
        writer.save("owner-a", session("slash", "Món\\A", "rau"), NOW + 3);
        assertTrue(repository.setFavorite("owner-a", "recipe-percent", true, NOW));
        assertTrue(repository.setFavorite("owner-a", "recipe-plain", true, NOW + 1));
        assertTrue(repository.setFavorite("owner-a", "recipe-underscore", true, NOW + 2));
        assertTrue(repository.setFavorite("owner-a", "recipe-slash", true, NOW + 3));

        List<LocalLibraryRepository.RecipeSummary> literalPercent =
                repository.searchFavorites("owner-a", "%", 50, 0);

        assertEquals(1, literalPercent.size());
        assertEquals("recipe-percent", literalPercent.get(0).recipeId());
        assertEquals("recipe-underscore",
                repository.searchFavorites("owner-a", "_", 50, 0).get(0).recipeId());
        assertEquals("recipe-slash",
                repository.searchFavorites("owner-a", "\\", 50, 0).get(0).recipeId());
        assertEquals(1, repository.searchFavorites("owner-a", "", 1, 1).size());
    }

    @Test
    public void historySessionExposesEveryRecipeInStoredOrder() {
        List<SuggestionHistory.Recipe> recipes = List.of(
                recipe("one", "Món một", "trứng"),
                recipe("two", "Món hai", "rau"),
                recipe("three", "Món ba", "cá"));
        SuggestionHistory.Session session = new SuggestionHistory.Session(
                "session-three", "request-three", NOW, 2,
                List.of(new SuggestionHistory.Input("trứng", "Trứng")), recipes);
        writer.save("owner-a", session, NOW);

        LocalLibraryRepository.HistoryItem item =
                repository.listHistory("owner-a", 50, 0).get(0);

        assertEquals(List.of("recipe-one", "recipe-two", "recipe-three"),
                item.recipes().stream()
                        .map(LocalLibraryRepository.RecipeSummary::recipeId)
                        .collect(Collectors.toList()));
        for (LocalLibraryRepository.RecipeSummary summary : item.recipes()) {
            assertEquals(summary.recipeId(),
                    repository.getRecipe("owner-a", summary.recipeId()).recipeId());
        }
    }

    @Test
    public void deletingHistoryKeepsFavoriteAndRemovesOrphan() {
        writer.save("owner-a", session("favorite", "Món thích", "trung"), NOW);
        writer.save("owner-a", session("orphan", "Món thường", "rau"), NOW + 1);
        repository.setFavorite("owner-a", "recipe-favorite", true, NOW);

        assertTrue(repository.deleteSession("owner-a", "session-favorite"));
        assertTrue(repository.deleteSession("owner-a", "session-orphan"));

        assertEquals(1, count("recipe_snapshots", "owner_uid=?", "owner-a"));
        assertEquals("recipe-favorite",
                repository.searchFavorites("owner-a", "", 50, 0).get(0).recipeId());
    }

    @Test
    public void offlineRecommendationDoesNotWriteHistoryAndRecomputesMissingIngredients() {
        writer.save("owner-a", sessionWithIngredients(
                "offline", "Trứng cà chua", List.of("trứng", "cà chua", "dầu ăn")), NOW);
        int sessionsBefore = count("recommendation_sessions", "owner_uid=?", "owner-a");

        List<LocalLibraryRepository.OfflineResult> results = repository.recommend(
                "owner-a", List.of(" Trứng ", "CÀ CHUA"));

        assertEquals(1, results.size());
        assertEquals("LOCAL_HISTORY", results.get(0).match().sourceMode());
        assertEquals(List.of("dầu ăn"), results.get(0).match().missingNames());
        assertEquals(sessionsBefore,
                count("recommendation_sessions", "owner_uid=?", "owner-a"));
    }

    private static SuggestionHistory.Session session(String id, String title, String nameKey) {
        return sessionWithIngredients(id, title, List.of(nameKey));
    }

    private static SuggestionHistory.Session sessionWithIngredients(
            String id, String title, List<String> ingredientKeys) {
        List<SuggestionHistory.Ingredient> ingredients = ingredientKeys.stream()
                .map(key -> new SuggestionHistory.Ingredient(
                        "ingredient-" + id + '-' + key, key, key, "1", "", "AVAILABLE"))
                .collect(Collectors.toList());
        SuggestionHistory.Recipe recipe = new SuggestionHistory.Recipe(
                "recipe-" + id, title, 20, 2, "AI_GENERATED", NOW,
                ingredients, List.of("Nấu chín"));
        return new SuggestionHistory.Session(
                "session-" + id, "request-" + id, NOW, 2,
                List.of(new SuggestionHistory.Input(ingredientKeys.get(0), ingredientKeys.get(0))),
                List.of(recipe));
    }

    private static SuggestionHistory.Recipe recipe(String id, String title, String nameKey) {
        return new SuggestionHistory.Recipe(
                "recipe-" + id, title, 20, 2, "AI_GENERATED", NOW,
                List.of(new SuggestionHistory.Ingredient(
                        "ingredient-" + id, nameKey, nameKey, "1", "", "AVAILABLE")),
                List.of("Nấu chín"));
    }

    private int count(String table, String selection, String... args) {
        try (Cursor cursor = database.query(
                table, new String[] {"count(*)"}, selection, args, null, null, null)) {
            cursor.moveToFirst();
            return cursor.getInt(0);
        }
    }
}

