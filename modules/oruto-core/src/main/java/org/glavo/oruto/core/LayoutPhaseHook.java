package org.glavo.oruto.core;

import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Phase five seam. Visits nodes top down before publication.
@FunctionalInterface
@SuppressWarnings("exports")
@NotNullByDefault
public interface LayoutPhaseHook {
    /// Measures one node. Only a declared viewport may change its own slots.
    void layout(Widget widget, long frameTimeNanos);
}
