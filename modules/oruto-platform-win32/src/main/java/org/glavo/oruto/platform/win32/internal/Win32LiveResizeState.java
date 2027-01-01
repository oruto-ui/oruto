package org.glavo.oruto.platform.win32.internal;

import org.jetbrains.annotations.NotNullByDefault;

/// Pure-Java state machine for Win32 live-resize synchronization, background-erase suppression,
/// and merged-titlebar non-client caption button hover/press tracking (including Windows 11 Snap Layout).
@NotNullByDefault
public final class Win32LiveResizeState {
    /// Win32 message sent when entering the modal sizing/moving loop.
    public static final int WM_ENTERSIZEMOVE = 0x0231;
    /// Win32 message sent when exiting the modal sizing/moving loop.
    public static final int WM_EXITSIZEMOVE = 0x0232;
    /// Win32 background-erase message.
    public static final int WM_ERASEBKGND = 0x0014;
    /// Win32 non-client mouse move message.
    public static final int WM_NCMOUSEMOVE = 0x00A0;
    /// Win32 non-client left button down message.
    public static final int WM_NCLBUTTONDOWN = 0x00A1;
    /// Win32 non-client left button up message.
    public static final int WM_NCLBUTTONUP = 0x00A2;
    /// Win32 non-client left button double-click message.
    public static final int WM_NCLBUTTONDBLCLK = 0x00A3;
    /// Win32 non-client mouse leave message.
    public static final int WM_NCMOUSELEAVE = 0x02A2;
    /// Non-client hit code for the minimize button.
    public static final int HTMINBUTTON = 8;
    /// Non-client hit code for the maximize/restore button (Windows 11 Snap Layout trigger).
    public static final int HTMAXBUTTON = 9;
    /// Non-client hit code for the close button.
    public static final int HTCLOSE = 20;
    /// TrackMouseEvent flags requesting non-client leave notification (`TME_NONCLIENT | TME_LEAVE`).
    public static final int TME_NONCLIENT_LEAVE = 0x12;
    /// Fallback live-resize timer interval in milliseconds (active only between enter/exit size-move).
    public static final int LIVE_RESIZE_INTERVAL_MS = 16;

    /// Action returned when transitioning non-client caption button state.
    public enum NcAction {
        /// Ignore the message and pass through to default window processing.
        PASS_THROUGH,
        /// Consume the message without emitting a pointer event.
        CONSUME,
        /// Emit a hover move event and optionally pass through to DefWindowProcW (for Snap Layout).
        MOVE,
        /// Emit a button press event.
        DOWN,
        /// Emit a button release event and run the button's window command.
        UP_EXECUTE,
        /// Emit a button cancel event without executing a window command.
        CANCEL,
        /// Emit a non-client leave event clearing hover/press state.
        LEAVE
    }

    /// Decision describing how a non-client pointer message should be routed.
    public record NcTransition(NcAction action, boolean armTrackMouse, boolean passToDefWindowProc, int commandHit) {}

    /// True while inside a modal `WM_ENTERSIZEMOVE` .. `WM_EXITSIZEMOVE` loop.
    private boolean liveResizing;
    /// True while the lightweight live-resize fallback timer is armed.
    private boolean liveResizeTimerArmed;
    /// True once at least one frame has been presented or painted on this surface.
    private boolean firstFramePresented;
    /// Currently hovered caption button hit code (`8`/`9`/`20`), or `0`.
    private int hoveredNcButton;
    /// Currently pressed caption button hit code (`8`/`9`/`20`), or `0`.
    private int pressedNcButton;
    /// True while `TrackMouseEvent(TME_NONCLIENT | TME_LEAVE)` is armed.
    private boolean ncTracking;

    /// Creates an idle live-resize and non-client pointer state tracker.
    public Win32LiveResizeState() {}

    /// Returns whether the hit-test code identifies a caption button (`HTMINBUTTON`/`HTMAXBUTTON`/`HTCLOSE`).
    public static boolean isCaptionButton(int hitCode) {
        return hitCode == HTMINBUTTON || hitCode == HTMAXBUTTON || hitCode == HTCLOSE;
    }

    /// Enters modal live-resize mode, returning whether the live-resize timer should be armed now.
    public boolean enterLiveResize(boolean surfaceActive) {
        liveResizing = true;
        if (surfaceActive && !liveResizeTimerArmed) {
            liveResizeTimerArmed = true;
            return true;
        }
        return false;
    }

