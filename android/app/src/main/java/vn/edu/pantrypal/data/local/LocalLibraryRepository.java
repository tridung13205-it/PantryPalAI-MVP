package vn.edu.pantrypal.data.local;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import vn.edu.pantrypal.recommendation.OfflineRecommendationEngine;

/** Owner-scoped reads and mutations for history, favorites and offline ranking. */
public final class LocalLibraryRepository implements LocalLibraryGateway {
    public record HistoryItem(
            String sessionId,
            long createdAt,
            int servings,
            List<String> inputs,
            List<RecipeSummary> recipes) {
        public HistoryItem {
            inputs = List.copyOf(inputs);
            recipes = List.copyOf(recipes);
        }
    }

    public record RecipeSummary(
            String recipeId,
            String title,
            Integer cookTimeMinutes,
            int servings,
            long generatedAt,
            boolean favorite) {}

    public record OfflineResult(
            OfflineRecommendationEngine.RecipeMatch match,
            SuggestionHistory.Recipe recipe) {}

    private final PantryPalDatabaseHelper databaseHelper;
    private final OfflineRecommendationEngine engine;

    public LocalLibraryRepository(PantryPalDatabaseHelper databaseHelper) {
        this(databaseHelper, new OfflineRecommendationEngine());
    }

    LocalLibraryRepository(
            PantryPalDatabaseHelper databaseHelper, OfflineRecommendationEngine engine) {
        this.databaseHelper = databaseHelper;
        this.engine = engine;
    }

    public List<HistoryItem> listHistory(String ownerUid, int limit, int offset) {
        requireOwner(ownerUid);
        requirePage(limit, offset);
        SQLiteDatabase database = databaseHelper.getReadableDatabase();
        Map<String, MutableHistory> grouped = new LinkedHashMap<>();
        String sql = "SELECT s.session_id,s.created_at,s.servings,"
                + "i.display_name,i.position,r.recipe_id,r.title,r.cook_time_minutes,"
                + "r.servings,r.generated_at,r.is_favorite,sr.position "
                + "FROM (SELECT * FROM recommendation_sessions WHERE owner_uid=? "
                + "ORDER BY created_at DESC,session_id DESC LIMIT ? OFFSET ?) s "
                + "LEFT JOIN session_inputs i ON i.owner_uid=s.owner_uid AND i.session_id=s.session_id "
                + "LEFT JOIN session_recipes sr ON sr.owner_uid=s.owner_uid AND sr.session_id=s.session_id "
                + "LEFT JOIN recipe_snapshots r ON r.owner_uid=sr.owner_uid AND r.recipe_id=sr.recipe_id "
                + "ORDER BY s.created_at DESC,s.session_id DESC,i.position,sr.position";
        try (Cursor cursor = database.rawQuery(
                sql, new String[] {ownerUid, Integer.toString(limit), Integer.toString(offset)})) {
            while (cursor.moveToNext()) {
                MutableHistory item = grouped.computeIfAbsent(
                        cursor.getString(0),
                        ignored -> new MutableHistory(
                                cursor.getString(0), cursor.getLong(1), cursor.getInt(2)));
                if (!cursor.isNull(3)) {
                    item.inputs.add(cursor.getString(3));
                }
                if (!cursor.isNull(5)) {
                    item.recipes.putIfAbsent(cursor.getString(5), new RecipeSummary(
                            cursor.getString(5), cursor.getString(6),
                            cursor.isNull(7) ? null : cursor.getInt(7), cursor.getInt(8),
                            cursor.getLong(9), cursor.getInt(10) == 1));
                }
            }
        }
        List<HistoryItem> results = new ArrayList<>();
        for (MutableHistory item : grouped.values()) {
            results.add(item.freeze());
        }
        return List.copyOf(results);
    }

    public List<RecipeSummary> searchFavorites(
            String ownerUid, String query, int limit, int offset) {
        requireOwner(ownerUid);
        requirePage(limit, offset);
        String escaped = escapeLike(query == null ? "" : query.trim());
        List<RecipeSummary> results = new ArrayList<>();
        try (Cursor cursor = databaseHelper.getReadableDatabase().rawQuery(
                "SELECT recipe_id,title,cook_time_minutes,servings,generated_at,is_favorite "
                        + "FROM recipe_snapshots WHERE owner_uid=? AND is_favorite=1 "
                        + "AND title LIKE ? ESCAPE '\\' "
                        + "ORDER BY saved_at DESC,recipe_id LIMIT ? OFFSET ?",
                new String[] {ownerUid, "%" + escaped + "%", Integer.toString(limit),
                        Integer.toString(offset)})) {
            while (cursor.moveToNext()) {
                results.add(summary(cursor));
            }
        }
        return List.copyOf(results);
    }

