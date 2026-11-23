package vn.edu.pantrypal.data.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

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

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class PantryPalDatabaseRobolectricTest {
    private Context context;
    private PantryPalDatabaseHelper helper;
    private SQLiteDatabase database;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        context.deleteDatabase(PantryPalDatabaseContract.DATABASE_NAME);
        helper = new PantryPalDatabaseHelper(context);
        database = helper.getWritableDatabase();
    }

    @After
    public void tearDown() {
        helper.close();
        context.deleteDatabase(PantryPalDatabaseContract.DATABASE_NAME);
    }

    @Test
    public void createsSevenTablesAndEnablesForeignKeys() {
        assertEquals(1, scalar("PRAGMA foreign_keys"));
        assertEquals(
                7,
                scalar(
                        "SELECT count(*) FROM sqlite_master WHERE type='table' AND name IN "
                                + "('recipe_snapshots','ingredients','recipe_ingredients',"
                                + "'recipe_steps','recommendation_sessions','session_inputs',"
                                + "'session_recipes')"));
    }

    @Test
    public void compositeForeignKeysRejectCrossOwnerLinks() {
        insertRecipe("owner-a", "shared-recipe");
        insertIngredient("owner-b", "ingredient-1");

        ContentValues link = new ContentValues();
        link.put("owner_uid", "owner-a");
        link.put("recipe_id", "shared-recipe");
        link.put("ingredient_id", "ingredient-1");
        link.put("position", 1);
        link.put("quantity_text", "1");
        link.put("unit", "quả");
        link.put("availability", "AVAILABLE");

        assertThrows(
                SQLiteConstraintException.class,
                () -> database.insertOrThrow(PantryPalDatabaseContract.RECIPE_INGREDIENTS, null, link));
    }

    @Test
    public void deletingRecipeCascadesOnlyMatchingOwner() {
        insertRecipe("owner-a", "shared-recipe");
        insertRecipe("owner-b", "shared-recipe");
        insertStep("owner-a", "shared-recipe", 1);
        insertStep("owner-b", "shared-recipe", 1);

        database.delete(
                PantryPalDatabaseContract.RECIPE_SNAPSHOTS,
                "owner_uid=? AND recipe_id=?",
                new String[] {"owner-a", "shared-recipe"});

        assertEquals(0, countRows("recipe_steps", "owner-a"));
        assertEquals(1, countRows("recipe_steps", "owner-b"));
        assertEquals(1, countRows("recipe_snapshots", "owner-b"));
    }

    @Test
    public void failedTransactionRollsBackRecipeAndChildren() {
        database.beginTransaction();
        try {
            insertRecipe("owner-a", "rollback-recipe");
            insertStep("owner-a", "rollback-recipe", 1);
            ContentValues invalid = stepValues("owner-a", "rollback-recipe", 2);
            invalid.put("instruction", " ");
            assertThrows(
                    SQLiteConstraintException.class,
                    () -> database.insertOrThrow(PantryPalDatabaseContract.RECIPE_STEPS, null, invalid));
        } finally {
            database.endTransaction();
        }

        assertEquals(0, countRows("recipe_snapshots", "owner-a"));
        assertEquals(0, countRows("recipe_steps", "owner-a"));
    }

    @Test
    public void replayApiRequestIsUniqueWithinOwnerButNotAcrossOwners() {
        insertSession("owner-a", "session-1", "request-1");
        assertThrows(
                SQLiteConstraintException.class,
                () -> insertSession("owner-a", "session-replay", "request-1"));

        insertSession("owner-b", "session-1", "request-1");

        assertEquals(1, countRows("recommendation_sessions", "owner-a"));
        assertEquals(1, countRows("recommendation_sessions", "owner-b"));
    }

    @Test
    public void deletingSessionCascadesInputsAndLinksWithoutDeletingRecipe() {
        insertRecipe("owner-a", "recipe-1");
        insertSession("owner-a", "session-1", "request-1");
        insertSessionInput("owner-a", "session-1");
        insertSessionRecipe("owner-a", "session-1", "recipe-1");

        database.delete(
                PantryPalDatabaseContract.RECOMMENDATION_SESSIONS,
                "owner_uid=? AND session_id=?",
                new String[] {"owner-a", "session-1"});

        assertEquals(0, countRows("session_inputs", "owner-a"));
        assertEquals(0, countRows("session_recipes", "owner-a"));
        assertEquals(1, countRows("recipe_snapshots", "owner-a"));
    }

    private void insertRecipe(String ownerUid, String recipeId) {
        ContentValues values = new ContentValues();
        values.put("owner_uid", ownerUid);
        values.put("recipe_id", recipeId);
        values.put("title", "Canh cà chua");
        values.put("cook_time_minutes", 20);
        values.put("servings", 2);
        values.put("source_type", "DEMO_FIXTURE");
        values.put("generated_at", 1_700_000_000_000L);
        values.put("is_favorite", 0);
        values.putNull("saved_at");
        values.put("cached_at", 1_700_000_000_001L);
        database.insertOrThrow(PantryPalDatabaseContract.RECIPE_SNAPSHOTS, null, values);
    }

    private void insertIngredient(String ownerUid, String ingredientId) {
        ContentValues values = new ContentValues();
        values.put("owner_uid", ownerUid);
        values.put("ingredient_id", ingredientId);
        values.put("name_key", "cà chua");
        values.put("display_name", "Cà chua");
        database.insertOrThrow(PantryPalDatabaseContract.INGREDIENTS, null, values);
    }

    private void insertStep(String ownerUid, String recipeId, int number) {
        database.insertOrThrow(
                PantryPalDatabaseContract.RECIPE_STEPS,
                null,
                stepValues(ownerUid, recipeId, number));
    }

    private void insertSession(String ownerUid, String sessionId, String requestId) {
        ContentValues values = new ContentValues();
        values.put("owner_uid", ownerUid);
        values.put("session_id", sessionId);
        values.put("api_request_id", requestId);
        values.put("created_at", 1_700_000_000_000L);
        values.put("servings", 2);
        database.insertOrThrow(PantryPalDatabaseContract.RECOMMENDATION_SESSIONS, null, values);
    }

    private void insertSessionInput(String ownerUid, String sessionId) {
        ContentValues values = new ContentValues();
        values.put("owner_uid", ownerUid);
        values.put("session_id", sessionId);
        values.put("name_key", "cà chua");
        values.put("display_name", "Cà chua");
        values.put("position", 1);
        database.insertOrThrow(PantryPalDatabaseContract.SESSION_INPUTS, null, values);
    }

    private void insertSessionRecipe(String ownerUid, String sessionId, String recipeId) {
        ContentValues values = new ContentValues();
        values.put("owner_uid", ownerUid);
        values.put("session_id", sessionId);
        values.put("recipe_id", recipeId);
        values.put("position", 1);
        database.insertOrThrow(PantryPalDatabaseContract.SESSION_RECIPES, null, values);
    }

    private static ContentValues stepValues(String ownerUid, String recipeId, int number) {
        ContentValues values = new ContentValues();
        values.put("owner_uid", ownerUid);
        values.put("recipe_id", recipeId);
        values.put("step_number", number);
        values.put("instruction", "Nấu chín nguyên liệu");
        return values;
    }

    private int countRows(String table, String ownerUid) {
        try (Cursor cursor = database.query(
                table,
                new String[] {"count(*)"},
                "owner_uid=?",
                new String[] {ownerUid},
                null,
                null,
                null)) {
            cursor.moveToFirst();
            return cursor.getInt(0);
        }
    }

    private int scalar(String sql) {
        try (Cursor cursor = database.rawQuery(sql, null)) {
            cursor.moveToFirst();
            return cursor.getInt(0);
        }
    }
}
