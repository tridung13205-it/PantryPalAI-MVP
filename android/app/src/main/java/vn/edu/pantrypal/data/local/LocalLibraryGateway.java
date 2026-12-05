package vn.edu.pantrypal.data.local;

import java.util.Collection;
import java.util.List;

public interface LocalLibraryGateway {
    List<LocalLibraryRepository.HistoryItem> listHistory(String ownerUid, int limit, int offset);

    List<LocalLibraryRepository.RecipeSummary> searchFavorites(
            String ownerUid, String query, int limit, int offset);

    SuggestionHistory.Recipe getRecipe(String ownerUid, String recipeId);

    boolean setFavorite(String ownerUid, String recipeId, boolean favorite, long savedAt);

    boolean deleteSession(String ownerUid, String sessionId);

    List<LocalLibraryRepository.OfflineResult> recommend(
            String ownerUid, Collection<String> rawInputs);
}

