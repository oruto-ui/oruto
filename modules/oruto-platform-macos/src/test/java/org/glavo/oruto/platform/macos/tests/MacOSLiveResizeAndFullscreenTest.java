package org.glavo.oruto.platform.macos.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.platform.macos.internal.MacOSLiveResizeState;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies macOS live-resize `presentsWithTransaction` toggling, `CATransaction` action disabling,
/// fullscreen traffic-light inset collapse/restore, and custom titlebar vertical alignment.
@NotNullByDefault
final class MacOSLiveResizeAndFullscreenTest {
    /// Verifies `presentsWithTransaction` and `CATransaction` action-disabling are active
    /// strictly between `windowWillStartLiveResize:` and `windowDidEndLiveResize:`.
    @Test
    void liveResizeTransactionToggle() {
        var state = new MacOSLiveResizeState();
        assertFalse(state.isLiveResizing());
        assertFalse(state.shouldPresentWithTransaction(true, true));
        assertFalse(state.shouldDisableLayerActions());

        assertTrue(state.handleDelegateEvent(MacOSLiveResizeState.WILL_START_LIVE_RESIZE));
        assertTrue(state.isLiveResizing());
        assertTrue(state.shouldPresentWithTransaction(true, true));
        // Guarded behind CAMetalLayer backing and respondsToSelector: checks (preserves OS X 10.10 CALayer path).
        assertFalse(state.shouldPresentWithTransaction(false, true));
        assertFalse(state.shouldPresentWithTransaction(true, false));
        assertTrue(state.shouldDisableLayerActions());

        // Duplicate start event reports no state change.
        assertFalse(state.handleDelegateEvent(MacOSLiveResizeState.WILL_START_LIVE_RESIZE));

        // Exit immediately restores asynchronous presentation and normal layer actions.
        assertTrue(state.handleDelegateEvent(MacOSLiveResizeState.DID_END_LIVE_RESIZE));
        assertFalse(state.isLiveResizing());
        assertFalse(state.shouldPresentWithTransaction(true, true));
        assertFalse(state.shouldDisableLayerActions());
        assertFalse(state.handleDelegateEvent(MacOSLiveResizeState.DID_END_LIVE_RESIZE));
    }

    /// Verifies `captionControlsInset()` collapses to `Rect.EMPTY` during native fullscreen
    /// and restores cleanly when exiting fullscreen.
    @Test
    void fullscreenInsetCollapseAndRestore() {
        var state = new MacOSLiveResizeState();
        var windowed = new Rect(0f, 0f, 70f, 28f);
        state.setWindowedCaptionInset(windowed);
        assertEquals(windowed, state.captionControlsInset());

        assertTrue(state.handleDelegateEvent(MacOSLiveResizeState.WILL_ENTER_FULL_SCREEN));
        assertTrue(state.isFullScreen());
        assertTrue(state.isFullScreenTransitioning());
        assertEquals(Rect.EMPTY, state.captionControlsInset());

        assertTrue(state.handleDelegateEvent(MacOSLiveResizeState.DID_ENTER_FULL_SCREEN));
        assertTrue(state.isFullScreen());
        assertFalse(state.isFullScreenTransitioning());
        assertEquals(Rect.EMPTY, state.captionControlsInset());

        assertTrue(state.handleDelegateEvent(MacOSLiveResizeState.WILL_EXIT_FULL_SCREEN));
        assertFalse(state.isFullScreen());
        assertTrue(state.isFullScreenTransitioning());
        assertEquals(windowed, state.captionControlsInset());

        assertTrue(state.handleDelegateEvent(MacOSLiveResizeState.DID_EXIT_FULL_SCREEN));
        assertFalse(state.isFullScreen());
        assertFalse(state.isFullScreenTransitioning());
        assertEquals(windowed, state.captionControlsInset());

        // When native buttons are hidden (client-drawn merged mode), inset remains Rect.EMPTY.
        state.setButtonsHidden(true);
        assertEquals(Rect.EMPTY, state.captionControlsInset());
        state.setButtonsHidden(false);
        assertEquals(windowed, state.captionControlsInset());
    }

    /// Verifies vertical centering math for standard 12pt traffic lights across 28pt, 38pt, and 52pt bars.
    @Test
    void trafficLightVerticalAlignment() {
        assertEquals(8f, MacOSLiveResizeState.trafficLightOriginY(28f, 12f), 0.001f);
        assertEquals(13f, MacOSLiveResizeState.trafficLightOriginY(38f, 12f), 0.001f);
        assertEquals(20f, MacOSLiveResizeState.trafficLightOriginY(52f, 12f), 0.001f);
        assertEquals(0f, MacOSLiveResizeState.trafficLightOriginY(10f, 12f), 0.001f);

        assertEquals(14f, MacOSLiveResizeState.captionControlsVerticalCenter(28f), 0.001f);
        assertEquals(19f, MacOSLiveResizeState.captionControlsVerticalCenter(38f), 0.001f);
        assertEquals(26f, MacOSLiveResizeState.captionControlsVerticalCenter(52f), 0.001f);
        assertEquals(0f, MacOSLiveResizeState.captionControlsVerticalCenter(0f), 0.001f);

        var state = new MacOSLiveResizeState();
        state.setCustomTitlebarHeight(38f);
        assertEquals(38f, state.customTitlebarHeight());
        state.setCustomTitlebarHeight(-5f);
        assertEquals(0f, state.customTitlebarHeight());
    }
}
