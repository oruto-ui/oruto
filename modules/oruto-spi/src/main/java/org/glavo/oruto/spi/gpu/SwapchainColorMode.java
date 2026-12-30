package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Color-space and dynamic-range presentation mode negotiated for a {@link GPUSwapchain}.
@NotNullByDefault
public enum SwapchainColorMode {
    /// Standard 8-bit SDR sRGB presentation.
    SDR_SRGB,
    /// Display P3 wide-gamut SDR presentation.
    WIDE_GAMUT_P3,
    /// Extended linear sRGB floating-point HDR presentation (scRGB, EDR, or extended WebGPU canvas).
    HDR_SCRGB_LINEAR,
    /// BT.2100 PQ ST.2084 10-bit HDR presentation.
    HDR_PQ10
}
