package vn.edu.pantrypal.data.auth;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseUser;

import java.util.Optional;

/** Firebase email/password adapter. Passwords and tokens are never persisted or logged. */
public final class FirebaseAuthRepository implements AuthRepository {
    private final FirebaseAuth firebaseAuth;
    private final SessionManager sessionManager;

    public FirebaseAuthRepository(FirebaseAuth firebaseAuth, SessionManager sessionManager) {
        this.firebaseAuth = firebaseAuth;
        this.sessionManager = sessionManager;
    }

    @Override
    public void register(String email, String password, Callback<SessionSnapshot> callback) {
        long generation = sessionManager.captureGeneration();
        firebaseAuth.createUserWithEmailAndPassword(email.trim(), password)
                .addOnSuccessListener(result -> {
                    FirebaseUser user = result.getUser();
                    if (user == null) {
                        failIfCurrent(generation, callback,
                                new AuthFailure("UNAUTHENTICATED", "Không tạo được phiên đăng nhập."));
                        return;
                    }
                    user.sendEmailVerification()
                            .addOnSuccessListener(ignored -> completeSession(generation, user, callback))
                            .addOnFailureListener(error -> failIfCurrent(
                                    generation, callback, mapFailure(error)));
                })
                .addOnFailureListener(error -> failIfCurrent(
                        generation, callback, mapFailure(error)));
    }

    @Override
    public void signIn(String email, String password, Callback<SessionSnapshot> callback) {
        long generation = sessionManager.captureGeneration();
        firebaseAuth.signInWithEmailAndPassword(email.trim(), password)
                .addOnSuccessListener(result -> {
                    FirebaseUser user = result.getUser();
                    if (user == null) {
                        failIfCurrent(generation, callback,
                                new AuthFailure("UNAUTHENTICATED", "Không tạo được phiên đăng nhập."));
                        return;
                    }
                    user.reload()
                            .addOnSuccessListener(ignored -> completeSession(generation, user, callback))
                            .addOnFailureListener(error -> failIfCurrent(
                                    generation, callback, mapFailure(error)));
                })
                .addOnFailureListener(error -> failIfCurrent(
                        generation, callback, mapFailure(error)));
    }

    @Override
    public void sendPasswordReset(String email, Callback<Void> callback) {
        long generation = sessionManager.captureGeneration();
        firebaseAuth.sendPasswordResetEmail(email.trim())
                .addOnSuccessListener(ignored -> {
                    if (sessionManager.isGenerationCurrent(generation)) {
                        callback.onSuccess(null);
                    }
                })
                .addOnFailureListener(error -> failIfCurrent(
                        generation, callback, mapFailure(error)));
    }

    @Override
    public void resendVerification(Callback<Void> callback) {
        long generation = sessionManager.captureGeneration();
        FirebaseUser user = firebaseAuth.getCurrentUser();
        if (user == null) {
            callback.onError(new AuthFailure("UNAUTHENTICATED", "Vui lòng đăng nhập lại."));
            return;
        }
        user.sendEmailVerification()
                .addOnSuccessListener(ignored -> {
                    if (sessionManager.isGenerationCurrent(generation)) {
                        callback.onSuccess(null);
                    }
                })
                .addOnFailureListener(error -> failIfCurrent(
                        generation, callback, mapFailure(error)));
    }

    @Override
    public Optional<SessionSnapshot> restoreSession() {
        FirebaseUser user = firebaseAuth.getCurrentUser();
        return user == null ? Optional.empty() : Optional.of(startSession(user));
    }

    @Override
    public void signOut() {
        sessionManager.clear();
        firebaseAuth.signOut();
    }

    private SessionSnapshot startSession(FirebaseUser user) {
        return sessionManager.start(user.getUid(), user.getEmail(), user.isEmailVerified());
    }

    private void completeSession(
            long generation, FirebaseUser user, Callback<SessionSnapshot> callback) {
        sessionManager.startIfUnchanged(
                        generation, user.getUid(), user.getEmail(), user.isEmailVerified())
                .ifPresent(callback::onSuccess);
    }

    private <T> void failIfCurrent(
            long generation, Callback<T> callback, AuthFailure failure) {
        if (sessionManager.isGenerationCurrent(generation)) {
            callback.onError(failure);
        }
    }

    private static AuthFailure mapFailure(Exception error) {
        String code = error instanceof FirebaseAuthException authError
                ? authError.getErrorCode()
                : "AUTH_SERVICE_UNAVAILABLE";
        return new AuthFailure(code, "Không thể xác thực. Vui lòng kiểm tra thông tin và thử lại.");
    }
}
