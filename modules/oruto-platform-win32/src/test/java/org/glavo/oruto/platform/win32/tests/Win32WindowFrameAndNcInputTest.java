package org.glavo.oruto.platform.win32.tests;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.ArrayList;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.win32.Win32PlatformHost;
import org.glavo.oruto.platform.win32.internal.Win32ABI;
import org.glavo.oruto.platform.win32.internal.Win32LiveResizeState;
import org.glavo.oruto.platform.win32.internal.Win32LiveResizeState.NcAction;
import org.glavo.oruto.platform.win32.internal.WindowFrame;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.HostPointerAction;
import org.glavo.oruto.spi.surface.HostPointerEvent;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.NonClientHitRegion;
import org.glavo.oruto.spi.surface.SurfaceEventListener;
import org.glavo.oruto.spi.surface.TitlebarCapability;
import org.glavo.oruto.spi.surface.TitlebarMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Tests maximized `WM_NCCALCSIZE` auto-hide taskbar clearance, `HTMAXBUTTON` Snap Layout
/// non-client pointer forwarding, and `WM_ENTERSIZEMOVE` / `WM_EXITSIZEMOVE` timer hygiene.
@NotNullByDefault
final class Win32WindowFrameAndNcInputTest {
    /// Verifies `APPBARDATA` offsets across x86 and x64 data models.
    @Test
    void appBarDataLayout() {
        var x86 = Win32ABI.of(4);
        var x64 = Win32ABI.of(8);
        assertEquals(36, x86.appBarData.byteSize());
        assertEquals(48, x64.appBarData.byteSize());
        assertEquals(12, Win32ABI.offset(x86.appBarData, "uEdge"));
        assertEquals(20, Win32ABI.offset(x64.appBarData, "uEdge"));
        assertEquals(16, Win32ABI.offset(x86.appBarData, "rc"));
        assertEquals(24, Win32ABI.offset(x64.appBarData, "rc"));
    }

    /// Verifies maximized client rects reserve 1px clearance along every auto-hide taskbar edge.
    @Test
    void maximizedMonitorRectWithAutoHideTaskbar() {
        var monitor = new IntRect(0, 0, 1920, 1080);
        var dockedWork = new IntRect(0, 0, 1920, 1032);
        // Non-auto-hide taskbar already excluded from work area.
        assertEquals(dockedWork, WindowFrame.maximizedClientRect(monitor, dockedWork, false, 3));
        assertEquals(dockedWork, WindowFrame.maximizedClientRect(monitor, dockedWork, true, 3));

        // Auto-hide taskbar with rcWork == rcMonitor applies 1px inset on the docked edge.
        assertEquals(new IntRect(1, 0, 1919, 1080), WindowFrame.maximizedClientRect(monitor, monitor, true, 0));
        assertEquals(new IntRect(0, 1, 1920, 1079), WindowFrame.maximizedClientRect(monitor, monitor, true, 1));
        assertEquals(new IntRect(0, 0, 1919, 1080), WindowFrame.maximizedClientRect(monitor, monitor, true, 2));
        assertEquals(new IntRect(0, 0, 1920, 1079), WindowFrame.maximizedClientRect(monitor, monitor, true, 3));
        // Secondary mixed-DPI monitor fallback when edge is unknown.
        var secondary = new IntRect(1920, 0, 2560, 1440);
        assertEquals(new IntRect(1920, 0, 2560, 1439), WindowFrame.maximizedClientRect(secondary, secondary, true, -1));
        // Disabled auto-hide keeps full monitor rect.
        assertEquals(secondary, WindowFrame.maximizedClientRect(secondary, secondary, false, 3));
    }

