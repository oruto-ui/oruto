package cloud.oruto.platform.macos;

import org.jetbrains.annotations.*;
import cloud.oruto.spi.host.*;
import cloud.oruto.platform.macos.internal.MacosPowerParser;
import java.lang.foreign.MemorySegment;
import java.util.function.Consumer;
import static cloud.oruto.platform.macos.internal.MacosObjc.*;
import static java.lang.foreign.MemorySegment.NULL;

/// IOKit battery snapshot and low-power notifications.
@NotNullByDefault
@SuppressWarnings("try")
final class MacosPower implements SystemPowerCapability {
    /// Owner of the notification target.
    private final MacosPlatformHost host;
    /// Installed platform callback.
    private @Nullable Consumer<SystemPowerState> listener;
    /// Last delivered state.
    private SystemPowerState last = SystemPowerState.UNKNOWN;

    /// Defers native observation until requested.
    MacosPower(MacosPlatformHost host) { this.host = host; }

    /// Reads the internal battery, ignoring attached accessory batteries.
    @Override public SystemPowerState currentPowerState() {
        try (var scope = pool()) {
            var process = ptr(cls("NSProcessInfo"), "processInfo");
            boolean saver = (byte) msg("bp", process, "respondsToSelector:", sel("isLowPowerModeEnabled")) != 0
                    && flag(process, "isLowPowerModeEnabled");
            var info = (MemorySegment) call("IOPSCopyPowerSourcesInfo");
            if (info.address() == 0) return new SystemPowerState(PowerSource.UNKNOWN, -1, false, saver);
            try {
                var list = (MemorySegment) call("IOPSCopyPowerSourcesList", info);
                if (list.address() == 0) return new SystemPowerState(PowerSource.UNKNOWN, -1, false, saver);
                try {
                    for (long i = 0; i < number(list, "count"); i++) {
                        var source = msg("pl", list, "objectAtIndex:", i);
                        var desc = (MemorySegment) call("IOPSGetPowerSourceDescription", info, source);
                        if (desc.address() == 0) continue;
                        var type = ptr(desc, "objectForKey:", str("Type"));
                        if (type.address() != 0 && !text(type).equals("InternalBattery")) continue;
                        var state = ptr(desc, "objectForKey:", str("Power Source State"));
                        var current = ptr(desc, "objectForKey:", str("Current Capacity"));
                        var max = ptr(desc, "objectForKey:", str("Max Capacity"));
                        var charging = ptr(desc, "objectForKey:", str("Is Charging"));
                        return MacosPowerParser.parse(text(state), current.address() == 0 ? -1 : (int) number(current, "integerValue"),
                                (int) number(max, "integerValue"), flag(charging, "boolValue"), saver);
                    }
                    return MacosPowerParser.parse(null, -1, -1, false, saver);
                } finally { call("CFRelease", list); }
            } finally { call("CFRelease", info); }
        }
    }

    /// Adds and removes only this notification on the shared target.
    @Override public void setListener(@Nullable Consumer<SystemPowerState> next) {
        if ((listener == null) != (next == null)) {
            var center = ptr(cls("NSNotificationCenter"), "defaultCenter");
            var name = notificationName("NSProcessInfoPowerStateDidChangeNotification");
            if (next != null) {
                last = currentPowerState();
                send(center, "addObserver:selector:name:object:", host.screenObserver, sel("powerChanged:"), name, NULL);
            } else send(center, "removeObserver:name:object:", host.screenObserver, name, NULL);
        }
        listener = next;
    }

    /// Main-loop delivery suppresses redundant snapshots.
    void refresh() {
        if (listener == null) return;
        var next = currentPowerState();
        if (!next.equals(last)) listener.accept(last = next);
    }
}
