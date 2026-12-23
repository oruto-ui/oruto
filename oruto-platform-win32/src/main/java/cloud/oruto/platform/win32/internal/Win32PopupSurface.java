package cloud.oruto.platform.win32.internal;

import cloud.oruto.base.geometry.IntPoint;
import cloud.oruto.base.geometry.IntRect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.platform.win32.PopupPositioner;
import cloud.oruto.spi.surface.PopupAnchor;
import cloud.oruto.spi.surface.PopupSurface;
import java.lang.foreign.Arena;
import org.jetbrains.annotations.NotNullByDefault;

import static cloud.oruto.platform.win32.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/// Owned tool window positioned in physical monitor coordinates.
@NotNullByDefault
final class Win32PopupSurface extends Win32Surface implements PopupSurface {
    /// Reference coordinate system.
    private final Win32WindowSurface owner;
    /// Current logical placement request.
    private PopupAnchor anchor;

    /// Creates WS_POPUP with WS_EX_TOOLWINDOW and preserves hidden owner visibility.
    Win32PopupSurface(Win32WindowSurface owner, PopupAnchor anchor, Size size) {
        super(owner.loop, owner.loop.createHandle(0x80, 0x80000000, "", 0, 0, 1, 1, owner.hwnd));
        this.owner = owner;
        this.anchor = anchor;
        owner.popups.add(this);
        try {
            reposition(anchor, size);
            if (IsWindowVisible.number(owner.hwnd) != 0) ShowWindow.number(hwnd, 4);
        } catch (Throwable failure) {
            close();
            throw failure;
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
            var rect = PopupPositioner.position(anchor, logicalSize, owner.metrics().scaleFactor(), origin, work);
            this.anchor = anchor;
            SetWindowPos.check(hwnd, NULL, rect.x(), rect.y(), rect.width(), rect.height(), 0x14);
        }
    }

    /// Stops participating in the owner's visibility and close cascade.
    @Override
    void detachOwned() {
        owner.popups.remove(this);
    }
}