    public SuggestionHistory.Recipe getRecipe(String ownerUid, String recipeId) {
        requireOwner(ownerUid);
        if (recipeId == null || recipeId.isBlank()) {
            throw new IllegalArgumentException("recipeId must not be blank");
        }
        return loadRecipes(databaseHelper.getReadableDatabase(), ownerUid, recipeId)
                .get(recipeId);
    }

    public boolean setFavorite(
            String ownerUid, String recipeId, boolean favorite, long savedAt) {
        requireOwner(ownerUid);
        if (savedAt <= 0) {
            throw new IllegalArgumentException("savedAt must be positive");
        }
        ContentValues values = new ContentValues();
        values.put("is_favorite", favorite ? 1 : 0);
        if (favorite) {
            values.put("saved_at", savedAt);
        } else {
            values.putNull("saved_at");
        }
        return databaseHelper.getWritableDatabase().update(
                "recipe_snapshots", values, "owner_uid=? AND recipe_id=?",
                new String[] {ownerUid, recipeId}) == 1;
    }

    public boolean deleteSession(String ownerUid, String sessionId) {
        requireOwner(ownerUid);
        SQLiteDatabase database = databaseHelper.getWritableDatabase();
        database.beginTransaction();
        try {
            int deleted = database.delete(
                    "recommendation_sessions", "owner_uid=? AND session_id=?",
                    new String[] {ownerUid, sessionId});
            database.execSQL(
                    "DELETE FROM recipe_snapshots WHERE owner_uid=? AND is_favorite=0 "
                            + "AND NOT EXISTS (SELECT 1 FROM session_recipes sr "
                            + "WHERE sr.owner_uid=recipe_snapshots.owner_uid "
                            + "AND sr.recipe_id=recipe_snapshots.recipe_id)",
                    new Object[] {ownerUid});
            database.setTransactionSuccessful();
            return deleted == 1;
        } finally {
            database.endTransaction();
        }
    }

    /** Ranks already persisted snapshots only. This method performs no HTTP or history write. */
    public List<OfflineResult> recommend(String ownerUid, Collection<String> rawInputs) {
        requireOwner(ownerUid);
        Map<String, SuggestionHistory.Recipe> recipes = loadRecipes(
                databaseHelper.getReadableDatabase(), ownerUid, null);
        Map<String, Boolean> favoriteById = favoriteFlags(ownerUid);
        List<OfflineRecommendationEngine.Candidate> candidates = new ArrayList<>();
        for (SuggestionHistory.Recipe recipe : recipes.values()) {
            candidates.add(new OfflineRecommendationEngine.Candidate(
                    ownerUid, recipe.recipeId(), recipe.title(),
                    favoriteById.getOrDefault(recipe.recipeId(), false),
                    recipe.generatedAt(), recipe.ingredients().stream()
                            .map(SuggestionHistory.Ingredient::nameKey)
                            .collect(Collectors.toList()), recipe.steps()));
        }
        List<OfflineResult> results = new ArrayList<>();
        for (OfflineRecommendationEngine.RecipeMatch match
                : engine.recommend(ownerUid, rawInputs, candidates)) {
            results.add(new OfflineResult(match, recipes.get(match.recipeId())));
        }
        return List.copyOf(results);
    }

