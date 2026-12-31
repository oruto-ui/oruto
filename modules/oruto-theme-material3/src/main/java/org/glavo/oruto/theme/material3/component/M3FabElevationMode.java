package org.glavo.oruto.theme.material3.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Elevation modes supported by Material Design 3 floating action buttons.
@NotNullByDefault
public enum M3FabElevationMode {
    /// Standard resting Level 3 ({@code 6dp}) raising to Level 4 ({@code 8dp}) on hover.
    STANDARD,
    /// Lowered resting Level 1 ({@code 1dp}) raising to Level 2 ({@code 3dp}) on hover.
    LOWERED,
    /// Flat ({@code 0dp}) elevation used inside navigation rails and headers.
    FLAT
}
