package vn.edu.pantrypal.data.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteConstraintException;
import android.database.sqlite.SQLiteDatabase;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class SuggestionHistoryRepositoryTest {
    private static final long NOW = 2_000_000_000_000L;

    private Context context;
    private PantryPalDatabaseHelper helper;
    private SQLiteDatabase database;
    private SuggestionHistoryRepository repository;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        context.deleteDatabase(PantryPalDatabaseContract.DATABASE_NAME);
        helper = new PantryPalDatabaseHelper(context);
        database = helper.getWritableDatabase();
        repository = new SuggestionHistoryRepository(helper, 3, TimeUnit.DAYS.toMillis(90));
    }

    @After
    public void tearDown() {
        helper.close();
        context.deleteDatabase(PantryPalDatabaseContract.DATABASE_NAME);
    }

    @Test
    public void savesCompleteSessionAndTreatsRequestReplayAsNoOp() {
        SuggestionHistory.Session first = session("session-1", "request-1", "recipe-1", NOW);

        assertTrue(repository.save("owner-a", first, NOW));
        assertFalse(repository.save(
                "owner-a", session("session-replay", "request-1", "recipe-2", NOW), NOW));

        assertEquals(1, count("recommendation_sessions", "owner_uid=?", "owner-a"));
        assertEquals(1, count("session_inputs", "owner_uid=?", "owner-a"));
        assertEquals(1, count("session_recipes", "owner_uid=?", "owner-a"));
        assertEquals(1, count("recipe_snapshots", "owner_uid=?", "owner-a"));
        assertEquals(1, count("recipe_ingredients", "owner_uid=?", "owner-a"));
        assertEquals(2, count("recipe_steps", "owner_uid=?", "owner-a"));
    }

    @Test
    public void failureMidRecipeRollsBackEveryTable() {
        SuggestionHistory.Ingredient first = ingredient("duplicate-id", "ca-rot");
        SuggestionHistory.Ingredient second = ingredient("duplicate-id", "khoai-tay");
        SuggestionHistory.Recipe invalidAtDatabase = new SuggestionHistory.Recipe(
                "recipe-1", "Món thử", 20, 2, "AI_GENERATED", NOW,
                List.of(first, second), List.of("Bước một"));
        SuggestionHistory.Session session = new SuggestionHistory.Session(
                "session-1", "request-1", NOW, 2,
                List.of(new SuggestionHistory.Input("ca-rot", "Cà rốt")),
                List.of(invalidAtDatabase));

        assertThrows(
                SQLiteConstraintException.class,
                () -> repository.save("owner-a", session, NOW));

        assertEquals(0, count("recipe_snapshots", "owner_uid=?", "owner-a"));
        assertEquals(0, count("ingredients", "owner_uid=?", "owner-a"));
        assertEquals(0, count("recommendation_sessions", "owner_uid=?", "owner-a"));
    }

    @Test
    public void retentionDeletesOldSessionButKeepsFavoriteSnapshot() {
        long oldTime = NOW - TimeUnit.DAYS.toMillis(91);
        repository.save("owner-a", session("old-session", "old-request", "favorite", oldTime), oldTime);

        ContentValues favorite = new ContentValues();
        favorite.put("is_favorite", 1);
        favorite.put("saved_at", oldTime);
        database.update(
                "recipe_snapshots", favorite,
                "owner_uid=? AND recipe_id=?", new String[] {"owner-a", "favorite"});

        repository.save("owner-a", session("new-session", "new-request", "new-recipe", NOW), NOW);

        assertEquals(1, count(
                "recommendation_sessions", "owner_uid=? AND session_id=?", "owner-a", "new-session"));
        assertEquals(1, count(
                "recipe_snapshots", "owner_uid=? AND recipe_id=?", "owner-a", "favorite"));
    }

    @Test
    public void retentionHonorsConfiguredSessionLimitPerOwner() {
        for (int index = 0; index < 4; index++) {
            repository.save(
                    "owner-a",
                    session("session-" + index, "request-" + index, "recipe-" + index, NOW + index),
                    NOW + index);
        }
        repository.save(
                "owner-b", session("other-session", "other-request", "other-recipe", NOW), NOW);

        assertEquals(3, count("recommendation_sessions", "owner_uid=?", "owner-a"));
        assertEquals(1, count("recommendation_sessions", "owner_uid=?", "owner-b"));
        assertEquals(0, count(
                "recipe_snapshots", "owner_uid=? AND recipe_id=?", "owner-a", "recipe-0"));
    }

    @Test
    public void persistsNullableCookTimeFromApiContract() {
        SuggestionHistory.Recipe recipe = new SuggestionHistory.Recipe(
                "recipe-null-time", "Món chưa rõ thời gian", null, 2,
                "AI_GENERATED", NOW,
                List.of(ingredient("ingredient-null-time", "trung")),
                List.of("Nấu chín kỹ"));
        SuggestionHistory.Session session = new SuggestionHistory.Session(
                "session-null-time", "request-null-time", NOW, 2,
                List.of(new SuggestionHistory.Input("trung", "Trứng")),
                List.of(recipe));

        assertTrue(repository.save("owner-a", session, NOW));
        try (Cursor cursor = database.query(
                "recipe_snapshots",
                new String[] {"cook_time_minutes"},
                "owner_uid=? AND recipe_id=?",
                new String[] {"owner-a", "recipe-null-time"},
                null, null, null)) {
            assertTrue(cursor.moveToFirst());
            assertTrue(cursor.isNull(0));
        }
    }

    private static SuggestionHistory.Session session(
            String sessionId, String requestId, String recipeId, long createdAt) {
        SuggestionHistory.Recipe recipe = new SuggestionHistory.Recipe(
                recipeId,
                "Canh rau",
                20,
                2,
                "AI_GENERATED",
                createdAt,
                List.of(ingredient("ingredient-" + recipeId, "ca-rot-" + recipeId)),
                List.of("Sơ chế nguyên liệu", "Nấu chín"));
        return new SuggestionHistory.Session(
                sessionId,
                requestId,
                createdAt,
                2,
                List.of(new SuggestionHistory.Input("ca-rot", "Cà rốt")),
                List.of(recipe));
    }

    private static SuggestionHistory.Ingredient ingredient(String id, String nameKey) {
        return new SuggestionHistory.Ingredient(
                id, nameKey, "Nguyên liệu", "1", "củ", "AVAILABLE");
    }

    private int count(String table, String selection, String... args) {
        try (Cursor cursor = database.query(
                table, new String[] {"count(*)"}, selection, args, null, null, null)) {
            cursor.moveToFirst();
            return cursor.getInt(0);
        }
    }
}
