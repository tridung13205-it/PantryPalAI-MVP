package vn.edu.pantrypal.data.remote;

import android.os.Handler;
import android.os.Looper;

import com.squareup.moshi.JsonAdapter;
import com.squareup.moshi.Moshi;

import java.io.File;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import retrofit2.Call;
import retrofit2.Response;

/** Authenticated, idempotent recognition upload with stale callback protection. */
public final class ImageRecognitionRepository implements RecognitionGateway {
    private final RecognitionApi api;
    private final AiCredentialsProvider credentialsProvider;
    private final RecognitionContractMapper mapper;
    private final Executor callbackExecutor;
    private final JsonAdapter<SuggestionModels.ErrorEnvelope> errorAdapter;
    private final AtomicLong generation = new AtomicLong();
    private volatile Call<RecognitionModels.Response> currentCall;

    public ImageRecognitionRepository(
            RecognitionApi api,
            AiCredentialsProvider credentialsProvider,
            RecognitionContractMapper mapper) {
        this(api, credentialsProvider, mapper,
                runnable -> new Handler(Looper.getMainLooper()).post(runnable),
                new Moshi.Builder().build());
    }

    ImageRecognitionRepository(
            RecognitionApi api,
            AiCredentialsProvider credentialsProvider,
            RecognitionContractMapper mapper,
            Executor callbackExecutor,
            Moshi moshi) {
        this.api = api;
        this.credentialsProvider = credentialsProvider;
        this.mapper = mapper;
        this.callbackExecutor = callbackExecutor;
        this.errorAdapter = moshi.adapter(SuggestionModels.ErrorEnvelope.class).failOnUnknown();
    }

    @Override
    public void recognize(
            File file, String mimeType, UUID key, RecognitionGateway.Callback callback) {
        long operation = generation.incrementAndGet();
        Call<RecognitionModels.Response> previous = currentCall;
        if (previous != null) {
            previous.cancel();
        }
        fetchAndCall(file, mimeType, key, callback, false, false, operation);
    }

    private void fetchAndCall(
            File file,
            String mimeType,
            UUID key,
            RecognitionGateway.Callback callback,
            boolean forceRefresh,
            boolean refreshedOnce,
            long operation) {
        credentialsProvider.fetch(forceRefresh, new AiCredentialsProvider.Callback() {
            @Override
            public void onSuccess(AiCredentialsProvider.Credentials credentials) {
                if (isCurrent(operation)) {
                    execute(file, mimeType, key, callback, credentials, refreshedOnce, operation);
                }
            }

            @Override
            public void onError(String code, String message) {
                deliverError(operation, callback, new Failure(code, message, null, false));
            }
        });
    }

    private void execute(
            File file,
            String mimeType,
            UUID key,
            RecognitionGateway.Callback callback,
            AiCredentialsProvider.Credentials credentials,
            boolean refreshedOnce,
            long operation) {
        if (!isCurrent(operation)) {
            return;
        }
        RequestBody body = RequestBody.create(MediaType.get(mimeType), file);
        MultipartBody.Part part = MultipartBody.Part.createFormData("image", file.getName(), body);
        Call<RecognitionModels.Response> call = api.recognize(
                "Bearer " + credentials.idToken(), credentials.appCheckToken(),
                key.toString(), part);
        currentCall = call;
        call.enqueue(new retrofit2.Callback<>() {
            @Override
            public void onResponse(
                    Call<RecognitionModels.Response> completed,
                    Response<RecognitionModels.Response> response) {
                if (completed.isCanceled() || !isCurrent(operation)) {
                    return;
                }
                if (response.code() == 401 && !refreshedOnce) {
                    fetchAndCall(file, mimeType, key, callback, true, true, operation);
                    return;
                }
                if (!response.isSuccessful()) {
                    deliverError(operation, callback, mapError(response));
                    return;
                }
                try {
                    RecognitionContractMapper.Result mapped = mapper.response(
                            response.body(), response.headers().get("X-Request-ID"));
                    deliverSuccess(operation, callback,
                            new Result(mapped.requestId(), mapped.ingredients()));
                } catch (RuntimeException error) {
                    deliverError(operation, callback, new Failure(
                            "INVALID_RESPONSE", "Phản hồi nhận diện không hợp lệ.",
                            response.headers().get("X-Request-ID"), false));
                }
            }

            @Override
            public void onFailure(Call<RecognitionModels.Response> completed, Throwable error) {
                if (!completed.isCanceled()) {
                    deliverError(operation, callback, new Failure(
                            "NETWORK_ERROR", "Không thể tải ảnh lên máy chủ.", null, true));
                }
            }
        });
    }

    private Failure mapError(Response<RecognitionModels.Response> response) {
        String requestId = response.headers().get("X-Request-ID");
        try {
            if (response.errorBody() != null) {
                SuggestionModels.ErrorEnvelope envelope = errorAdapter.fromJson(
                        response.errorBody().string());
                if (envelope != null && envelope.error != null
                        && envelope.error.code != null && envelope.error.message != null) {
                    if (requestId != null && envelope.requestId != null
                            && !requestId.equals(envelope.requestId)) {
                        throw new IOException("request id mismatch");
                    }
                    return new Failure(
                            envelope.error.code,
                            envelope.error.message,
                            envelope.requestId == null ? requestId : envelope.requestId,
                            Boolean.TRUE.equals(envelope.error.retryable));
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // Fall through to the sanitized generic error.
        }
        return new Failure(
                "HTTP_" + response.code(), "Máy chủ từ chối ảnh.", requestId,
                response.code() >= 500);
    }

    private void deliverSuccess(
            long operation, RecognitionGateway.Callback callback, Result result) {
        callbackExecutor.execute(() -> {
            if (isCurrent(operation)) callback.onSuccess(result);
        });
    }

    private void deliverError(
            long operation, RecognitionGateway.Callback callback, Failure failure) {
        callbackExecutor.execute(() -> {
            if (isCurrent(operation)) callback.onError(failure);
        });
    }

    private boolean isCurrent(long operation) {
        return generation.get() == operation;
    }

    @Override
    public void cancel() {
        generation.incrementAndGet();
        Call<RecognitionModels.Response> call = currentCall;
        currentCall = null;
        if (call != null) call.cancel();
    }

    @Override
    public void close() {
        cancel();
    }
}
