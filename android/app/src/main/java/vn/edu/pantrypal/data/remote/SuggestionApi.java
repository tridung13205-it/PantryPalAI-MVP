package vn.edu.pantrypal.data.remote;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.Header;
import retrofit2.http.POST;

public interface SuggestionApi {
    @POST("v1/recipe-suggestions")
    Call<SuggestionModels.Response> suggest(
            @Header("Authorization") String authorization,
            @Header("X-Firebase-AppCheck") String appCheckToken,
            @Header("Idempotency-Key") String idempotencyKey,
            @Body SuggestionModels.Request request);
}
