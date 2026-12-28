package org.glavo.oruto.spi.nativeview;

import org.jetbrains.annotations.*;
/// Native child container independent of graphics presentation.
@NotNullByDefault
@SuppressWarnings("exports")
public enum NativeViewContainerKind {
    WIN32_HWND, MACOS_NSVIEW, X11_WINDOW, WAYLAND_SUBSURFACE, WEB_DOM, HEADLESS,
    /// Android View container for embedded native children.
    ANDROID_VIEW
}
