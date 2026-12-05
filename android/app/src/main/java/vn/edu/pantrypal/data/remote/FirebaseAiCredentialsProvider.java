package vn.edu.pantrypal.data.remote;

import com.google.firebase.appcheck.FirebaseAppCheck;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import vn.edu.pantrypal.BuildConfig;

/** Fetches short-lived credentials without storing or logging either token. */
public final class FirebaseAiCredentialsProvider implements AiCredentialsProvider {
    private final FirebaseAuth auth;
    private final FirebaseAppCheck appCheck;
    private final boolean appCheckRequired;

    public FirebaseAiCredentialsProvider(FirebaseAuth auth, FirebaseAppCheck appCheck) {
        this(auth, appCheck, BuildConfig.APP_CHECK_REQUIRED);
    }

    FirebaseAiCredentialsProvider(
            FirebaseAuth auth,
            FirebaseAppCheck appCheck,
            boolean appCheckRequired) {
        this.auth = auth;
        this.appCheck = appCheck;
        this.appCheckRequired = appCheckRequired;
    }

    @Override
    public void fetch(boolean forceIdTokenRefresh, Callback callback) {
        FirebaseUser user = auth.getCurrentUser();
        if (user == null) {
            callback.onError("UNAUTHENTICATED", "Vui lòng đăng nhập lại.");
            return;
        }
        if (!user.isEmailVerified()) {
            callback.onError("EMAIL_NOT_VERIFIED", "Vui lòng xác minh email trước khi dùng AI.");
            return;
        }
        String expectedUid = user.getUid();
        user.getIdToken(forceIdTokenRefresh)
                .addOnSuccessListener(idToken -> appCheck.getAppCheckToken(false)
                        .addOnSuccessListener(appToken -> complete(
                                expectedUid,
                                idToken.getToken(),
                                appToken.getToken(),
                                callback))
                        .addOnFailureListener(error -> {
                            if (appCheckRequired) {
                                callback.onError(
                                        "APP_CHECK_FAILED", "Không xác thực được ứng dụng.");
                            } else {
                                complete(expectedUid, idToken.getToken(), null, callback);
                            }
                        }))
                .addOnFailureListener(error -> callback.onError(
                        "UNAUTHENTICATED", "Không lấy được phiên đăng nhập."));
    }

    private void complete(
            String expectedUid,
            String idToken,
            String appCheckToken,
            Callback callback) {
        FirebaseUser current = auth.getCurrentUser();
        if (current == null || !expectedUid.equals(current.getUid())) {
            callback.onError("SESSION_CHANGED", "Phiên đăng nhập đã thay đổi.");
            return;
        }
        if (idToken == null || idToken.isBlank()) {
            callback.onError("UNAUTHENTICATED", "Không lấy được token xác thực.");
            return;
        }
        String usableAppCheckToken = appCheckToken == null || appCheckToken.isBlank()
                ? null
                : appCheckToken;
        if (appCheckRequired && usableAppCheckToken == null) {
            callback.onError("APP_CHECK_FAILED", "Không xác thực được ứng dụng.");
            return;
        }
        callback.onSuccess(new Credentials(expectedUid, idToken, usableAppCheckToken));
    }
}
