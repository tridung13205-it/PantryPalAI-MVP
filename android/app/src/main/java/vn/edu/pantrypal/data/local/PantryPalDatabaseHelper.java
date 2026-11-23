package vn.edu.pantrypal.data.local;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/** Owns the versioned, account-scoped local database. */
public final class PantryPalDatabaseHelper extends SQLiteOpenHelper {
    private static final String[] VERSION_1_SCHEMA = {
        "CREATE TABLE recipe_snapshots ("
                + "owner_uid TEXT NOT NULL CHECK(length(owner_uid) > 0),"
                + "recipe_id TEXT NOT NULL,"
                + "title TEXT NOT NULL CHECK(length(trim(title)) BETWEEN 1 AND 120),"
                + "cook_time_minutes INTEGER CHECK(cook_time_minutes BETWEEN 1 AND 1440),"
                + "servings INTEGER NOT NULL CHECK(servings BETWEEN 1 AND 6),"
                + "source_type TEXT NOT NULL CHECK(source_type IN ('AI_GENERATED','DEMO_FIXTURE')),"
                + "generated_at INTEGER NOT NULL CHECK(generated_at > 0),"
                + "is_favorite INTEGER NOT NULL DEFAULT 0 CHECK(is_favorite IN (0,1)),"
                + "saved_at INTEGER CHECK(saved_at > 0),"
                + "cached_at INTEGER NOT NULL CHECK(cached_at > 0),"
                + "last_viewed_at INTEGER,"
                + "PRIMARY KEY(owner_uid,recipe_id),"
                + "CHECK((is_favorite=0 AND saved_at IS NULL) OR (is_favorite=1 AND saved_at IS NOT NULL))"
                + ")",
        "CREATE TABLE ingredients ("
                + "owner_uid TEXT NOT NULL,"
                + "ingredient_id TEXT NOT NULL,"
                + "name_key TEXT NOT NULL CHECK(length(trim(name_key)) BETWEEN 1 AND 80),"
                + "display_name TEXT NOT NULL CHECK(length(trim(display_name)) BETWEEN 1 AND 80),"
                + "PRIMARY KEY(owner_uid,ingredient_id),"
                + "UNIQUE(owner_uid,name_key)"
                + ")",
        "CREATE TABLE recipe_ingredients ("
                + "owner_uid TEXT NOT NULL,"
                + "recipe_id TEXT NOT NULL,"
                + "ingredient_id TEXT NOT NULL,"
                + "position INTEGER NOT NULL CHECK(position BETWEEN 1 AND 30),"
                + "quantity_text TEXT NOT NULL CHECK(length(quantity_text) <= 80),"
                + "unit TEXT NOT NULL CHECK(length(unit) <= 30),"
                + "availability TEXT NOT NULL CHECK(availability IN ('AVAILABLE','MISSING','UNKNOWN')),"
                + "PRIMARY KEY(owner_uid,recipe_id,ingredient_id),"
                + "UNIQUE(owner_uid,recipe_id,position),"
                + "FOREIGN KEY(owner_uid,recipe_id) REFERENCES recipe_snapshots(owner_uid,recipe_id) ON DELETE CASCADE,"
                + "FOREIGN KEY(owner_uid,ingredient_id) REFERENCES ingredients(owner_uid,ingredient_id)"
                + ")",
        "CREATE TABLE recipe_steps ("
                + "owner_uid TEXT NOT NULL,"
                + "recipe_id TEXT NOT NULL,"
                + "step_number INTEGER NOT NULL CHECK(step_number BETWEEN 1 AND 15),"
                + "instruction TEXT NOT NULL CHECK(length(trim(instruction)) BETWEEN 1 AND 500),"
                + "PRIMARY KEY(owner_uid,recipe_id,step_number),"
                + "FOREIGN KEY(owner_uid,recipe_id) REFERENCES recipe_snapshots(owner_uid,recipe_id) ON DELETE CASCADE"
                + ")",
        "CREATE TABLE recommendation_sessions ("
                + "owner_uid TEXT NOT NULL,"
                + "session_id TEXT NOT NULL,"
                + "api_request_id TEXT NOT NULL,"
                + "created_at INTEGER NOT NULL CHECK(created_at > 0),"
                + "servings INTEGER NOT NULL CHECK(servings BETWEEN 1 AND 6),"
                + "PRIMARY KEY(owner_uid,session_id),"
                + "UNIQUE(owner_uid,api_request_id)"
                + ")",
        "CREATE TABLE session_inputs ("
                + "owner_uid TEXT NOT NULL,"
                + "session_id TEXT NOT NULL,"
                + "name_key TEXT NOT NULL CHECK(length(trim(name_key)) BETWEEN 1 AND 80),"
                + "display_name TEXT NOT NULL CHECK(length(trim(display_name)) BETWEEN 1 AND 80),"
                + "position INTEGER NOT NULL CHECK(position BETWEEN 1 AND 20),"
                + "PRIMARY KEY(owner_uid,session_id,name_key),"
                + "UNIQUE(owner_uid,session_id,position),"
                + "FOREIGN KEY(owner_uid,session_id) REFERENCES recommendation_sessions(owner_uid,session_id) ON DELETE CASCADE"
                + ")",
        "CREATE TABLE session_recipes ("
                + "owner_uid TEXT NOT NULL,"
                + "session_id TEXT NOT NULL,"
                + "recipe_id TEXT NOT NULL,"
                + "position INTEGER NOT NULL CHECK(position BETWEEN 1 AND 3),"
                + "PRIMARY KEY(owner_uid,session_id,recipe_id),"
                + "UNIQUE(owner_uid,session_id,position),"
                + "FOREIGN KEY(owner_uid,session_id) REFERENCES recommendation_sessions(owner_uid,session_id) ON DELETE CASCADE,"
                + "FOREIGN KEY(owner_uid,recipe_id) REFERENCES recipe_snapshots(owner_uid,recipe_id) ON DELETE CASCADE"
                + ")",
        "CREATE INDEX idx_favorites_owner_saved ON recipe_snapshots(owner_uid,saved_at DESC,recipe_id)",
        "CREATE INDEX idx_links_owner_ingredient ON recipe_ingredients(owner_uid,ingredient_id)",
        "CREATE INDEX idx_sessions_owner_created ON recommendation_sessions(owner_uid,created_at DESC,session_id)",
        "CREATE INDEX idx_session_recipes_owner_recipe ON session_recipes(owner_uid,recipe_id)"
    };

    public PantryPalDatabaseHelper(Context context) {
        super(context.getApplicationContext(), PantryPalDatabaseContract.DATABASE_NAME, null,
                PantryPalDatabaseContract.DATABASE_VERSION);
    }

    @Override
    public void onConfigure(SQLiteDatabase database) {
        super.onConfigure(database);
        database.setForeignKeyConstraintsEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase database) {
        for (String statement : VERSION_1_SCHEMA) {
            database.execSQL(statement);
        }
    }

    @Override
    public void onUpgrade(SQLiteDatabase database, int oldVersion, int newVersion) {
        if (oldVersion >= newVersion) {
            return;
        }
        throw new IllegalStateException(
                "Missing sequential SQLite migration from " + oldVersion + " to " + newVersion);
    }

    @Override
    public void onDowngrade(SQLiteDatabase database, int oldVersion, int newVersion) {
        throw new IllegalStateException(
                "SQLite downgrade is not supported from " + oldVersion + " to " + newVersion);
    }
}
