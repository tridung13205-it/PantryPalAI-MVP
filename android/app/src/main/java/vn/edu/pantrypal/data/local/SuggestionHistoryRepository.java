package vn.edu.pantrypal.data.local;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.concurrent.TimeUnit;

/** Serializes complete online suggestion sessions into SQLite transactions. */
public final class SuggestionHistoryRepository {
    private static final int DEFAULT_MAX_SESSIONS = 100;
    private static final long DEFAULT_RETENTION_MILLIS = TimeUnit.DAYS.toMillis(90);

    private final PantryPalDatabaseHelper databaseHelper;
    private final int maxSessions;
    private final long retentionMillis;

    public SuggestionHistoryRepository(PantryPalDatabaseHelper databaseHelper) {
        this(databaseHelper, DEFAULT_MAX_SESSIONS, DEFAULT_RETENTION_MILLIS);
    }

    SuggestionHistoryRepository(
            PantryPalDatabaseHelper databaseHelper, int maxSessions, long retentionMillis) {
        this.databaseHelper = databaseHelper;
        if (maxSessions < 1 || retentionMillis < 1) {
            throw new IllegalArgumentException("retention limits must be positive");
        }
        this.maxSessions = maxSessions;
        this.retentionMillis = retentionMillis;
    }

    /** Returns false when the same API request was already persisted for this owner. */
    public synchronized boolean save(
            String ownerUid, SuggestionHistory.Session session, long cachedAt) {
        requireOwner(ownerUid);
        if (cachedAt <= 0) {
            throw new IllegalArgumentException("cachedAt must be positive");
        }

        SQLiteDatabase database = databaseHelper.getWritableDatabase();
        database.beginTransaction();
        try {
            if (sessionExists(database, ownerUid, session.apiRequestId())) {
                database.setTransactionSuccessful();
                return false;
            }

            for (SuggestionHistory.Recipe recipe : session.recipes()) {
                if (!recipeExists(database, ownerUid, recipe.recipeId())) {
                    insertRecipe(database, ownerUid, recipe, cachedAt);
                }
            }
            insertSession(database, ownerUid, session);
            prune(database, ownerUid, cachedAt);
            database.setTransactionSuccessful();
            return true;
        } finally {
            database.endTransaction();
        }
    }

    private static void insertRecipe(
            SQLiteDatabase database,
            String ownerUid,
            SuggestionHistory.Recipe recipe,
            long cachedAt) {
        ContentValues snapshot = new ContentValues();
        snapshot.put("owner_uid", ownerUid);
        snapshot.put("recipe_id", recipe.recipeId());
        snapshot.put("title", recipe.title());
        if (recipe.cookTimeMinutes() == null) {
            snapshot.putNull("cook_time_minutes");
        } else {
            snapshot.put("cook_time_minutes", recipe.cookTimeMinutes());
        }
        snapshot.put("servings", recipe.servings());
        snapshot.put("source_type", recipe.sourceType());
        snapshot.put("generated_at", recipe.generatedAt());
        snapshot.put("is_favorite", 0);
        snapshot.putNull("saved_at");
        snapshot.put("cached_at", cachedAt);
        database.insertOrThrow("recipe_snapshots", null, snapshot);

        for (int index = 0; index < recipe.ingredients().size(); index++) {
            SuggestionHistory.Ingredient ingredient = recipe.ingredients().get(index);
            String ingredientId = findIngredientId(database, ownerUid, ingredient.nameKey());
            if (ingredientId == null) {
                ingredientId = ingredient.ingredientId();
                ContentValues ingredientRow = new ContentValues();
                ingredientRow.put("owner_uid", ownerUid);
                ingredientRow.put("ingredient_id", ingredientId);
                ingredientRow.put("name_key", ingredient.nameKey());
                ingredientRow.put("display_name", ingredient.displayName());
                database.insertOrThrow("ingredients", null, ingredientRow);
            }

            ContentValues link = new ContentValues();
            link.put("owner_uid", ownerUid);
            link.put("recipe_id", recipe.recipeId());
            link.put("ingredient_id", ingredientId);
            link.put("position", index + 1);
            link.put("quantity_text", ingredient.quantityText());
            link.put("unit", ingredient.unit());
            link.put("availability", ingredient.availability());
            database.insertOrThrow("recipe_ingredients", null, link);
        }

        for (int index = 0; index < recipe.steps().size(); index++) {
            ContentValues step = new ContentValues();
            step.put("owner_uid", ownerUid);
            step.put("recipe_id", recipe.recipeId());
            step.put("step_number", index + 1);
            step.put("instruction", recipe.steps().get(index));
            database.insertOrThrow("recipe_steps", null, step);
        }
    }

