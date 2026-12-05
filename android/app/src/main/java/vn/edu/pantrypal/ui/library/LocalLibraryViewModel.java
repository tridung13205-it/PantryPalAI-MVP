package vn.edu.pantrypal.ui.library;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import vn.edu.pantrypal.data.local.LocalLibraryGateway;
import vn.edu.pantrypal.data.local.LocalLibraryRepository;
import vn.edu.pantrypal.data.local.SuggestionHistory;

public final class LocalLibraryViewModel extends ViewModel {
    public enum Screen { HIDDEN, LOADING, HISTORY, FAVORITES, OFFLINE, DETAIL, EMPTY, ERROR }

    public record State(
            Screen screen,
            List<LocalLibraryRepository.HistoryItem> history,
            List<LocalLibraryRepository.RecipeSummary> favorites,
            List<LocalLibraryRepository.OfflineResult> offline,
            SuggestionHistory.Recipe detail,
            LocalLibraryRepository.OfflineResult offlineDetail,
            String message) {
        public State {
            history = List.copyOf(history);
            favorites = List.copyOf(favorites);
            offline = List.copyOf(offline);
        }

        static State hidden() {
            return new State(
                    Screen.HIDDEN, List.of(), List.of(), List.of(), null, null, "");
        }
    }

    private final LocalLibraryGateway repository;
    private final Executor executor;
    private final MutableLiveData<State> state = new MutableLiveData<>(State.hidden());
    private String ownerUid;
    private long generation;

    public LocalLibraryViewModel(LocalLibraryGateway repository) {
        this(repository, Executors.newSingleThreadExecutor());
    }

    LocalLibraryViewModel(LocalLibraryGateway repository, Executor executor) {
        this.repository = repository;
        this.executor = executor;
    }

    public LiveData<State> state() {
        return state;
    }

    public void bindOwner(String uid) {
        if (uid == null || uid.isBlank() || !uid.equals(ownerUid)) {
            ownerUid = uid;
            generation++;
            state.setValue(State.hidden());
        }
    }

    public void loadHistory() {
        run(Screen.HISTORY, () -> new State(
                Screen.HISTORY, repository.listHistory(requireOwner(), 50, 0),
                List.of(), List.of(), null, null, ""));
    }

    public void loadFavorites(String query) {
        run(Screen.FAVORITES, () -> new State(
                Screen.FAVORITES, List.of(),
                repository.searchFavorites(requireOwner(), query, 50, 0),
                List.of(), null, null, ""));
    }

    public void recommend(String rawInputs) {
        List<String> inputs = Arrays.asList(rawInputs.split("[,\\n]"));
        run(Screen.OFFLINE, () -> new State(
                Screen.OFFLINE, List.of(), List.of(),
                repository.recommend(requireOwner(), inputs), null, null, "LOCAL_HISTORY"));
    }

    public void showRecipe(String recipeId) {
        run(Screen.DETAIL, () -> {
            SuggestionHistory.Recipe recipe = repository.getRecipe(requireOwner(), recipeId);
            if (recipe == null) {
                throw new IllegalArgumentException("recipe not found");
            }
            return new State(
                    Screen.DETAIL, List.of(), List.of(), List.of(), recipe, null, "");
        });
    }

    public void showOfflineResult(LocalLibraryRepository.OfflineResult result) {
        if (result == null) {
            return;
        }
        generation++;
        state.setValue(new State(
                Screen.DETAIL, List.of(), List.of(), List.of(),
                result.recipe(), result, "LOCAL_HISTORY"));
    }

    public void deleteSession(String sessionId) {
        String owner = requireOwner();
        long operation = ++generation;
        state.setValue(loading());
        executor.execute(() -> {
            try {
                repository.deleteSession(owner, sessionId);
                State next = new State(
                        Screen.HISTORY, repository.listHistory(owner, 50, 0),
                        List.of(), List.of(), null, null, "");
                publish(operation, next);
            } catch (RuntimeException error) {
                publish(operation, failure());
            }
        });
    }

    public void setFavorite(String recipeId, boolean favorite) {
        String owner = requireOwner();
        long operation = ++generation;
        state.setValue(loading());
        executor.execute(() -> {
            try {
                if (!repository.setFavorite(owner, recipeId, favorite,
                        System.currentTimeMillis())) {
                    throw new IllegalStateException("recipe not saved locally");
                }
                State next = new State(
                        Screen.FAVORITES, List.of(),
                        repository.searchFavorites(owner, "", 50, 0),
                        List.of(), null, null, "");
                publish(operation, next);
            } catch (RuntimeException error) {
                publish(operation, failure());
            }
        });
    }

    public void hide() {
        generation++;
        state.setValue(State.hidden());
    }

    private void run(Screen target, StateLoader loader) {
        requireOwner();
        long operation = ++generation;
        state.setValue(loading());
        executor.execute(() -> {
            try {
                State result = loader.load();
                boolean empty = switch (target) {
                    case HISTORY -> result.history().isEmpty();
                    case FAVORITES -> result.favorites().isEmpty();
                    case OFFLINE -> result.offline().isEmpty();
                    default -> false;
                };
                publish(operation, empty
                        ? new State(Screen.EMPTY, List.of(), List.of(), List.of(), null, null,
                                target == Screen.OFFLINE
                                        ? "Chưa có món phù hợp trong lịch sử."
                                        : "Chưa có dữ liệu trên máy.")
                        : result);
            } catch (RuntimeException error) {
                publish(operation, failure());
            }
        });
    }

    private void publish(long operation, State next) {
        if (operation == generation) {
            state.postValue(next);
        }
    }

    private String requireOwner() {
        if (ownerUid == null || ownerUid.isBlank()) {
            throw new IllegalStateException("owner not bound");
        }
        return ownerUid;
    }

    private static State loading() {
        return new State(
                Screen.LOADING, List.of(), List.of(), List.of(), null, null, "");
    }

    private static State failure() {
        return new State(Screen.ERROR, List.of(), List.of(), List.of(), null, null,
                "Không đọc được dữ liệu trên máy.");
    }

    @Override
    protected void onCleared() {
        if (executor instanceof ExecutorService service) {
            service.shutdownNow();
        }
    }

    @FunctionalInterface
    private interface StateLoader {
        State load();
    }

    public static final class Factory implements ViewModelProvider.Factory {
        private final LocalLibraryGateway repository;

        public Factory(LocalLibraryGateway repository) {
            this.repository = repository;
        }

        @NonNull
        @Override
        @SuppressWarnings("unchecked")
        public <T extends ViewModel> T create(@NonNull Class<T> modelClass) {
            if (!modelClass.isAssignableFrom(LocalLibraryViewModel.class)) {
                throw new IllegalArgumentException("Unknown ViewModel class");
            }
            return (T) new LocalLibraryViewModel(repository);
        }
    }
}

