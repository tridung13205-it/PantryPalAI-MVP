package vn.edu.pantrypal.ui.library;

import static org.junit.Assert.assertEquals;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;

import org.junit.Rule;
import org.junit.Test;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import vn.edu.pantrypal.data.local.LocalLibraryGateway;
import vn.edu.pantrypal.data.local.LocalLibraryRepository;
import vn.edu.pantrypal.data.local.SuggestionHistory;
import vn.edu.pantrypal.recommendation.OfflineRecommendationEngine;

public final class LocalLibraryViewModelTest {
    @Rule public final InstantTaskExecutorRule instantTaskExecutorRule =
            new InstantTaskExecutorRule();

    @Test
    public void ownerSwitchClearsVisibleDataAndUsesNewOwner() {
        FakeGateway gateway = new FakeGateway();
        LocalLibraryViewModel viewModel = new LocalLibraryViewModel(gateway, Runnable::run);

        viewModel.bindOwner("owner-a");
        viewModel.loadHistory();
        assertEquals(LocalLibraryViewModel.Screen.HISTORY,
                viewModel.state().getValue().screen());

        viewModel.bindOwner("owner-b");
        assertEquals(LocalLibraryViewModel.Screen.HIDDEN,
                viewModel.state().getValue().screen());
        viewModel.loadHistory();

        assertEquals("owner-b", gateway.lastOwner);
    }

    @Test
    public void noOfflineMatchUsesEmptyState() {
        FakeGateway gateway = new FakeGateway();
        LocalLibraryViewModel viewModel = new LocalLibraryViewModel(gateway, Runnable::run);
        viewModel.bindOwner("owner-a");

        viewModel.recommend("không liên quan");

        assertEquals(LocalLibraryViewModel.Screen.EMPTY,
                viewModel.state().getValue().screen());
    }

    @Test
    public void offlineDetailPreservesLocalProvenanceAndCurrentMatch() {
        FakeGateway gateway = new FakeGateway();
        LocalLibraryViewModel viewModel = new LocalLibraryViewModel(gateway, Runnable::run);
        LocalLibraryRepository.OfflineResult result = offlineResult();
        viewModel.bindOwner("owner-a");

        viewModel.showOfflineResult(result);

        LocalLibraryViewModel.State state = viewModel.state().getValue();
        assertEquals(LocalLibraryViewModel.Screen.DETAIL, state.screen());
        assertEquals("LOCAL_HISTORY", state.message());
        assertEquals(List.of("trứng"), state.offlineDetail().match().matchedNames());
        assertEquals(List.of("dầu ăn"), state.offlineDetail().match().missingNames());
    }

    private static LocalLibraryRepository.OfflineResult offlineResult() {
        SuggestionHistory.Ingredient ingredient = new SuggestionHistory.Ingredient(
                UUID.randomUUID().toString(), "trứng", "Trứng", "2", "quả", "AVAILABLE");
        SuggestionHistory.Recipe recipe = new SuggestionHistory.Recipe(
                UUID.randomUUID().toString(), "Trứng hấp", 10, 2,
                "AI_GENERATED", 2_000_000_000_000L,
                List.of(ingredient), List.of("Hấp chín"));
        OfflineRecommendationEngine.RecipeMatch match =
                new OfflineRecommendationEngine.RecipeMatch(
                        recipe.recipeId(), recipe.title(), List.of("trứng"),
                        List.of("dầu ăn"), 0.7, "LOCAL_HISTORY");
        return new LocalLibraryRepository.OfflineResult(match, recipe);
    }

    private static final class FakeGateway implements LocalLibraryGateway {
        private String lastOwner;

        @Override
        public List<LocalLibraryRepository.HistoryItem> listHistory(
                String ownerUid, int limit, int offset) {
            lastOwner = ownerUid;
            return List.of(new LocalLibraryRepository.HistoryItem(
                    "session", 1, 2, List.of("Trứng"), List.of()));
        }

        @Override
        public List<LocalLibraryRepository.RecipeSummary> searchFavorites(
                String ownerUid, String query, int limit, int offset) {
            return List.of();
        }

        @Override
        public SuggestionHistory.Recipe getRecipe(String ownerUid, String recipeId) {
            return null;
        }

        @Override
        public boolean setFavorite(
                String ownerUid, String recipeId, boolean favorite, long savedAt) {
            return false;
        }

        @Override
        public boolean deleteSession(String ownerUid, String sessionId) {
            return false;
        }

        @Override
        public List<LocalLibraryRepository.OfflineResult> recommend(
                String ownerUid, Collection<String> rawInputs) {
            return List.of();
        }
    }
}

