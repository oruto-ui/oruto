package org.glavo.oruto.platform.sdl3.internal;

import java.lang.foreign.Arena;
import java.util.function.Consumer;
import org.glavo.oruto.spi.host.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/// SDL power snapshots refreshed on demand and on focus return.
@NotNullByDefault
public final class Sdl3Power implements SystemPowerCapability {
    /// Host for native queries.
    private final Sdl3PlatformHost host;
    /// Last known snapshot.
    private SystemPowerState last = SystemPowerState.UNKNOWN;
    /// Change receiver.
    private @Nullable Consumer<SystemPowerState> listener;

    /// Creates a power accessor without scheduling a poll timer.
    Sdl3Power(Sdl3PlatformHost host) { this.host = host; }

    /// Maps SDL_PowerState and optional remaining charge.
    public static SystemPowerState power(int state, int percent) {
        int charge = percent >= 0 && percent <= 100 ? percent : -1;
        return switch (state) {
            case 1 -> new SystemPowerState(PowerSource.BATTERY, charge, false, false);
            case 2 -> new SystemPowerState(PowerSource.NO_BATTERY, -1, false, false);
            case 3, 4 -> new SystemPowerState(PowerSource.AC_LINE, charge, state == 3, false);
            default -> SystemPowerState.UNKNOWN;
        };
    }

    /// Reads the current battery state.
    @Override public SystemPowerState currentPowerState() {
        host.checkOpen();
        try (var a = Arena.ofConfined()) {
            var percent = a.allocate(JAVA_INT);
            return power(host.sdl.getPowerInfo(NULL, percent), percent.get(JAVA_INT, 0));
        }
    }

    /// Captures a baseline when listening begins.
    @Override public void setListener(@Nullable Consumer<SystemPowerState> listener) {
        if (listener != null) last = currentPowerState();
        this.listener = listener;
    }

    /// Notifies only on a changed reading.
    void refresh() {
        if (listener == null) return;
        var next = currentPowerState();
        if (!next.equals(last)) listener.accept(last = next);
    }
}
