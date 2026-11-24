package vn.edu.pantrypal.data.remote;

import static org.junit.Assert.assertEquals;

import com.squareup.moshi.Moshi;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.UUID;

import okhttp3.Headers;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.ResponseBody;
import okio.Timeout;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public final class OnlineSuggestionRepositoryCancellationTest {
    private static final SuggestionModels.Request REQUEST =
            new SuggestionModels.Request(List.of("Trứng"), 2, 3);
    private static final UUID KEY = UUID.fromString("3951d2fc-14bf-4c30-8a24-68fb0e14d0ee");

    @Test
    public void cancelDuringCredentialFetchPreventsApiCall() {
        FakeCredentials credentials = new FakeCredentials();
        FakeApi api = new FakeApi();
        OnlineSuggestionRepository repository = repository(api, credentials);

        repository.suggest(REQUEST, KEY, new NoOpCallback());
        repository.cancel();
        credentials.succeed(0);

        assertEquals(0, api.keys.size());
    }

    @Test
    public void cancelDuring401RefreshPreventsSecondApiCall() {
        FakeCredentials credentials = new FakeCredentials();
        FakeApi api = new FakeApi();
        api.responses.add(unauthorized());
        OnlineSuggestionRepository repository = repository(api, credentials);

        repository.suggest(REQUEST, KEY, new NoOpCallback());
        credentials.succeed(0);
        repository.cancel();
        credentials.succeed(1);

        assertEquals(1, api.keys.size());
        assertEquals(List.of(false, true), credentials.forceRefreshes);
    }

    @Test
    public void refreshes401OnlyOnceAndKeepsIdempotencyKey() {
        FakeCredentials credentials = new FakeCredentials();
        FakeApi api = new FakeApi();
        api.responses.add(unauthorized());
        api.responses.add(Response.success(
                SuggestionContractMapperTest.validResponse(),
                Headers.of("X-Request-ID", KEY.toString())));
        OnlineSuggestionRepository repository = repository(api, credentials);

        repository.suggest(REQUEST, KEY, new NoOpCallback());
        credentials.succeed(0);
        credentials.succeed(1);

        assertEquals(List.of(KEY.toString(), KEY.toString()), api.keys);
        assertEquals(List.of(false, true), credentials.forceRefreshes);
    }

    @Test
    public void emptySuccessResponseIsRejectedAsInvalidContract() {
        FakeCredentials credentials = new FakeCredentials();
        FakeApi api = new FakeApi();
        SuggestionModels.Response empty = new SuggestionModels.Response();
        empty.recipes = List.of();
        api.responses.add(Response.success(
                empty, Headers.of("X-Request-ID", KEY.toString())));
        OnlineSuggestionRepository repository = repository(api, credentials);
        RecordingCallback callback = new RecordingCallback();

        repository.suggest(REQUEST, KEY, callback);
        credentials.succeed(0);

        assertEquals("INVALID_RESPONSE", callback.failure.code());
    }

    private static OnlineSuggestionRepository repository(
            FakeApi api, FakeCredentials credentials) {
        return new OnlineSuggestionRepository(
                api,
                credentials,
                new SuggestionContractMapper(),
                null,
                Runnable::run,
                Runnable::run,
                new Moshi.Builder().build());
    }

    private static Response<SuggestionModels.Response> unauthorized() {
        return Response.error(
                401,
                ResponseBody.create(MediaType.get("application/json"), "{}"));
    }

    private static final class FakeCredentials implements AiCredentialsProvider {
        private final List<Boolean> forceRefreshes = new ArrayList<>();
        private final List<Callback> callbacks = new ArrayList<>();

        @Override
        public void fetch(boolean forceIdTokenRefresh, Callback callback) {
            forceRefreshes.add(forceIdTokenRefresh);
            callbacks.add(callback);
        }

        void succeed(int index) {
            callbacks.get(index).onSuccess(new Credentials("owner-a", "id-token", "app-token"));
        }
    }

    private static final class FakeApi implements SuggestionApi {
        private final Queue<Response<SuggestionModels.Response>> responses = new ArrayDeque<>();
        private final List<String> keys = new ArrayList<>();

        @Override
        public Call<SuggestionModels.Response> suggest(
                String authorization,
                String appCheckToken,
                String idempotencyKey,
                SuggestionModels.Request request) {
            keys.add(idempotencyKey);
            Response<SuggestionModels.Response> response = responses.remove();
            return new ImmediateCall(response);
        }
    }

    private static final class ImmediateCall implements Call<SuggestionModels.Response> {
        private final Response<SuggestionModels.Response> response;
        private boolean executed;
        private boolean canceled;

        private ImmediateCall(Response<SuggestionModels.Response> response) {
            this.response = response;
        }

        @Override
        public Response<SuggestionModels.Response> execute() throws IOException {
            executed = true;
            return response;
        }

        @Override
        public void enqueue(Callback<SuggestionModels.Response> callback) {
            executed = true;
            if (!canceled) {
                callback.onResponse(this, response);
            }
        }

        @Override public boolean isExecuted() { return executed; }
        @Override public void cancel() { canceled = true; }
        @Override public boolean isCanceled() { return canceled; }
        @Override public Call<SuggestionModels.Response> clone() { return new ImmediateCall(response); }
        @Override public Request request() { return new Request.Builder().url("http://localhost/").build(); }
        @Override public Timeout timeout() { return Timeout.NONE; }
    }

    private static final class NoOpCallback implements OnlineSuggestionRepository.ResultCallback {
        @Override public void onSuccess(OnlineSuggestionRepository.Result result) {}
        @Override public void onError(OnlineSuggestionRepository.Failure failure) {}
    }

    private static final class RecordingCallback
            implements OnlineSuggestionRepository.ResultCallback {
        private OnlineSuggestionRepository.Failure failure;

        @Override public void onSuccess(OnlineSuggestionRepository.Result result) {}

        @Override
        public void onError(OnlineSuggestionRepository.Failure failure) {
            this.failure = failure;
        }
    }
}
