package cloud.oruto.base.tests;

import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Checks the base module on the test module path.
@NotNullByDefault
class BaseFoundationSmokeTest {
    /// Heap-backed segments support unaligned big-endian access without native privileges.
    @Test
    void readsAndWritesHeapMemory() {
        var base = ModuleLayer.boot().findModule("cloud.oruto.base").orElseThrow();
        assertTrue(base.isExported("cloud.oruto.base", getClass().getModule()));

        byte[] bytes = new byte[5];
        var segment = MemorySegment.ofArray(bytes);
        var layout = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
        segment.set(layout, 1, 0x01020304);
        assertArrayEquals(new byte[]{0, 1, 2, 3, 4}, bytes);
        assertEquals(0x01020304, segment.get(layout, 1));
    }
}
