package org.glavo.oruto.gpu.gl.tests;

import org.glavo.oruto.gpu.gl.internal.EGLPlatform;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import org.glavo.oruto.spi.surface.PostSwapBuffersCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// GBM visual selection without an EGL driver.
@NotNullByDefault
class GBMEGLTest {
    /// Verifies the native platform and format preferences.
    @Test void nativeFormats() {
        assertEquals(0x31D7, EGLPlatform.EGL_PLATFORM_GBM_KHR);
        assertEquals(3, EGLPlatform.visualRank(0x34325258, 0));
        assertEquals(2, EGLPlatform.visualRank(0x34325241, 8));
        assertEquals(1, EGLPlatform.visualRank(0, 8));
        assertEquals(0, EGLPlatform.visualRank(0, 0));
        assertEquals(0, EGLPlatform.visualRank(42, 8));
        var handoffs = new java.util.ArrayList<NativeSurfaceKind>();
        PostSwapBuffersCapability hook = () -> handoffs.add(NativeSurfaceKind.GBM_SURFACE);
        EGLPlatform.finishSwap(0, null);
        assertThrows(IllegalStateException.class, () -> EGLPlatform.finishSwap(0, hook));
        assertTrue(handoffs.isEmpty());
        EGLPlatform.finishSwap(1, hook);
        assertEquals(java.util.List.of(NativeSurfaceKind.GBM_SURFACE), handoffs);
    }
}
