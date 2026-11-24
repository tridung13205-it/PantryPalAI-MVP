package vn.edu.pantrypal.data.remote;

import java.io.File;
import java.util.List;
import java.util.UUID;

public interface RecognitionGateway extends AutoCloseable {
    record Result(UUID requestId, List<String> ingredients) {
        public Result { ingredients = List.copyOf(ingredients); }
    }

    record Failure(String code, String message, String requestId, boolean retryable) {}

    interface Callback {
        void onSuccess(Result result);
        void onError(Failure failure);
    }

    void recognize(File file, String mimeType, UUID idempotencyKey, Callback callback);
    void cancel();
    @Override void close();
}
