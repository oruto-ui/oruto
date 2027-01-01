package org.glavo.oruto.platform.macos.internal;

import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.NotNullByDefault;

/// Pure-Java state machine coordinating macOS live-resize presentation synchronization,
/// `CATransaction` action disabling, native fullscreen traffic-light inset collapse/restore,
/// and vertical alignment for custom merged titlebar heights (`28pt`, `38pt`, `52pt`).
@NotNullByDefault
public final class MacOSLiveResizeState {
    /// Delegate notification fired before AppKit starts a live window resize.
    public static final String WILL_START_LIVE_RESIZE = "windowWillStartLiveResize:";
    /// Delegate notification fired after AppKit finishes a live window resize.
    public static final String DID_END_LIVE_RESIZE = "windowDidEndLiveResize:";
    /// Delegate notification fired before entering native macOS fullscreen.
    public static final String WILL_ENTER_FULL_SCREEN = "windowWillEnterFullScreen:";
    /// Delegate notification fired after entering native macOS fullscreen.
    public static final String DID_ENTER_FULL_SCREEN = "windowDidEnterFullScreen:";
    /// Delegate notification fired before exiting native macOS fullscreen.
    public static final String WILL_EXIT_FULL_SCREEN = "windowWillExitFullScreen:";
    /// Delegate notification fired after exiting native macOS fullscreen.
    public static final String DID_EXIT_FULL_SCREEN = "windowDidExitFullScreen:";

    /// True strictly between `windowWillStartLiveResize:` and `windowDidEndLiveResize:`.
    private boolean liveResizing;
    /// True while the window is entering or residing in native macOS fullscreen.
    private boolean fullScreen;
    /// True during an active fullscreen enter/exit animation.
    private boolean fullScreenTransitioning;
    /// True when native traffic-light window buttons are hidden (for example in client-drawn merged mode).
    private boolean buttonsHidden;
    /// Custom titlebar height in logical points (`0` preserves AppKit default height).
    private float customTitlebarHeight;
    /// Logical bounding rectangle reserved for visible traffic lights in windowed mode.
    private Rect windowedCaptionInset = Rect.EMPTY;

    /// Creates a default windowed, non-resizing state tracker.
    public MacOSLiveResizeState() {}

    /// Updates state from an `NSWindowDelegate` callback name, returning whether state changed.
    public boolean handleDelegateEvent(String selectorName) {
        return switch (selectorName) {
            case WILL_START_LIVE_RESIZE -> setLiveResizing(true);
            case DID_END_LIVE_RESIZE -> setLiveResizing(false);
            case WILL_ENTER_FULL_SCREEN -> setFullScreenState(true, true);
            case DID_ENTER_FULL_SCREEN -> setFullScreenState(true, false);
            case WILL_EXIT_FULL_SCREEN -> setFullScreenState(false, true);
            case DID_EXIT_FULL_SCREEN -> setFullScreenState(false, false);
            default -> false;
        };
    }

    /// Updates the live-resize flag directly (for example from `NSWindow.inLiveResize`).
    public boolean setLiveResizing(boolean active) {
        if (liveResizing == active) return false;
        liveResizing = active;
        return true;
    }

    /// Updates fullscreen and transition flags together.
    private boolean setFullScreenState(boolean nextFullScreen, boolean nextTransitioning) {
        if (fullScreen == nextFullScreen && fullScreenTransitioning == nextTransitioning) return false;
        fullScreen = nextFullScreen;
        fullScreenTransitioning = nextTransitioning;
        return true;
    }

    /// Returns true while inside a live window resize.
    public boolean isLiveResizing() {
        return liveResizing;
    }

    /// Returns true while `CAMetalLayer.setPresentsWithTransaction:` should be `YES`.
    public boolean shouldPresentWithTransaction(boolean metalBacked, boolean supportsSelector) {
        return liveResizing && metalBacked && supportsSelector;
    }

    /// Returns true while backing `CALayer` updates should disable implicit `CATransaction` actions.
    public boolean shouldDisableLayerActions() {
        return liveResizing;
    }

    /// Returns true when the window is in (or entering) native fullscreen.
    public boolean isFullScreen() {
        return fullScreen;
    }

    /// Returns true while a fullscreen enter/exit transition is in flight.
    public boolean isFullScreenTransitioning() {
        return fullScreenTransitioning;
    }

    /// Updates whether standard traffic-light buttons are hidden.
    public void setButtonsHidden(boolean hidden) {
        buttonsHidden = hidden;
    }

    /// Returns whether standard traffic-light buttons are hidden.
    public boolean areButtonsHidden() {
        return buttonsHidden;
    }

    /// Updates the windowed-mode logical inset reserved for standard traffic lights.
    public void setWindowedCaptionInset(Rect inset) {
        windowedCaptionInset = inset;
    }

    /// Records a custom titlebar height hint in logical points (`<= 0` resets to OS default).
    public void setCustomTitlebarHeight(float logicalHeight) {
        customTitlebarHeight = Float.isFinite(logicalHeight) && logicalHeight > 0f ? logicalHeight : 0f;
    }

    /// Returns the custom titlebar height hint in logical points, or `0` for OS default.
    public float customTitlebarHeight() {
        return customTitlebarHeight;
    }

    /// Returns the active caption-controls inset: `Rect.EMPTY` during fullscreen or when buttons
    /// are hidden, and the windowed traffic-light bounds otherwise.
    public Rect captionControlsInset() {
        if (fullScreen || buttonsHidden) return Rect.EMPTY;
        return windowedCaptionInset;
    }

    /// Computes the AppKit bottom-up Y origin to vertically center a traffic-light button of height
    /// {@code buttonHeight} inside a titlebar of height {@code titlebarHeight} (e.g. `28pt`, `38pt`, `52pt`).
    public static float trafficLightOriginY(float titlebarHeight, float buttonHeight) {
        if (!Float.isFinite(titlebarHeight) || titlebarHeight <= 0f) return 0f;
        if (!Float.isFinite(buttonHeight) || buttonHeight <= 0f) return titlebarHeight * 0.5f;
        return Math.max(0f, (titlebarHeight - buttonHeight) * 0.5f);
    }

    /// Returns the logical vertical center offset for controls inside a titlebar of height {@code titlebarHeight}.
    public static float captionControlsVerticalCenter(float titlebarHeight) {
        return Float.isFinite(titlebarHeight) && titlebarHeight > 0f ? titlebarHeight * 0.5f : 0f;
    }
}
