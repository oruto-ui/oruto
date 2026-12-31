package org.glavo.oruto.theme.material3.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Canonical Material Design 3 top app bar layout variants.
@NotNullByDefault
public enum M3TopAppBarStyle {
    /// Compact {@code 64dp} start-aligned top bar.
    SMALL(64f),
    /// Compact {@code 64dp} center-aligned top bar.
    CENTER_ALIGNED(64f),
    /// Two-row {@code 112dp} bar collapsing toward {@code 64dp} when scrolled.
    MEDIUM(112f),
    /// Prominent {@code 152dp} display bar collapsing toward {@code 64dp} when scrolled.
    LARGE(152f);

    /// Expanded logical height in dp.
    final float height;

    /// Stores expanded height for this style.
    M3TopAppBarStyle(float height) {
        this.height = height;
    }
}
