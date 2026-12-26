package org.glavo.oruto.platform.xdg.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.xdg.internal.dbus.*;
import org.glavo.oruto.spi.host.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import static org.glavo.oruto.platform.xdg.internal.dbus.DbusValue.s;

/// Event-driven system bus subscription. The session bus is reserved for desktop portals.
@NotNullByDefault
public final class XdgPower implements SystemPowerCapability {
    /// Linux power supply root.
    private static final Path ROOT = Path.of("/sys/class/power_supply");
    /// D-Bus property service.
    private static final String PROPERTIES = "org.freedesktop.DBus.Properties";
    /// Profile service name.
    private static final String PROFILES = "net.hadess.PowerProfiles";
    /// Platform dispatch.
    private final Executor ui;
    /// Native subscription lifetime.
    private @Nullable DbusConnection bus;
    /// Current recipient.
    private volatile @Nullable Consumer<SystemPowerState> listener;
    /// Last known snapshot.
    private volatile SystemPowerState state = SystemPowerState.UNKNOWN;
    /// Active profile.
    private volatile @Nullable String profile;
    /// Invalidates pending asynchronous connection attempts.
    private volatile long generation;

    /// No connection until first subscription.
    public XdgPower(Executor ui) { this.ui = ui; }

    /// Reads sysfs on demand when detached.
    @Override public SystemPowerState currentPowerState() {
        return listener == null ? SysfsPowerParser.parse(ROOT, profile) : state;
    }

    /// Closing the private connection revokes all match rules, including pending ones.
    @Override public synchronized void setListener(@Nullable Consumer<SystemPowerState> next) {
        if (next == null) {
            generation++;
            listener = null;
            profile = null;
            if (bus != null) bus.close();
            bus = null;
        } else if (listener != null) listener = next;
        else {
            state = currentPowerState();
            listener = next;
            long id = ++generation;
            Thread.startVirtualThread(() -> connect(id));
        }
    }

    /// Connects away from the platform writer and rejects stale connections.
    private void connect(long id) {
        @Nullable String address = System.getenv("DBUS_SYSTEM_BUS_ADDRESS");
        try {
            var connection = DbusConnection.connect(address == null ? "unix:path=/run/dbus/system_bus_socket" : address);
            synchronized (this) {
                if (id != generation) { connection.close(); return; }
                bus = connection;
            }
            String match = "type='signal',interface='" + PROPERTIES + "',member='PropertiesChanged',arg0='";
            for (String iface : java.util.List.of(PROFILES, "org.freedesktop.UPower.Device")) {
                connection.addSignalListener(match + iface + "'", message -> {
                    if (id != generation || !PROPERTIES.equals(message.iface()) || !"PropertiesChanged".equals(message.member())
                            || message.body().isEmpty() || !message.body().getFirst().signature().equals("s") || !iface.equals(message.body().getFirst().text())) return;
                    if (iface.equals(PROFILES)) readProfile(connection, id);
                    else update(id, null);
                });
            }
            readProfile(connection, id);
        } catch (IOException | RuntimeException unavailable) { /* Sysfs remains available without a system bus. */ }
    }

    /// Obtains power-saver status independently of UPower device notifications.
    private void readProfile(DbusConnection connection, long id) {
        connection.call(PROFILES, "/net/hadess/PowerProfiles", PROPERTIES, "Get", s(PROFILES), s("ActiveProfile"))
                .thenAccept(reply -> {
                    if (reply.type() == 2 && reply.body().size() == 1) update(id, reply.body().getFirst().unwrap().text());
                });
    }

    /// Only deliver distinct snapshots on the owning event loop.
    private void update(long id, @Nullable String value) {
        if (id != generation) return;
        ui.execute(() -> {
            if (id != generation || listener == null) return;
            if (value != null) profile = value;
            var next = SysfsPowerParser.parse(ROOT, profile);
            if (!next.equals(state)) listener.accept(state = next);
        });
    }
}
