package vn.edu.pantrypal.data.auth;

import java.util.Optional;

public interface AuthRepository {
    interface Callback<T> {
        void onSuccess(T value);

        void onError(AuthFailure failure);
    }

    record AuthFailure(String code, String message) {}

    void register(String email, String password, Callback<SessionSnapshot> callback);

    void signIn(String email, String password, Callback<SessionSnapshot> callback);

    void sendPasswordReset(String email, Callback<Void> callback);

    void resendVerification(Callback<Void> callback);

    Optional<SessionSnapshot> restoreSession();

    void signOut();
}