    private static Map<String, SuggestionHistory.Recipe> loadRecipes(
            SQLiteDatabase database, String ownerUid, String onlyRecipeId) {
        String recipeFilter = onlyRecipeId == null ? "" : " AND r.recipe_id=?";
        String[] args = onlyRecipeId == null
                ? new String[] {ownerUid} : new String[] {ownerUid, onlyRecipeId};
        Map<String, MutableRecipe> grouped = new LinkedHashMap<>();
        String sql = "SELECT r.recipe_id,r.title,r.cook_time_minutes,r.servings,r.source_type,"
                + "r.generated_at,i.ingredient_id,i.name_key,i.display_name,ri.quantity_text,"
                + "ri.unit,ri.availability,ri.position,st.step_number,st.instruction "
                + "FROM recipe_snapshots r "
                + "JOIN recipe_ingredients ri ON ri.owner_uid=r.owner_uid AND ri.recipe_id=r.recipe_id "
                + "JOIN ingredients i ON i.owner_uid=ri.owner_uid AND i.ingredient_id=ri.ingredient_id "
                + "JOIN recipe_steps st ON st.owner_uid=r.owner_uid AND st.recipe_id=r.recipe_id "
                + "WHERE r.owner_uid=?" + recipeFilter
                + " ORDER BY r.generated_at DESC,r.recipe_id,ri.position,st.step_number";
        try (Cursor cursor = database.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                MutableRecipe recipe = grouped.computeIfAbsent(cursor.getString(0), ignored ->
                        new MutableRecipe(cursor.getString(0), cursor.getString(1),
                                cursor.isNull(2) ? null : cursor.getInt(2), cursor.getInt(3),
                                cursor.getString(4), cursor.getLong(5)));
                recipe.ingredients.putIfAbsent(cursor.getString(6), new SuggestionHistory.Ingredient(
                        cursor.getString(6), cursor.getString(7), cursor.getString(8),
                        cursor.getString(9), cursor.getString(10), cursor.getString(11)));
                recipe.steps.putIfAbsent(cursor.getInt(13), cursor.getString(14));
            }
        }
        Map<String, SuggestionHistory.Recipe> results = new LinkedHashMap<>();
        for (MutableRecipe recipe : grouped.values()) {
            results.put(recipe.recipeId, recipe.freeze());
        }
        return results;
    }

    private Map<String, Boolean> favoriteFlags(String ownerUid) {
        Map<String, Boolean> flags = new LinkedHashMap<>();
        try (Cursor cursor = databaseHelper.getReadableDatabase().query(
                "recipe_snapshots", new String[] {"recipe_id", "is_favorite"},
                "owner_uid=?", new String[] {ownerUid}, null, null, null)) {
            while (cursor.moveToNext()) {
                flags.put(cursor.getString(0), cursor.getInt(1) == 1);
            }
        }
        return flags;
    }

    static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static RecipeSummary summary(Cursor cursor) {
        return new RecipeSummary(
                cursor.getString(0), cursor.getString(1),
                cursor.isNull(2) ? null : cursor.getInt(2), cursor.getInt(3),
                cursor.getLong(4), cursor.getInt(5) == 1);
    }

    private static void requireOwner(String ownerUid) {
        if (ownerUid == null || ownerUid.isBlank()) {
            throw new IllegalArgumentException("ownerUid must not be blank");
        }
    }

    private static void requirePage(int limit, int offset) {
        if (limit < 1 || limit > 50 || offset < 0) {
            throw new IllegalArgumentException("invalid pagination");
        }
    }

    private static final class MutableHistory {
        private final String sessionId;
        private final long createdAt;
        private final int servings;
        private final LinkedHashSet<String> inputs = new LinkedHashSet<>();
        private final Map<String, RecipeSummary> recipes = new LinkedHashMap<>();

        private MutableHistory(String sessionId, long createdAt, int servings) {
            this.sessionId = sessionId;
            this.createdAt = createdAt;
            this.servings = servings;
        }

        private HistoryItem freeze() {
            return new HistoryItem(sessionId, createdAt, servings,
                    List.copyOf(inputs), List.copyOf(recipes.values()));
        }
    }

    private static final class MutableRecipe {
        private final String recipeId;
        private final String title;
        private final Integer cookTime;
        private final int servings;
        private final String sourceType;
        private final long generatedAt;
        private final Map<String, SuggestionHistory.Ingredient> ingredients =
                new LinkedHashMap<>();
        private final Map<Integer, String> steps = new LinkedHashMap<>();

        private MutableRecipe(
                String recipeId, String title, Integer cookTime, int servings,
                String sourceType, long generatedAt) {
            this.recipeId = recipeId;
            this.title = title;
            this.cookTime = cookTime;
            this.servings = servings;
            this.sourceType = sourceType;
            this.generatedAt = generatedAt;
        }

        private SuggestionHistory.Recipe freeze() {
            return new SuggestionHistory.Recipe(
                    recipeId, title, cookTime, servings, sourceType, generatedAt,
                    List.copyOf(ingredients.values()), List.copyOf(steps.values()));
        }
    }
}

