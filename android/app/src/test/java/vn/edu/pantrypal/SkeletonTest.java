package vn.edu.pantrypal;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public final class SkeletonTest {
    @Test
    public void projectUsesExpectedApplicationIdNamespace() {
        assertEquals("vn.edu.pantrypal.mvp", BuildConfig.APPLICATION_ID);
    }
}
