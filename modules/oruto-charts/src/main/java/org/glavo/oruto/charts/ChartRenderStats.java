package org.glavo.oruto.charts;

import org.jetbrains.annotations.NotNullByDefault;

/// Diagnostic vertex compression and visibility metrics reported after rendering a chart frame.
@NotNullByDefault
public record ChartRenderStats(int totalDataPoints, int renderedVertices, int visibleTraces) {
    /// Shared zeroed stats instance.
    public static final ChartRenderStats EMPTY = new ChartRenderStats(0, 0, 0);
}
