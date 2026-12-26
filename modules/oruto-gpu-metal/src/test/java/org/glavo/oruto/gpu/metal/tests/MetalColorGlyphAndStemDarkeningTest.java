package org.glavo.oruto.gpu.metal.tests;

import org.glavo.oruto.gpu.metal.MetalGpuHal;
import org.glavo.oruto.parity.GlyphParity;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.*;

/// Checks vector and bitmap glyphs and stem darkening across all Metal adapters.
@NotNullByDefault
class MetalColorGlyphAndStemDarkeningTest {
    /// Compares each device to the CPU reference.
    @Test void parity() {
        int count = (new org.glavo.oruto.gpu.metal.MetalGpuHalProvider().isAvailable() ? 1 : 0);
        Assumptions.assumeTrue(count > 0, "No compatible Metal adapter");
        for (int index = 0; index < count; index++) {
            try (var device = MetalGpuHal.createDefault()) {
                GlyphParity.compare(device);
            }
        }
    }
}
