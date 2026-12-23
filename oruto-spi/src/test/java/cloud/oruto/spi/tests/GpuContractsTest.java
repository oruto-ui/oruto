package cloud.oruto.spi.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.spi.gpu.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Device-independent GPU descriptor validation.
@NotNullByDefault
class GpuContractsTest {
    /// Rejects invalid extents, overflow, unknown flags and empty storage.
    @Test
    void descriptors() {
        assertThrows(IllegalArgumentException.class, () -> new GpuCapabilities(GpuBackendKind.MOCK, 0, true, true, ""));
        assertThrows(IllegalArgumentException.class, () -> new GpuViewport(0, 0, 0, 2));
        assertThrows(IllegalArgumentException.class, () -> new GpuScissor(Integer.MAX_VALUE, 0, 2, 1));
        assertThrows(IllegalArgumentException.class, () -> new GpuBufferDescriptor(-1, 1, true, ""));
        assertThrows(IllegalArgumentException.class, () -> new GpuBufferDescriptor(1, 32, true, ""));
        assertThrows(IllegalArgumentException.class, () -> new GpuTextureDescriptor(1, -1, GpuTextureFormat.R8_UNORM, 1, ""));
        assertThrows(IllegalArgumentException.class, () -> new GpuTextureDescriptor(1, 1, GpuTextureFormat.R8_UNORM, 0, ""));
        int usage = GpuTextureUsage.SAMPLED.mask() | GpuTextureUsage.RENDER_TARGET.mask();
        var target = new GpuTextureDescriptor(5, 10, GpuTextureFormat.BGRA8_UNORM, usage, "Target");
        assertEquals(3, target.usageMask());
        assertEquals(4, target.format().bytesPerPixel());
        assertEquals(8, GpuTextureFormat.RGBA16_FLOAT.bytesPerPixel());
        assertEquals(1, GpuTextureFormat.R8_UNORM.bytesPerPixel());
        assertEquals(GpuLoadAction.CLEAR, GpuLoadOp.clear(Color.BLACK).action());
        assertEquals(GpuLoadAction.LOAD, GpuLoadOp.load().action());
        assertEquals(GpuLoadAction.DONT_CARE, GpuLoadOp.dontCare().action());
    }
}
