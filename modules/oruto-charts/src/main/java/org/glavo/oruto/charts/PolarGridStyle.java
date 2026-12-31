package org.glavo.oruto.charts;

import org.jetbrains.annotations.NotNullByDefault;

/// Concentric grid geometry style for {@link PolarChartWidget}.
@NotNullByDefault
public enum PolarGridStyle {
    /// Spider-web polygonal rings connecting radial spoke axes.
    POLYGON,
    /// Concentric circular rings.
    CIRCLE
}
