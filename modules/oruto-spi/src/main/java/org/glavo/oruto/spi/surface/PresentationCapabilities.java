package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Separates composition sampling, raster work and delivery without UI message processing.
@SuppressWarnings("exports")
@NotNullByDefault
public record PresentationCapabilities(boolean independentSampling, boolean independentRasterization,
                                       boolean independentPresentation) {
    /// Samples from platform paint callbacks.
    public static final PresentationCapabilities INLINE_ONLY = new PresentationCapabilities(true, false, false);
    /// Rasterizes on a worker with platform-assisted presentation.
    public static final PresentationCapabilities DEDICATED_RASTER = new PresentationCapabilities(true, true, false);
    /// Samples, rasterizes and presents independently.
    public static final PresentationCapabilities FULLY_INDEPENDENT = new PresentationCapabilities(true, true, true);
}
