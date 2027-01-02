package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Refresh waveform hint passed to software display bridges such as e-paper controllers.
@NotNullByDefault
public enum SoftwareRefreshHint {
    /// Lets the backend choose the refresh waveform automatically.
    AUTO,
    /// Requests a low-latency partial refresh for small updates such as typing or caret blinking.
    FAST_PARTIAL,
    /// Requests a full-fidelity grayscale waveform such as e-paper GC16 for tonal/photographic updates without full flash inversion.
    GRAYSCALE_QUALITY,
    /// Requests a full ghost-clearing refresh cycle after large transitions or accumulated partial updates.
    FULL_CLEAN
}
