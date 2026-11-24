package vn.edu.pantrypal.data.remote;

import android.os.Handler;
import android.os.Looper;

import com.squareup.moshi.JsonAdapter;
import com.squareup.moshi.Moshi;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import vn.edu.pantrypal.data.local.SuggestionHistory;
import vn.edu.pantrypal.data.local.SuggestionHistoryRepository;

/** Coordinates credentials, HTTP, strict mapping and atomic local persistence. */
public final class OnlineSuggestionRepository implements SuggestionGateway {
    public record Result(SuggestionHistory.Session session, boolean historySaved) {}

    public record Failure(
            String code,
            String message,
            String requestId,
            boolean retryable,
            Integer retryAfterSeconds,
            int httpStatus,
            boolean canUseLocalHistory) {}

    public interface ResultCallback {
        void onSuccess(Result result);

        void onError(Failure failure);
    }

    private final SuggestionApi api;
    private final AiCredentialsProvider credentialsProvider;
    private final SuggestionContractMapper mapper;
    private final SuggestionHistoryRepository historyRepository;
    private final Executor databaseExecutor;
    private final Executor callbackExecutor;
    private final JsonAdapter<SuggestionModels.ErrorEnvelope> errorAdapter;
    private final AtomicLong operationGeneration = new AtomicLong();
    private volatile Call<SuggestionModels.Response> currentCall;

    public OnlineSuggestionRepository(
            SuggestionApi api,
            AiCredentialsProvider credentialsProvider,
            SuggestionContractMapper mapper,
            SuggestionHistoryRepository historyRepository) {
        this(api, credentialsProvider, mapper, historyRepository,
                Executors.newSingleThreadExecutor(),
                runnable -> new Handler(Looper.getMainLooper()).post(runnable),
                new Moshi.Builder().build());
    }

    OnlineSuggestionRepository(
            SuggestionApi api,
            AiCredentialsProvider credentialsProvider,
            SuggestionContractMapper mapper,
            SuggestionHistoryRepository historyRepository,
            Executor databaseExecutor,
            Executor callbackExecutor,
            Moshi moshi) {
        this.api = api;
        this.credentialsProvider = credentialsProvider;
        this.mapper = mapper;
        this.historyRepository = historyRepository;
        this.databaseExecutor = databaseExecutor;
        this.callbackExecutor = callbackExecutor;
        this.errorAdapter = moshi.adapter(SuggestionModels.ErrorEnvelope.class).failOnUnknown();
    }

    @Override
    public void suggest(
            SuggestionModels.Request request,
            UUID idempotencyKey,
            ResultCallback callback) {
        long generation = operationGeneration.incrementAndGet();
        Call<SuggestionModels.Response> previous = currentCall;
        if (previous != null) {
            previous.cancel();
        }
        fetchAndCall(request, idempotencyKey, callback, false, false, generation);
    }

    private void fetchAndCall(
            SuggestionModels.Request request,
            UUID idempotencyKey,
            ResultCallback callback,
            boolean forceRefresh,
            boolean refreshedOnce,
            long generation) {
        credentialsProvider.fetch(forceRefresh, new AiCredentialsProvider.Callback() {
            @Override
            public void onSuccess(AiCredentialsProvider.Credentials credentials) {
                if (isCurrent(generation)) {
                    executeCall(
                            request, idempotencyKey, callback, credentials,
                            refreshedOnce, generation);
                }
            }

            @Override
            public void onError(String code, String message) {
                if (isCurrent(generation)) {
                    callback.onError(new Failure(
                            code, message, null, false, null, 0, false));
                }
            }
        });
    }