    /// Exits modal live-resize mode, returning whether an armed live-resize timer must be killed.
    public boolean exitLiveResize() {
        liveResizing = false;
        boolean kill = liveResizeTimerArmed;
        liveResizeTimerArmed = false;
        return kill;
    }

    /// Clears a live-resize timer when armed outside active state (for example on minimize/hibernate/close).
    public boolean disarmTimerIfArmed() {
        boolean kill = liveResizeTimerArmed;
        liveResizeTimerArmed = false;
        return kill;
    }

    /// Records a failed `SetTimer` call so state matches the OS.
    public void markTimerDisarmed() {
        liveResizeTimerArmed = false;
    }

    /// Returns true when the surface is inside `WM_ENTERSIZEMOVE` .. `WM_EXITSIZEMOVE`.
    public boolean isLiveResizing() {
        return liveResizing;
    }

    /// Returns true when the live-resize fallback timer is currently armed.
    public boolean isLiveResizeTimerArmed() {
        return liveResizeTimerArmed;
    }

    /// Marks that the first frame has finished presenting on this surface.
    public void markFirstFramePresented() {
        firstFramePresented = true;
    }

    /// Returns true when `WM_ERASEBKGND` should return `1` to suppress raw GDI background flashes.
    public boolean shouldSuppressEraseBackground() {
        return firstFramePresented || liveResizing;
    }

    /// Returns the currently hovered caption button hit code, or `0`.
    public int hoveredNcButton() {
        return hoveredNcButton;
    }

    /// Returns the currently pressed caption button hit code, or `0`.
    public int pressedNcButton() {
        return pressedNcButton;
    }

    /// Returns whether non-client leave tracking is currently armed.
    public boolean isNcTracking() {
        return ncTracking;
    }

    /// Records the result of calling `TrackMouseEvent(TME_NONCLIENT | TME_LEAVE)`.
    public void setNcTracking(boolean armed) {
        ncTracking = armed;
    }

    /// Clears any active non-client button press, returning true if a press was canceled.
    public boolean cancelNcPress() {
        if (pressedNcButton == 0) return false;
        pressedNcButton = 0;
        return true;
    }

    /// Processes a non-client pointer message for a merged-titlebar window and returns the routing decision.
    public NcTransition onNcMessage(int message, int hitCode) {
        if (message == WM_NCMOUSELEAVE) {
            boolean active = ncTracking || hoveredNcButton != 0 || pressedNcButton != 0;
            ncTracking = false;
            hoveredNcButton = 0;
            pressedNcButton = 0;
            // Let DefWindowProcW dismiss any native Snap Layout state as well.
            return new NcTransition(active ? NcAction.LEAVE : NcAction.PASS_THROUGH, false, true, 0);
        }
        if (message == WM_NCLBUTTONUP) {
            int down = pressedNcButton;
            pressedNcButton = 0;
            if (!isCaptionButton(hitCode)) {
                return new NcTransition(down != 0 ? NcAction.CANCEL : NcAction.PASS_THROUGH, false, true, 0);
            }
            if (down == hitCode) {
                return new NcTransition(NcAction.UP_EXECUTE, false, false, hitCode);
            }
            return new NcTransition(down != 0 ? NcAction.CANCEL : NcAction.CONSUME, false, false, 0);
        }
        if (!isCaptionButton(hitCode)) {
            if (message == WM_NCMOUSEMOVE && hoveredNcButton != 0) {
                hoveredNcButton = 0;
                ncTracking = false;
                return new NcTransition(NcAction.LEAVE, false, true, 0);
            }
            return new NcTransition(NcAction.PASS_THROUGH, false, true, 0);
        }
        return switch (message) {
            case WM_NCMOUSEMOVE -> {
                hoveredNcButton = hitCode;
                boolean needTrack = !ncTracking;
                // Pass HTMAXBUTTON moves to DefWindowProcW so Windows 11 Snap Layout popup timing works natively.
                boolean forwardToDef = hitCode == HTMAXBUTTON;
                yield new NcTransition(NcAction.MOVE, needTrack, forwardToDef, 0);
            }
            case WM_NCLBUTTONDOWN, WM_NCLBUTTONDBLCLK -> {
                hoveredNcButton = hitCode;
                pressedNcButton = hitCode;
                yield new NcTransition(NcAction.DOWN, false, false, 0);
            }
            default -> new NcTransition(NcAction.PASS_THROUGH, false, true, 0);
        };
    }
}
