package vn.edu.pantrypal.data.remote;

import java.util.UUID;

public interface SuggestionGateway extends AutoCloseable {
    void suggest(
            SuggestionModels.Request request,
            UUID idempotencyKey,
            OnlineSuggestionRepository.ResultCallback callback);

    void cancel();

    @Override
    void close();
}
