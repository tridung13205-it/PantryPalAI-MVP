package vn.edu.pantrypal.data.auth;

import java.util.Optional;

/** Owns the trusted local session generation used to reject stale async callbacks. */
public final class SessionManager {
    private long generation;
    private SessionSnapshot current;

    public synchronized SessionSnapshot start(
            String uid, String email, boolean emailVerified) {
        generation += 1;
        current = new SessionSnapshot(uid, email, emailVerified, generation);
        return current;
    }

    public synchronized Optional<SessionSnapshot> current() {
        return Optional.ofNullable(current);
    }

    public synchronized long captureGeneration() {
        return generation;
    }

    public synchronized boolean isGenerationCurrent(long expectedGeneration) {
        return generation == expectedGeneration;
    }

    public synchronized Optional<SessionSnapshot> startIfUnchanged(
            long expectedGeneration, String uid, String email, boolean emailVerified) {
        if (generation != expectedGeneration) {
            return Optional.empty();
        }
        return Optional.of(start(uid, email, emailVerified));
    }

    public synchronized boolean isCurrent(SessionSnapshot snapshot) {
        return snapshot != null
                && current != null
                && current.generation() == snapshot.generation()
                && current.uid().equals(snapshot.uid());
    }

    public synchronized void clear() {
        generation += 1;
        current = null;
    }
}
