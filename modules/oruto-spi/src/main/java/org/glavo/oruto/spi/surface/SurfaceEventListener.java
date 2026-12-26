package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Receives surface notifications on the platform main thread.
@SuppressWarnings("exports")
@NotNullByDefault
public interface SurfaceEventListener {
    /// Updates the client area and device scale together.
    default void onMetricsChanged(SurfaceMetrics metrics) {}

    /// Reports a change in presentation availability.
    default void onLifecycleChanged(SurfaceLifecycleState state) {}

    /// Allows the application to accept or veto a close request.
    default void onCloseRequested() {}

    /// Reports platform keyboard focus.
    default void onFocusChanged(boolean focused) {}

    /// Requests a redraw, including during modal resize.
    default void onPaintRequested() {}

    /// Delivers one pointer sample.
    default void onPointerEvent(HostPointerEvent event) {}

    /// Delivers one key or text event.
    default void onKeyEvent(HostKeyEvent event) {}
}
