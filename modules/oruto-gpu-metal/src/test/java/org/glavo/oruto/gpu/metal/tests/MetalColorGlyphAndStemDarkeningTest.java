package org.glavo.oruto.gpu.metal.tests;

import org.glavo.oruto.gpu.metal.MetalGPUBackend;
import org.glavo.oruto.parity.GlyphParity;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.*;

/// Checks vector and bitmap glyphs and stem darkening across all Metal adapters.
@NotNullByDefault
class MetalColorGlyphAndStemDarkeningTest {
    /// Compares each device to the CPU reference.
    @Test void parity() {
        int count = (new org.glavo.oruto.gpu.metal.MetalGPUBackendProvider().isAvailable() ? 1 : 0);
        Assumptions.assumeTrue(count > 0, "No compatible Metal adapter");
        for (int index = 0; index < count; index++) {
            try (var device = MetalGPUBackend.createDefault()) {
                GlyphParity.compare(device);
            }
        }
    }
}
