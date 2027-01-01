package org.glavo.oruto.core.host;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Tracks window decorations and restores placement across presentation mode changes.
@NotNullByDefault
final class WindowPresentationController {
    /// Surface whose optional window capabilities control presentation.
    private final Surface surface;
    /// Current high-level window presentation mode.
    private WindowPresentationMode presentationMode = WindowPresentationMode.OVERLAPPED;
    /// Saved bounds restored when exiting {@link WindowPresentationMode#COMPACT_OVERLAY}.
    private @Nullable Rect savedOverlappedBounds;
    /// Saved titlebar mode restored when exiting {@link WindowPresentationMode#COMPACT_OVERLAY}.
    private @Nullable TitlebarMode savedTitlebarMode;
    /// Preferred footprint for {@link WindowPresentationMode#COMPACT_OVERLAY}.
    private Size compactOverlaySize = new Size(480f, 300f);

    /// Starts in overlapped mode without changing the host window.
    WindowPresentationController(Surface surface) {
        this.surface = surface;
    }

    /// Returns the current high-level presentation mode.
    WindowPresentationMode presentationMode() {
        return presentationMode;
    }

    /// Requests a native rounded-corner preference on the backing window surface.
    boolean setWindowCornerPreference(WindowCornerPreference preference) {
        Objects.requireNonNull(preference, "preference");
        @Nullable var cap = surface.queryCapability(WindowFrameStyleCapability.class);
        return cap != null && cap.setCornerPreference(preference);
    }

    /// Requests a native border color on the backing window surface (`null` restores OS default).
    boolean setWindowBorderColor(@Nullable Color color) {
        @Nullable var cap = surface.queryCapability(WindowFrameStyleCapability.class);
        return cap != null && cap.setBorderColor(color);
    }

    /// Configures the logical window footprint requested when entering compact overlay mode.
    void setCompactOverlaySize(Size size) {
        Objects.requireNonNull(size, "size");
        if (size.isEmpty()) throw new IllegalArgumentException("Compact overlay size must be positive");
        compactOverlaySize = size;
    }

    /// Transitions between overlapped, compact-overlay (always-on-top PiP), and full-screen modes.
    void setPresentationMode(WindowPresentationMode mode) {
        Objects.requireNonNull(mode, "mode");
        if (presentationMode == mode) return;
        @Nullable var stateCap = surface.queryCapability(WindowStateCapability.class);
        @Nullable var overlayCap = surface.queryCapability(OverlayCapability.class);
        @Nullable var titlebarCap = surface.queryCapability(TitlebarCapability.class);
        @Nullable var placementCap = surface.queryCapability(WindowPlacementCapability.class);
        if (presentationMode == WindowPresentationMode.OVERLAPPED && mode == WindowPresentationMode.COMPACT_OVERLAY) {
            if (placementCap != null) {
                try {
                    savedOverlappedBounds = placementCap.screenBounds();
                } catch (RuntimeException ignored) {
                    savedOverlappedBounds = null;
                }
            }
            if (titlebarCap != null) savedTitlebarMode = titlebarCap.titlebarMode();
        }
        switch (mode) {
            case OVERLAPPED -> {
                if (stateCap != null && stateCap.windowState() == WindowState.FULLSCREEN) {
                    stateCap.setWindowState(WindowState.NORMAL);
                }
                if (overlayCap != null) overlayCap.setAlwaysOnTop(false);
                if (titlebarCap != null && savedTitlebarMode != null) {
                    titlebarCap.setTitlebarMode(savedTitlebarMode);
                    savedTitlebarMode = null;
                }
                if (placementCap != null && savedOverlappedBounds != null) {
                    placementCap.setScreenBounds(savedOverlappedBounds);
                    savedOverlappedBounds = null;
                }
            }
            case COMPACT_OVERLAY -> {
                if (stateCap != null && stateCap.windowState() == WindowState.FULLSCREEN) {
                    stateCap.setWindowState(WindowState.NORMAL);
                }
                if (overlayCap != null) overlayCap.setAlwaysOnTop(true);
                if (titlebarCap != null) titlebarCap.setTitlebarMode(TitlebarMode.MERGED);
                if (placementCap != null) {
                    @Nullable Rect base = savedOverlappedBounds;
                    if (base == null) {
                        try {
                            base = placementCap.screenBounds();
                        } catch (RuntimeException ignored) {
                            base = new Rect(0f, 0f, compactOverlaySize.width(), compactOverlaySize.height());
                        }
                    }
                    placementCap.setScreenBounds(new Rect(base.x(), base.y(),
                            Math.min(compactOverlaySize.width(), Math.max(1f, base.width())),
                            Math.min(compactOverlaySize.height(), Math.max(1f, base.height()))));
                }
            }
            case FULL_SCREEN -> {
                if (overlayCap != null) overlayCap.setAlwaysOnTop(false);
                if (stateCap != null) stateCap.setWindowState(WindowState.FULLSCREEN);
            }
        }
        presentationMode = mode;
    }
}
