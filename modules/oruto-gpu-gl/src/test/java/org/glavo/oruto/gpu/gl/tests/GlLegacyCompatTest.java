package org.glavo.oruto.gpu.gl.tests;

import org.glavo.oruto.gpu.gl.internal.GlBindings;
import org.glavo.oruto.gpu.gl.internal.WglClassLayout;
import java.lang.foreign.ValueLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Windows ABI checks independent of the installed OpenGL driver.
@NotNullByDefault
class GlLegacyCompatTest {
    /// Verifies each populated field of the hidden window class.
    @Test void windowClass() {
        assertEquals(new WglClassLayout(48, 4, 8, 20, 40), WglClassLayout.forPointerSize(4));
        assertEquals(new WglClassLayout(80, 8, 8, 24, 64), WglClassLayout.forPointerSize(8));
        assertThrows(IllegalArgumentException.class, () -> WglClassLayout.forPointerSize(2));
    }

    /// Rejects extension sentinels without excluding valid high addresses.
    @Test void sentinels() {
        for (int width : new int[]{4, 8}) {
            var layout = WglClassLayout.forPointerSize(width);
            for (long address : new long[]{0, 1, 2, 3, -1}) assertTrue(layout.isMissing(address));
            assertEquals(width == 4, layout.isMissing(0xffff_ffffL));
            assertFalse(layout.isMissing(0xf000_1000L));
            assertFalse(layout.isMissing(0x10000));
        }
    }

    /// A driver must honor both the requested version and profile.
    @Test void coreContext() {
        assertFalse(GlBindings.supportsCore(1, 1, 0));
        assertFalse(GlBindings.supportsCore(2, 1, 0));
        assertFalse(GlBindings.supportsCore(3, 2, 1));
        assertFalse(GlBindings.supportsCore(4, 6, 2));
        assertTrue(GlBindings.supportsCore(3, 3, 1));
        assertTrue(GlBindings.supportsCore(4, 0, 1));
    }

    /// Buffer lengths and offsets use the signed native pointer carrier.
    @Test void bufferLayout() {
        assertEquals(ValueLayout.ADDRESS.byteSize() == 8 ? ValueLayout.JAVA_LONG : ValueLayout.JAVA_INT,
                GlBindings.bufferLayout());
    }
}
