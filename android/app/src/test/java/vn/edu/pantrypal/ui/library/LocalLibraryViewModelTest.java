package vn.edu.pantrypal.ui.library;

import static org.junit.Assert.assertEquals;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;

import org.junit.Rule;
import org.junit.Test;

import java.util.Collection;
import java.util.List;

import vn.edu.pantrypal.data.local.LocalLibraryGateway;
import vn.edu.pantrypal.data.local.LocalLibraryRepository;
import vn.edu.pantrypal.data.local.SuggestionHistory;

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