    private static void insertSession(
            SQLiteDatabase database, String ownerUid, SuggestionHistory.Session session) {
        ContentValues sessionRow = new ContentValues();
        sessionRow.put("owner_uid", ownerUid);
        sessionRow.put("session_id", session.sessionId());
        sessionRow.put("api_request_id", session.apiRequestId());
        sessionRow.put("created_at", session.createdAt());
        sessionRow.put("servings", session.servings());
        database.insertOrThrow("recommendation_sessions", null, sessionRow);

        for (int index = 0; index < session.inputs().size(); index++) {
            SuggestionHistory.Input input = session.inputs().get(index);
            ContentValues inputRow = new ContentValues();
            inputRow.put("owner_uid", ownerUid);
            inputRow.put("session_id", session.sessionId());
            inputRow.put("name_key", input.nameKey());
            inputRow.put("display_name", input.displayName());
            inputRow.put("position", index + 1);
            database.insertOrThrow("session_inputs", null, inputRow);
        }

        for (int index = 0; index < session.recipes().size(); index++) {
            ContentValues link = new ContentValues();
            link.put("owner_uid", ownerUid);
            link.put("session_id", session.sessionId());
            link.put("recipe_id", session.recipes().get(index).recipeId());
            link.put("position", index + 1);
            database.insertOrThrow("session_recipes", null, link);
        }
    }

    private void prune(SQLiteDatabase database, String ownerUid, long now) {
        long cutoff = now - retentionMillis;
        database.execSQL(
                "DELETE FROM recommendation_sessions WHERE owner_uid=? AND "
                        + "(created_at < ? OR session_id NOT IN ("
                        + "SELECT session_id FROM recommendation_sessions WHERE owner_uid=? "
                        + "ORDER BY created_at DESC, session_id DESC LIMIT ?))",
                new Object[] {ownerUid, cutoff, ownerUid, maxSessions});
        database.execSQL(
                "DELETE FROM recipe_snapshots WHERE owner_uid=? AND is_favorite=0 AND NOT EXISTS ("
                        + "SELECT 1 FROM session_recipes sr WHERE sr.owner_uid=recipe_snapshots.owner_uid "
                        + "AND sr.recipe_id=recipe_snapshots.recipe_id)",
                new Object[] {ownerUid});
    }

    private static boolean sessionExists(
            SQLiteDatabase database, String ownerUid, String apiRequestId) {
        try (Cursor cursor = database.query(
                "recommendation_sessions",
                new String[] {"session_id"},
                "owner_uid=? AND api_request_id=?",
                new String[] {ownerUid, apiRequestId},
                null,
                null,
                null,
                "1")) {
            return cursor.moveToFirst();
        }
    }

    private static boolean recipeExists(
            SQLiteDatabase database, String ownerUid, String recipeId) {
        try (Cursor cursor = database.query(
                "recipe_snapshots",
                new String[] {"recipe_id"},
                "owner_uid=? AND recipe_id=?",
                new String[] {ownerUid, recipeId},
                null,
                null,
                null,
                "1")) {
            return cursor.moveToFirst();
        }
    }

    private static String findIngredientId(
            SQLiteDatabase database, String ownerUid, String nameKey) {
        try (Cursor cursor = database.query(
                "ingredients",
                new String[] {"ingredient_id"},
                "owner_uid=? AND name_key=?",
                new String[] {ownerUid, nameKey},
                null,
                null,
                null,
                "1")) {
            return cursor.moveToFirst() ? cursor.getString(0) : null;
        }
    }

    private static void requireOwner(String ownerUid) {
        if (ownerUid == null || ownerUid.isBlank()) {
            throw new IllegalArgumentException("ownerUid must not be blank");
        }
    }
}
