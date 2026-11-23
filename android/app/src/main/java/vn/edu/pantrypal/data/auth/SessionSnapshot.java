package vn.edu.pantrypal.data.auth;

import java.util.Objects;

/** Immutable identity captured by account-scoped work before it starts. */
public record SessionSnapshot(String uid, String email, boolean emailVerified, long generation) {
    public SessionSnapshot {
        Objects.requireNonNull(uid, "uid");
        if (uid.isBlank()) {
            throw new IllegalArgumentException("uid must not be blank");
        }
        email = email == null ? "" : email;
    }

    public boolean canUseAi() {
        return emailVerified;
    }
}
