package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// Diagnostic callback notified on the UI thread after each traced event finishes routing.
@NotNullByDefault
@FunctionalInterface
public interface EventTraceListener {
    /// Receives an immutable trace describing one completed event dispatch.
    void onEventRouted(EventRouteTrace trace);
}
