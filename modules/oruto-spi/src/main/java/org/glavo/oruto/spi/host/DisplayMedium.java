package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Physical display medium class guiding theme contrast, motion, and partial-refresh policies.
@SuppressWarnings("exports")
@NotNullByDefault
public enum DisplayMedium {
    /// Standard transmissive LCD or unspecified display.
    STANDARD,
    /// Self-emissive OLED, AMOLED, QD-OLED, or MicroLED panel where pure black pixels draw minimal power.
    OLED,
    /// Bistable reflective electrophoretic (e-ink / e-paper) display favoring high contrast and minimal updates.
    E_PAPER,
    /// High-ambient projection or transparent display.
    PROJECTOR
}
