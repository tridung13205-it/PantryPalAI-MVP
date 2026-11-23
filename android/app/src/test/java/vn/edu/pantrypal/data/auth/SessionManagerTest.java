package vn.edu.pantrypal.data.auth;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class SessionManagerTest {
    @Test
    public void logoutInvalidatesCapturedWork() {
        SessionManager manager = new SessionManager();
        SessionSnapshot captured = manager.start("uid-a", "a@example.test", true);

        manager.clear();

        assertFalse(manager.isCurrent(captured));
        assertTrue(manager.current().isEmpty());
    }

    @Test
    public void accountSwitchInvalidatesOldCallbackEvenForSameGenerationConsumer() {
        SessionManager manager = new SessionManager();
        SessionSnapshot old = manager.start("uid-a", "a@example.test", true);
        SessionSnapshot current = manager.start("uid-b", "b@example.test", false);

        assertFalse(manager.isCurrent(old));
        assertTrue(manager.isCurrent(current));
        assertFalse(current.canUseAi());
    }

    @Test
    public void callbackCannotRestoreSessionAfterLogout() {
        SessionManager manager = new SessionManager();
        long capturedGeneration = manager.captureGeneration();

        manager.clear();

        assertTrue(manager.startIfUnchanged(
                capturedGeneration, "uid-a", "a@example.test", true).isEmpty());
        assertTrue(manager.current().isEmpty());
    }
}
