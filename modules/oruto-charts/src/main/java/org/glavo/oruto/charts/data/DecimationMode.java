package org.glavo.oruto.charts.data;

import org.jetbrains.annotations.NotNullByDefault;

/// Strategy for downsampling dense Cartesian traces to screen resolution without losing visual fidelity.
@NotNullByDefault
public enum DecimationMode {
    /// Automatically applies {@link #MIN_MAX} when a monotonic series exceeds twice the plot width in pixels.
    AUTO,
    /// Emits up to four exact indices per pixel bucket (first, minY, maxY, last) to preserve 100% of spikes.
    MIN_MAX,
    /// Largest-Triangle-Three-Buckets downsampling preserving smooth visual curve shape.
    LTTB,
    /// Draws every visible point without downsampling.
    NONE
}
