package vn.edu.pantrypal.data.remote;

import com.squareup.moshi.Moshi;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import retrofit2.Retrofit;
import retrofit2.converter.moshi.MoshiConverterFactory;

public final class SuggestionClientFactory {
    private SuggestionClientFactory() {}

    public static SuggestionApi create(String baseUrl) {
        return retrofit(baseUrl).create(SuggestionApi.class);
    }

    public static RecognitionApi createRecognition(String baseUrl) {
        return retrofit(baseUrl).create(RecognitionApi.class);
    }

    private static Retrofit retrofit(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalStateException("PANTRYPAL_API_BASE_URL is not configured");
        }
        Moshi moshi = new Moshi.Builder().build();
        OkHttpClient client = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(75, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .callTimeout(75, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .build();
        return new Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(MoshiConverterFactory.create(moshi).failOnUnknown())
                .build();
    }
}
