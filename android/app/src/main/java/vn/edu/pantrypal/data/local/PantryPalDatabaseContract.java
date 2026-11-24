package vn.edu.pantrypal.data.local;

/** Names shared by the SQLite helper and local data sources. */
public final class PantryPalDatabaseContract {
    public static final String DATABASE_NAME = "pantrypal_mvp.db";
    public static final int DATABASE_VERSION = 1;

    public static final String RECIPE_SNAPSHOTS = "recipe_snapshots";
    public static final String INGREDIENTS = "ingredients";
    public static final String RECIPE_INGREDIENTS = "recipe_ingredients";
    public static final String RECIPE_STEPS = "recipe_steps";
    public static final String RECOMMENDATION_SESSIONS = "recommendation_sessions";
    public static final String SESSION_INPUTS = "session_inputs";
    public static final String SESSION_RECIPES = "session_recipes";

    private PantryPalDatabaseContract() {}
}