    /// Verifies `WM_ENTERSIZEMOVE` / `WM_EXITSIZEMOVE` arm and release the live-resize timer cleanly.
    @Test
    void liveResizeStateAndEraseBackgroundSuppression() {
        var state = new Win32LiveResizeState();
        assertFalse(state.isLiveResizing());
        assertFalse(state.isLiveResizeTimerArmed());
        assertFalse(state.shouldSuppressEraseBackground());

        // Enter while active arms the timer and suppresses WM_ERASEBKGND during resize.
        assertTrue(state.enterLiveResize(true));
        assertTrue(state.isLiveResizing());
        assertTrue(state.isLiveResizeTimerArmed());
        assertTrue(state.shouldSuppressEraseBackground());

        // Re-entering does not arm a duplicate timer.
        assertFalse(state.enterLiveResize(true));
        assertTrue(state.isLiveResizeTimerArmed());

        // Exiting immediately releases the timer so idle cost returns strictly to zero.
        assertTrue(state.exitLiveResize());
        assertFalse(state.isLiveResizing());
        assertFalse(state.isLiveResizeTimerArmed());
        assertFalse(state.shouldSuppressEraseBackground());
        assertFalse(state.exitLiveResize());

        // Once the first frame presents, WM_ERASEBKGND stays suppressed even outside live resize.
        state.markFirstFramePresented();
        assertTrue(state.shouldSuppressEraseBackground());

        // Entering while occluded/inactive does not arm a timer.
        assertFalse(state.enterLiveResize(false));
        assertTrue(state.isLiveResizing());
        assertFalse(state.isLiveResizeTimerArmed());
        assertFalse(state.exitLiveResize());
    }

    /// Verifies `WM_NCMOUSEMOVE` on `HTMAXBUTTON` arms tracking, syncs hover, and forwards to `DefWindowProcW`,
    /// while `WM_NCMOUSELEAVE` clears hover/press state immediately.
    @Test
    void nonClientButtonTransitionsAndSnapLayoutForwarding() {
        var state = new Win32LiveResizeState();

        var moveMax = state.onNcMessage(Win32LiveResizeState.WM_NCMOUSEMOVE, Win32LiveResizeState.HTMAXBUTTON);
        assertEquals(NcAction.MOVE, moveMax.action());
        assertTrue(moveMax.armTrackMouse());
        assertTrue(moveMax.passToDefWindowProc(), "HTMAXBUTTON hover must reach DefWindowProcW for Snap Layout");
        assertEquals(Win32LiveResizeState.HTMAXBUTTON, state.hoveredNcButton());

        // Simulate OS accepting TrackMouseEvent(TME_NONCLIENT | TME_LEAVE).
        state.setNcTracking(true);
        var moveMaxAgain = state.onNcMessage(Win32LiveResizeState.WM_NCMOUSEMOVE, Win32LiveResizeState.HTMAXBUTTON);
        assertFalse(moveMaxAgain.armTrackMouse());
        assertTrue(moveMaxAgain.passToDefWindowProc());

        // Press and release on maximize button executes the maximize command cleanly.
        var down = state.onNcMessage(Win32LiveResizeState.WM_NCLBUTTONDOWN, Win32LiveResizeState.HTMAXBUTTON);
        assertEquals(NcAction.DOWN, down.action());
        assertEquals(Win32LiveResizeState.HTMAXBUTTON, state.pressedNcButton());

        var up = state.onNcMessage(Win32LiveResizeState.WM_NCLBUTTONUP, Win32LiveResizeState.HTMAXBUTTON);
        assertEquals(NcAction.UP_EXECUTE, up.action());
        assertEquals(Win32LiveResizeState.HTMAXBUTTON, up.commandHit());
        assertEquals(0, state.pressedNcButton());

        // Hover close button then leave via WM_NCMOUSELEAVE clears tracking and hover state.
        var moveClose = state.onNcMessage(Win32LiveResizeState.WM_NCMOUSEMOVE, Win32LiveResizeState.HTCLOSE);
        assertEquals(NcAction.MOVE, moveClose.action());
        assertFalse(moveClose.passToDefWindowProc());
        var leave = state.onNcMessage(Win32LiveResizeState.WM_NCMOUSELEAVE, 0);
        assertEquals(NcAction.LEAVE, leave.action());
        assertTrue(leave.passToDefWindowProc());
        assertFalse(state.isNcTracking());
        assertEquals(0, state.hoveredNcButton());
        assertEquals(0, state.pressedNcButton());

        // Second leave when already cleared passes through silently.
        assertEquals(NcAction.PASS_THROUGH, state.onNcMessage(Win32LiveResizeState.WM_NCMOUSELEAVE, 0).action());

        // Moving directly from HTMINBUTTON to HTCAPTION emits LEAVE so button hover never sticks.
        var moveMin = state.onNcMessage(Win32LiveResizeState.WM_NCMOUSEMOVE, Win32LiveResizeState.HTMINBUTTON);
        assertEquals(NcAction.MOVE, moveMin.action());
        assertTrue(moveMin.armTrackMouse());
        var moveCaption = state.onNcMessage(Win32LiveResizeState.WM_NCMOUSEMOVE, 2 /* HTCAPTION */);
        assertEquals(NcAction.LEAVE, moveCaption.action());
        assertEquals(0, state.hoveredNcButton());
    }

