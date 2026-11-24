package vn.edu.pantrypal.ui.suggestion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;
import org.junit.Rule;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import vn.edu.pantrypal.data.local.SuggestionHistory;
import vn.edu.pantrypal.data.remote.OnlineSuggestionRepository;
import vn.edu.pantrypal.data.remote.SuggestionContractMapper;
import vn.edu.pantrypal.data.remote.SuggestionGateway;
import vn.edu.pantrypal.data.remote.SuggestionModels;

public final class SuggestionFlowViewModelTest {
    @Rule public final InstantTaskExecutorRule instantTaskExecutorRule =
            new InstantTaskExecutorRule();

    @Test
    public void retryKeepsKeyAndNewPreparationCreatesNewKey() {
        FakeGateway gateway = new FakeGateway();
        SuggestionFlowViewModel viewModel = new SuggestionFlowViewModel(
                gateway, new SuggestionContractMapper());

        viewModel.prepare("Trứng, cà chua", 2);
        viewModel.confirm();
        UUID first = gateway.keys.get(0);
        gateway.failLast();
        viewModel.retry();

        assertEquals(first, gateway.keys.get(1));

        viewModel.prepare("Trứng, cà chua", 2);
        viewModel.confirm();
        assertNotEquals(first, gateway.keys.get(2));
    }

    @Test
    public void accountClearIgnoresStaleNetworkCallback() {
        FakeGateway gateway = new FakeGateway();
        SuggestionFlowViewModel viewModel = new SuggestionFlowViewModel(
                gateway, new SuggestionContractMapper());
        viewModel.prepare("Trứng", 2);
        viewModel.confirm();

        viewModel.clearAccount();
        gateway.succeedLast();

        assertEquals(SuggestionFlowViewModel.Screen.HOME,
                viewModel.state().getValue().screen());
        assertEquals(1, gateway.cancelCount);
    }

    @Test
    public void emptyResultUsesExplicitEmptyState() {
        FakeGateway gateway = new FakeGateway();
        SuggestionFlowViewModel viewModel = new SuggestionFlowViewModel(
                gateway, new SuggestionContractMapper());
        viewModel.prepare("Trứng", 2);
        viewModel.confirm();

        gateway.callback.onError(new OnlineSuggestionRepository.Failure(
                "EMPTY_RESULT", "empty", "request-id", false, null, 200, false));

        assertEquals(SuggestionFlowViewModel.Screen.EMPTY,
                viewModel.state().getValue().screen());
    }

    private static final class FakeGateway implements SuggestionGateway {
        private final List<UUID> keys = new ArrayList<>();
        private OnlineSuggestionRepository.ResultCallback callback;
        private int cancelCount;

        @Override
        public void suggest(
                SuggestionModels.Request request,
                UUID idempotencyKey,
                OnlineSuggestionRepository.ResultCallback callback) {
            keys.add(idempotencyKey);
            this.callback = callback;
        }

        void failLast() {
            callback.onError(new OnlineSuggestionRepository.Failure(
                    "NETWORK_ERROR", "network", null, true, null, 0, true));
        }

        void succeedLast() {
            SuggestionHistory.Ingredient ingredient = new SuggestionHistory.Ingredient(
                    UUID.randomUUID().toString(), "trứng", "Trứng", "2", "quả", "AVAILABLE");
            SuggestionHistory.Recipe recipe = new SuggestionHistory.Recipe(
                    UUID.randomUUID().toString(), "Trứng hấp", 10, 2,
                    "AI_GENERATED", 2_000_000_000_000L,
                    List.of(ingredient), List.of("Hấp chín"));
            SuggestionHistory.Session session = new SuggestionHistory.Session(
                    UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                    2_000_000_000_000L, 2,
                    List.of(new SuggestionHistory.Input("trứng", "Trứng")),
                    List.of(recipe));
            callback.onSuccess(new OnlineSuggestionRepository.Result(session, true));
        }

        @Override public void cancel() { cancelCount++; }
        @Override public void close() {}
    }
}
