package vn.edu.pantrypal.ui.suggestion;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import java.util.Arrays;
import java.util.UUID;

import vn.edu.pantrypal.data.local.SuggestionHistory;
import vn.edu.pantrypal.data.remote.OnlineSuggestionRepository;
import vn.edu.pantrypal.data.remote.SuggestionContractMapper;
import vn.edu.pantrypal.data.remote.SuggestionGateway;
import vn.edu.pantrypal.data.remote.SuggestionModels;

public final class SuggestionFlowViewModel extends ViewModel {
    public enum Screen { HOME, CONFIRM, LOADING, RESULTS, DETAIL, EMPTY, ERROR }

    public record State(
            Screen screen,
            SuggestionModels.Request request,
            SuggestionHistory.Session session,
            OnlineSuggestionRepository.Failure failure,
            int selectedRecipe,
            boolean historySaved) {
        public static State home() {
            return new State(Screen.HOME, null, null, null, -1, false);
        }
    }

    private final SuggestionGateway repository;
    private final SuggestionContractMapper mapper;
    private final MutableLiveData<State> state = new MutableLiveData<>(State.home());
    private UUID idempotencyKey;
    private long generation;

    public SuggestionFlowViewModel(
            SuggestionGateway repository, SuggestionContractMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    public LiveData<State> state() {
        return state;
    }

    public void prepare(String rawIngredients, int servings) {
        if (rawIngredients == null || rawIngredients.trim().isEmpty()) {
            generation++;
            repository.cancel();
            idempotencyKey = null;
            OnlineSuggestionRepository.Failure failure =
                    new OnlineSuggestionRepository.Failure(
                            "EMPTY_INPUT",
                            "Hãy nhập ít nhất một nguyên liệu.",
                            null,
                            false,
                            null,
                            0,
                            false);
            state.setValue(new State(Screen.EMPTY, null, null, failure, -1, false));
            return;
        }
        SuggestionModels.Request request = mapper.request(
                Arrays.asList(rawIngredients.split("[,\\n]")), servings, 3);
        idempotencyKey = UUID.randomUUID();
        state.setValue(new State(Screen.CONFIRM, request, null, null, -1, false));
    }

    public void confirm() {
        State current = state.getValue();
        if (current == null || current.request() == null || idempotencyKey == null) {
            return;
        }
        execute(current.request(), idempotencyKey);
    }

    public void retry() {
        State current = state.getValue();
        if (current == null || current.request() == null || idempotencyKey == null) {
            return;
        }
        execute(current.request(), idempotencyKey);
    }

    private void execute(SuggestionModels.Request request, UUID key) {
        long requestGeneration = ++generation;
        state.setValue(new State(Screen.LOADING, request, null, null, -1, false));
        repository.suggest(request, key, new OnlineSuggestionRepository.ResultCallback() {
            @Override
            public void onSuccess(OnlineSuggestionRepository.Result result) {
                if (requestGeneration == generation) {
                    state.setValue(new State(
                            Screen.RESULTS, request, result.session(), null, -1,
                            result.historySaved()));
                }
            }

            @Override
            public void onError(OnlineSuggestionRepository.Failure failure) {
                if (requestGeneration == generation) {
                    state.setValue(new State(
                            Screen.ERROR, request, null, failure, -1, false));
                }
            }
        });
    }

    public void selectRecipe(int index) {
        State current = state.getValue();
        if (current == null || current.session() == null
                || index < 0 || index >= current.session().recipes().size()) {
            return;
        }
        state.setValue(new State(
                Screen.DETAIL, current.request(), current.session(), null, index,
                current.historySaved()));
    }

    public void showResults() {
        State current = state.getValue();
        if (current != null && current.session() != null) {
            state.setValue(new State(
                    Screen.RESULTS, current.request(), current.session(), null, -1,
                    current.historySaved()));
        }
    }

    public void backToHome() {
        generation++;
        repository.cancel();
        idempotencyKey = null;
        state.setValue(State.home());
    }

    public void clearAccount() {
        backToHome();
    }

    @Override
    protected void onCleared() {
        generation++;
        repository.close();
    }

    public static final class Factory implements ViewModelProvider.Factory {
        private final SuggestionGateway repository;
        private final SuggestionContractMapper mapper;

        public Factory(SuggestionGateway repository, SuggestionContractMapper mapper) {
            this.repository = repository;
            this.mapper = mapper;
        }

        @NonNull
        @Override
        @SuppressWarnings("unchecked")
        public <T extends ViewModel> T create(@NonNull Class<T> modelClass) {
            if (!modelClass.isAssignableFrom(SuggestionFlowViewModel.class)) {
                throw new IllegalArgumentException("Unknown ViewModel class");
            }
            return (T) new SuggestionFlowViewModel(repository, mapper);
        }
    }
}