    /// Exercises live `WM_NCHITTEST`, `WM_NCMOUSEMOVE`, `WM_NCMOUSELEAVE`, `WM_ENTERSIZEMOVE`,
    /// `WM_EXITSIZEMOVE`, and `WM_ERASEBKGND` dispatch on a hidden Win32 window.
    @Test
    void liveWin32NcHoverAndLiveResizeLoop() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        var events = new ArrayList<HostPointerEvent>();
        var paints = new int[1];
        var descriptor = new WindowDescriptor("Slice205", new Size(420, 200), true, true);
        try (var host = new Win32PlatformHost(); var surface = host.createWindow(descriptor)) {
            long hwnd = requireNonNull(surface.queryCapability(NativeHandleCapability.class)).nativeHandle();
            var frame = (WindowFrame) requireNonNull(surface.queryCapability(TitlebarCapability.class));
            surface.setEventListener(new SurfaceEventListener() {
                @Override
                public void onPointerEvent(HostPointerEvent event) {
                    events.add(event);
                }

                @Override
                public void onPaintRequested() {
                    paints[0]++;
                }
            });
            frame.setTitlebarMode(TitlebarMode.MERGED);
            frame.setHitTestHandler((x, y) -> y < 40 && x >= 220 && x < 280
                    ? NonClientHitRegion.MAXIMIZE_BUTTON : NonClientHitRegion.CLIENT);
            assertEquals(Win32LiveResizeState.HTMAXBUTTON, host.sendMessage(hwnd, 0x84, 0, frame.screenPoint(250, 20)));

            long maxPt = frame.screenPoint(250, 20);
            host.sendMessage(hwnd, Win32LiveResizeState.WM_NCMOUSEMOVE, Win32LiveResizeState.HTMAXBUTTON, maxPt);
            assertFalse(events.isEmpty());
            assertEquals(HostPointerAction.MOVE, events.getLast().action());

            host.sendMessage(hwnd, Win32LiveResizeState.WM_NCMOUSELEAVE, 0, 0);
            assertEquals(HostPointerAction.LEAVE, events.getLast().action());

            int beforePaints = paints[0];
            host.sendMessage(hwnd, Win32LiveResizeState.WM_ENTERSIZEMOVE, 0, 0);
            assertEquals(1, host.sendMessage(hwnd, Win32LiveResizeState.WM_ERASEBKGND, 0, 0));
            host.sendMessage(hwnd, Win32LiveResizeState.WM_EXITSIZEMOVE, 0, 0);
            assertTrue(paints[0] > beforePaints, "WM_EXITSIZEMOVE must trigger a final synchronous paint");
            assertEquals(1, host.sendMessage(hwnd, Win32LiveResizeState.WM_ERASEBKGND, 0, 0));
        }
    }
}
