package vn.edu.pantrypal.data.remote;

import okhttp3.MultipartBody;
import retrofit2.Call;
import retrofit2.http.Header;
import retrofit2.http.Multipart;
import retrofit2.http.POST;
import retrofit2.http.Part;

public interface RecognitionApi {
    @Multipart
    @POST("v1/ingredient-recognitions")
    Call<RecognitionModels.Response> recognize(
            @Header("Authorization") String authorization,
            @Header("X-Firebase-AppCheck") String appCheckToken,
            @Header("Idempotency-Key") String idempotencyKey,
            @Part MultipartBody.Part image);
}
