package org.glavo.oruto.gpu.d3d11.tests;

import org.glavo.oruto.gpu.d3d11.D3D11GPUBackend;
import org.glavo.oruto.parity.GlyphParity;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.*;

/// Compares every mixed glyph pixel on D3D11 WARP and the CPU.
@NotNullByDefault
class ColorGlyphAndStemDarkeningTest {
    /// Checks all channels after sRGB conversion.
    @Test void parity() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        try (var device = D3D11GPUBackend.createWarp()) {
            GlyphParity.compare(device);
        }
    }
}
