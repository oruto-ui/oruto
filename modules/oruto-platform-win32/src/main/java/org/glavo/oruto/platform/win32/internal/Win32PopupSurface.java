package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.base.geometry.IntPoint;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.win32.PopupPositioner;
import org.glavo.oruto.spi.ime.IMEAnchor;
import org.glavo.oruto.spi.ime.IMEEvent;
import org.glavo.oruto.spi.ime.IMEInputCapability;
import org.glavo.oruto.spi.ime.IMEInputMode;
import org.glavo.oruto.spi.ime.IMEInputOptions;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupSurface;
import java.lang.foreign.Arena;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.platform.win32.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/// Owned tool window positioned in physical monitor coordinates.
@NotNullByDefault
final class Win32PopupSurface extends Win32Surface implements PopupSurface {
    /// Reference coordinate system.
    private final Win32WindowSurface owner;
    /// Bridges IME requests from the non-activating popup to its activated owner HWND.
    private final Win32PopupIME popupIme;
    /// Current logical placement request.
    private PopupAnchor anchor;

    /// Creates WS_POPUP with WS_EX_TOOLWINDOW and WS_EX_NOACTIVATE directly at target monitor bounds.
    Win32PopupSurface(Win32WindowSurface owner, PopupAnchor anchor, Size size) {
        super(owner.loop, createPopupHandle(owner, anchor, size));
        this.owner = owner;
        this.popupIme = new Win32PopupIME(owner, this);
        this.anchor = anchor;
        // Request compact native rounded corners and drop shadow on Windows 11 (ignored on Windows 10).
        @Nullable var frameStyle = queryCapability(org.glavo.oruto.spi.surface.WindowFrameStyleCapability.class);
        if (frameStyle != null) {
            frameStyle.setCornerPreference(org.glavo.oruto.spi.surface.WindowCornerPreference.ROUND_SMALL);
        }
        owner.popups.add(this);
        try {
            if (IsWindowVisible.number(owner.hwnd) != 0) ShowWindow.number(hwnd, 4);
        } catch (Throwable failure) {
            close();
            throw failure;
        }
    }

    /// Computes initial physical monitor bounds before HWND creation to avoid secondary-monitor DPI jumps.
    private static java.lang.foreign.MemorySegment createPopupHandle(Win32WindowSurface owner, PopupAnchor anchor, Size size) {
        var rect = computeBounds(owner, anchor, size);
        return owner.loop.createHandle(0x08000080, 0x80000000, "", rect.x(), rect.y(), rect.width(), rect.height(), owner.hwnd);
    }

    /// Computes physical popup bounds clamped to the owner's monitor work area.
    private static IntRect computeBounds(Win32WindowSurface owner, PopupAnchor anchor, Size logicalSize) {
        try (var temp = Arena.ofConfined()) {
            var point = temp.allocate(8, 4);
            ClientToScreen.check(owner.hwnd, point);
            var origin = new IntPoint(point.get(JAVA_INT, 0), point.get(JAVA_INT, 4));
            var monitor = MonitorFromWindow.handle(owner.hwnd, 2);
            var info = temp.allocate(40, 4);
            info.set(JAVA_INT, 0, 40);
            GetMonitorInfoW.check(monitor, info);
            int x = info.get(JAVA_INT, 20);
            int y = info.get(JAVA_INT, 24);
            var work = new IntRect(x, y, info.get(JAVA_INT, 28) - x, info.get(JAVA_INT, 32) - y);
            return PopupPositioner.position(anchor, logicalSize, owner.metrics().scaleFactor(), origin, work);
        }
    }

    /// Current logical placement request.
    @Override
    public PopupAnchor anchor() {
        return anchor;
    }

    /// Chooses the owner's nearest monitor, flips and clamps against its physical work area.
    @Override
    public void reposition(PopupAnchor anchor, Size logicalSize) {
        requireLive();
        var rect = computeBounds(owner, anchor, logicalSize);
        this.anchor = anchor;
        SetWindowPos.check(hwnd, NULL, rect.x(), rect.y(), rect.width(), rect.height(), 0x14);
    }

    /// Exposes a bridge targeting the owner HWND where OS IME messages arrive.
    @Override
    IMEInputCapability imeCapability() {
        return popupIme;
    }

    /// Stops participating in the owner's visibility and close cascade.
    @Override
    void detachOwned() {
        owner.popups.remove(this);
    }

    /// Routes popup IME state and candidate anchors onto the activated owner HWND.
    @NotNullByDefault
    private static final class Win32PopupIME implements IMEInputCapability {
        /// Activated owner receiving OS `WM_IME_*` messages.
        private final Win32WindowSurface owner;
        /// Non-activating popup owning the focused text input.
        private final Win32PopupSurface popup;

        /// Connects [popup] IME calls to [owner].
        Win32PopupIME(Win32WindowSurface owner, Win32PopupSurface popup) {
            this.owner = owner;
            this.popup = popup;
        }

        /// Activates or deactivates the owner IMM32 context for the popup editor.
        @Override
        public void setActive(boolean active, IMEInputMode mode) {
            if (!owner.isLive()) return;
            owner.imeCapability().setActive(active, mode);
        }

        /// Activates or deactivates the owner IMM32 context with full input options.
        @Override
        public void setActive(boolean active, IMEInputOptions options) {
            if (!owner.isLive()) return;
            owner.imeCapability().setActive(active, options);
        }

        /// Translates popup-relative caret and clause bounds into owner logical coordinates.
        @Override
        public void updateAnchor(IMEAnchor anchor) {
            if (!owner.isLive() || !popup.isLive()) return;
            try (var temp = Arena.ofConfined()) {
                var popupOrigin = temp.allocate(8, 4);
                var ownerOrigin = temp.allocate(8, 4);
                ClientToScreen.check(popup.hwnd, popupOrigin);
                ClientToScreen.check(owner.hwnd, ownerOrigin);
                float ownerScale = owner.metrics().scaleFactor();
                float ratio = popup.metrics().scaleFactor() / ownerScale;
                float dx = (popupOrigin.get(JAVA_INT, 0) - ownerOrigin.get(JAVA_INT, 0)) / ownerScale;
                float dy = (popupOrigin.get(JAVA_INT, 4) - ownerOrigin.get(JAVA_INT, 4)) / ownerScale;
                var translated = new IMEAnchor(
                        translateRect(anchor.targetClauseLogical(), dx, dy, ratio),
                        translateRect(anchor.caretLogical(), dx, dy, ratio),
                        anchor.orientation());
                owner.imeCapability().updateAnchor(translated);
            }
        }

        /// Cancels active composition on the owner IMM32 context.
        @Override
        public void cancelComposition() {
            if (!owner.isLive()) return;
            owner.imeCapability().cancelComposition();
        }

        /// Installs or clears the composition listener on the owner IMM32 context.
        @Override
        public void setListener(@Nullable Consumer<IMEEvent> listener) {
            if (!owner.isLive()) return;
            owner.imeCapability().setListener(listener);
        }

        /// Scales and offsets a non-empty popup-local rectangle into owner logical coordinates.
        private static Rect translateRect(Rect rect, float dx, float dy, float scaleRatio) {
            if (rect.isEmpty()) return rect;
            return new Rect(rect.x() * scaleRatio + dx, rect.y() * scaleRatio + dy,
                    rect.width() * scaleRatio, rect.height() * scaleRatio);
        }
    }
}
