package org.glavo.oruto.gpu.vulkan.tests;

import org.glavo.oruto.gpu.vulkan.VulkanGPUBackend;
import org.glavo.oruto.parity.GlyphParity;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.*;

/// Checks vector and bitmap glyphs and stem darkening across all Vulkan adapters.
@NotNullByDefault
class VulkanColorGlyphAndStemDarkeningTest {
    /// Compares each device to the CPU reference.
    @Test void parity() {
        int count = VulkanGPUBackend.availablePhysicalDeviceCount();
        Assumptions.assumeTrue(count > 0, "No compatible Vulkan adapter");
        for (int index = 0; index < count; index++) {
            try (var device = VulkanGPUBackend.createForPhysicalDevice(index)) {
                GlyphParity.compare(device);
            }
        }
    }
}
