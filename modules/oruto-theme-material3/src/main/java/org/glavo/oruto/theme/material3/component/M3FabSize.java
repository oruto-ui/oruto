package org.glavo.oruto.theme.material3.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Canonical Material Design 3 FAB dimension tiers.
@NotNullByDefault
public enum M3FabSize {
    /// Small {@code 40x40dp} FAB ({@code 12dp} corner radius, {@code 24dp} icon).
    SMALL(40f, 24f),
    /// Standard {@code 56x56dp} FAB ({@code 16dp} corner radius, {@code 24dp} icon).
    REGULAR(56f, 24f),
    /// Expressive medium {@code 80x80dp} FAB ({@code 20dp} corner radius, {@code 28dp} icon).
    MEDIUM(80f, 28f),
    /// Large {@code 96x96dp} FAB ({@code 28dp} corner radius, {@code 36dp} icon).
    LARGE(96f, 36f);

    /// Square edge dimension in logical units.
    final float edge;
    /// Maximum icon edge dimension in logical units.
    final float iconEdge;

    /// Stores the container and icon dimensions for this tier.
    M3FabSize(float edge, float iconEdge) {
        this.edge = edge;
        this.iconEdge = iconEdge;
    }
}
