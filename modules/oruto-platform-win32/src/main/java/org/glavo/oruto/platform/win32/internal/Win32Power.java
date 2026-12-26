package org.glavo.oruto.platform.win32.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.*;
import java.lang.foreign.Arena;
import java.util.function.Consumer;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// WM_POWERBROADCAST observer on a top-level window.
@NotNullByDefault
final class Win32Power implements SystemPowerCapability {
    /// Platform owner.
    private final Win32EventLoop loop;
    /// Optional subscriber.
    private @Nullable Consumer<SystemPowerState> listener;
    /// Last observed snapshot.
    private SystemPowerState state = SystemPowerState.UNKNOWN;

    /// No HWND is created until subscription.
    Win32Power(Win32EventLoop loop) { this.loop = loop; }

    /// Reads the current snapshot without starting a watcher.
    @Override public SystemPowerState currentPowerState() {
        try (var a = Arena.ofConfined()) {
            var p = a.allocate(12, 4);
            if (Call.GetSystemPowerStatus.number(p) == 0) return SystemPowerState.UNKNOWN;
            return Win32PowerParser.parse(p.get(JAVA_BYTE, 0), p.get(JAVA_BYTE, 1), p.get(JAVA_BYTE, 2), p.get(JAVA_BYTE, 3));
        }
    }

    /// Shares the display monitor while subscribed.
    @Override public void setListener(@Nullable Consumer<SystemPowerState> next) {
        loop.checkOwner();
        if (next != null) {
            loop.requireOpen();
            loop.monitorPower(true);
            state = currentPowerState();
        } else if (listener != null) loop.monitorPower(false);
        listener = next;
    }

    /// Coalesces duplicate broadcasts.
    void refresh() {
        if (listener == null) return;
        var next = currentPowerState();
        if (!next.equals(state)) listener.accept(state = next);
    }
}