    private void executeCall(
            SuggestionModels.Request request,
            UUID idempotencyKey,
            ResultCallback callback,
            AiCredentialsProvider.Credentials credentials,
            boolean refreshedOnce,
            long generation) {
        if (!isCurrent(generation)) {
            return;
        }
        Call<SuggestionModels.Response> call = api.suggest(
                "Bearer " + credentials.idToken(),
                credentials.appCheckToken(),
                idempotencyKey.toString(),
                request);
        currentCall = call;
        call.enqueue(new Callback<>() {
            @Override
            public void onResponse(
                    Call<SuggestionModels.Response> completed,
                    Response<SuggestionModels.Response> response) {
                if (completed.isCanceled()) {
                    return;
                }
                if (!isCurrent(generation)) {
                    return;
                }
                if (response.code() == 401 && !refreshedOnce) {
                    fetchAndCall(
                            request, idempotencyKey, callback, true, true, generation);
                    return;
                }
                if (!response.isSuccessful()) {
                    callback.onError(mapError(response));
                    return;
                }
                if (response.body() != null && response.body().recipes != null
                        && response.body().recipes.isEmpty()) {
                    callback.onError(new Failure(
                            "EMPTY_RESULT",
                            "Không tìm thấy món phù hợp với nguyên liệu đã nhập.",
                            response.headers().get("X-Request-ID"),
                            false,
                            null,
                            response.code(),
                            false));
                    return;
                }
                try {
                    SuggestionHistory.Session session = mapper.response(
                            request, response.body(), response.headers().get("X-Request-ID"));
                    databaseExecutor.execute(() -> {
                        if (!isCurrent(generation)) {
                            return;
                        }
                        boolean saved = false;
                        try {
                            historyRepository.save(
                                    credentials.uid(), session, System.currentTimeMillis());
                            saved = true;
                        } catch (RuntimeException ignored) {
                            // Results remain usable; the UI explicitly reports the local-save failure.
                        }
                        boolean historySaved = saved;
                        callbackExecutor.execute(() -> {
                            if (isCurrent(generation)) {
                                callback.onSuccess(new Result(session, historySaved));
                            }
                        });
                    });
                } catch (RuntimeException error) {
                    callback.onError(new Failure(
                            "INVALID_RESPONSE",
                            "Phản hồi máy chủ không hợp lệ.",
                            response.headers().get("X-Request-ID"),
                            false,
                            null,
                            response.code(),
                            false));
                }
            }

            @Override
            public void onFailure(Call<SuggestionModels.Response> completed, Throwable error) {
                if (!completed.isCanceled() && isCurrent(generation)) {
                    callback.onError(new Failure(
                            "NETWORK_ERROR",
                            "Không thể kết nối máy chủ. Dữ liệu nhập vẫn được giữ.",
                            null,
                            true,
                            null,
                            0,
                            true));
                }
            }
        });
    }

    private Failure mapError(Response<SuggestionModels.Response> response) {
        String requestId = response.headers().get("X-Request-ID");
        try {
            if (response.errorBody() != null) {
                SuggestionModels.ErrorEnvelope envelope = errorAdapter.fromJson(
                        response.errorBody().string());
                if (envelope != null && envelope.error != null) {
                    if (envelope.error.code == null || envelope.error.code.isBlank()
                            || envelope.error.message == null || envelope.error.message.isBlank()
                            || envelope.error.retryable == null) {
                        throw new IOException("invalid error envelope");
                    }
                    String bodyRequestId = envelope.requestId;
                    if (requestId != null && bodyRequestId != null
                            && !requestId.equals(bodyRequestId)) {
                        throw new IOException("request id mismatch");
                    }
                    return new Failure(
                            envelope.error.code,
                            envelope.error.message,
                            bodyRequestId == null ? requestId : bodyRequestId,
                            envelope.error.retryable,
                            envelope.error.retryAfterSeconds,
                            response.code(),
                            response.code() == 502 || response.code() == 503
                                    || response.code() == 504);
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // Gateway/non-contract errors are deliberately reduced to a generic message.
        }
        return new Failure(
                "HTTP_" + response.code(),
                "Máy chủ không thể xử lý yêu cầu.",
                requestId,
                response.code() >= 500,
                null,
                response.code(),
                response.code() >= 500);
    }

    @Override
    public void cancel() {
        operationGeneration.incrementAndGet();
        Call<SuggestionModels.Response> call = currentCall;
        if (call != null) {
            call.cancel();
        }
    }

    @Override
    public void close() {
        cancel();
        if (databaseExecutor instanceof ExecutorService service) {
            service.shutdownNow();
        }
    }

    private boolean isCurrent(long generation) {
        return operationGeneration.get() == generation;
    }
}
