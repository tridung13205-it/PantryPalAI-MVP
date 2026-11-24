package vn.edu.pantrypal.data.remote;

import com.google.firebase.appcheck.FirebaseAppCheck;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

/** Fetches short-lived credentials without storing or logging either token. */
public final class FirebaseAiCredentialsProvider implements AiCredentialsProvider {
    private final FirebaseAuth auth;
    private final FirebaseAppCheck appCheck;

    public FirebaseAiCredentialsProvider(FirebaseAuth auth, FirebaseAppCheck appCheck) {
        this.auth = auth;
        this.appCheck = appCheck;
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
                        .addOnSuccessListener(appToken -> {
                            FirebaseUser current = auth.getCurrentUser();
                            if (current == null || !expectedUid.equals(current.getUid())) {
                                callback.onError("SESSION_CHANGED", "Phiên đăng nhập đã thay đổi.");
                                return;
                            }
                            String token = idToken.getToken();
                            if (token == null || token.isBlank() || appToken.getToken().isBlank()) {
                                callback.onError("UNAUTHENTICATED", "Không lấy được token xác thực.");
                                return;
                            }
                            callback.onSuccess(new Credentials(
                                    expectedUid, token, appToken.getToken()));
                        })
                        .addOnFailureListener(error -> callback.onError(
                                "APP_CHECK_FAILED", "Không xác thực được ứng dụng.")))
                .addOnFailureListener(error -> callback.onError(
                        "UNAUTHENTICATED", "Không lấy được phiên đăng nhập."));
    }
}
