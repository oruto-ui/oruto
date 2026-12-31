package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.WidgetSource;
import org.jetbrains.annotations.NotNullByDefault;

/// Pane limits are logical units. Weights are relative to the other visible panes.
@NotNullByDefault
public record SplitPaneItem(WidgetSource content, float minExtent, float maxExtent, float initialWeight, boolean collapsible) {
    /// Rejects contradictory limits and invalid proportions.
    public SplitPaneItem {
        Objects.requireNonNull(content);
        if (!(minExtent >= 0 && Float.isFinite(minExtent) && maxExtent >= minExtent
                && initialWeight > 0 && Float.isFinite(initialWeight))) throw new IllegalArgumentException("Invalid pane");
    }

    /// Creates an equally weighted, unbounded pane.
    public static SplitPaneItem of(WidgetSource content) {
        return new SplitPaneItem(content, 0, Float.POSITIVE_INFINITY, 1, false);
    }

    /// Sets the minimum expanded extent.
    public SplitPaneItem minExtent(float value) {
        return new SplitPaneItem(content, value, maxExtent, initialWeight, collapsible);
    }

    /// Sets the maximum expanded extent.
    public SplitPaneItem maxExtent(float value) {
        return new SplitPaneItem(content, minExtent, value, initialWeight, collapsible);
    }

    /// Allows the divider to collapse this pane.
    public SplitPaneItem collapsible(boolean value) {
        return new SplitPaneItem(content, minExtent, maxExtent, initialWeight, value);
    }
}
