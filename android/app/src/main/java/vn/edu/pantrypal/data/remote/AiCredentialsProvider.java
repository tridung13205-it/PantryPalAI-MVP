package vn.edu.pantrypal.data.remote;

public interface AiCredentialsProvider {
    record Credentials(String uid, String idToken, String appCheckToken) {}

    interface Callback {
        void onSuccess(Credentials credentials);

        void onError(String code, String message);
    }

    void fetch(boolean forceIdTokenRefresh, Callback callback);
}
