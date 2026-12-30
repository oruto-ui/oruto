package org.glavo.oruto.spi.tests;

import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.output.SharedTextureExportCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Device-independent GPU descriptor validation.
@NotNullByDefault
class GPUContractsTest {
    /// Rejects invalid extents, overflow, unknown flags, unsupported export formats and empty storage.
    @Test
    void descriptors() {
        assertThrows(IllegalArgumentException.class, () -> new GPUCapabilities(GPUBackendKind.MOCK, 0, true, true, ""));
        assertThrows(IllegalArgumentException.class, () -> new GPUViewport(0, 0, 0, 2));
        assertThrows(IllegalArgumentException.class, () -> new GPUScissor(Integer.MAX_VALUE, 0, 2, 1));
        assertThrows(IllegalArgumentException.class, () -> new GPUBufferDescriptor(-1, 1, true, ""));
        assertThrows(IllegalArgumentException.class, () -> new GPUBufferDescriptor(1, 32, true, ""));
        assertThrows(IllegalArgumentException.class, () -> new GPUTextureDescriptor(1, -1, GPUTextureFormat.R8_UNORM, 1, ""));
        assertThrows(IllegalArgumentException.class, () -> new GPUTextureDescriptor(1, 1, GPUTextureFormat.R8_UNORM, 0, ""));
        assertThrows(UnsupportedOperationException.class, () ->
                SharedTextureExportCapability.renderDescriptor(16, 16, GPUTextureFormat.DEPTH32_FLOAT, "depth"));
        assertThrows(UnsupportedOperationException.class, () ->
                SharedTextureExportCapability.renderDescriptor(16, 16, GPUTextureFormat.R8_UNORM, "mask"));
        assertEquals(4, GPUTextureFormat.RGB10A2_UNORM.bytesPerPixel());
        assertEquals(5, GPUTextureFormat.RGB10A2_UNORM.ordinal());
        assertEquals(4, SwapchainColorMode.values().length);
    }
}
