package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Window-system families for borrowed surface handles.
@SuppressWarnings("exports")
@NotNullByDefault
public enum NativeSurfaceKind {
    /// Legacy or unspecified handle.
    UNKNOWN,
    /// Windows HWND.
    WIN32_HWND,
    /// Wayland surface paired with a display.
    WAYLAND_SURFACE,
    /// XCB window ID paired with a connection.
    XCB_WINDOW,
    /// Metal presentation layer.
    MACOS_METAL_LAYER,
    /// AppKit child view, not a swapchain layer.
    MACOS_NSVIEW,
    /// Borrowed gbm_surface pointer paired with its borrowed gbm_device display handle.
    GBM_SURFACE,
    /// Borrowed Android ANativeWindow pointer.
    ANDROID_NATIVE_WINDOW
}
