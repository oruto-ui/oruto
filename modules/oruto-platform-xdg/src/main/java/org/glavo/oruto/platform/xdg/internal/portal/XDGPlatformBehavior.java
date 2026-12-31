package org.glavo.oruto.platform.xdg.internal.portal;

import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.glavo.oruto.platform.xdg.internal.dbus.DbusConnection;
import org.glavo.oruto.platform.xdg.internal.dbus.DbusMessage;
import org.glavo.oruto.platform.xdg.internal.dbus.DbusValue;
import org.glavo.oruto.spi.host.ItemActivationPolicy;
import org.glavo.oruto.spi.host.PlatformBehavior;
import org.glavo.oruto.spi.host.PlatformBehaviorCapability;
import org.glavo.oruto.spi.host.PlatformFamily;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.platform.xdg.internal.dbus.DbusValue.s;
import static org.glavo.oruto.platform.xdg.internal.portal.PortalFileDialog.DESKTOP;
import static org.glavo.oruto.platform.xdg.internal.portal.PortalFileDialog.SERVICE;

/// Detects GNOME vs. KDE desktop conventions and watches KDE `SingleClick` updates via the settings portal.
@NotNullByDefault
public final class XDGPlatformBehavior implements PlatformBehaviorCapability {
    /// Portal settings interface name.
    private static final String SETTINGS = "org.freedesktop.portal.Settings";
    /// KDE global settings namespace exposed by `xdg-desktop-portal-kde`.
    public static final String KDE_GROUP = "org.kde.kdeglobals.KDE";

    /// Serializes preference notifications onto the platform event loop.
    private final Executor executor;
    /// Current resolved platform behavior snapshot.
    private volatile PlatformBehavior current;
    /// Optional platform-thread observer.
    private @Nullable Consumer<PlatformBehavior> listener;
    /// Unique D-Bus name owning the settings portal.
    private volatile @Nullable String sender;

    /// Initializes desktop behavior from `XDG_CURRENT_DESKTOP` and watches KDE portal updates when applicable.
    public XDGPlatformBehavior(@Nullable DbusConnection bus, Executor executor, @Nullable String desktopEnv) {
        this.executor = executor;
        this.current = PlatformBehavior.fromHostEnvironment("Linux", desktopEnv);
        if (bus == null || current.family() != PlatformFamily.LINUX_KDE) return;
        String ownerRule = "type='signal',sender='org.freedesktop.DBus',interface='org.freedesktop.DBus',"
                + "member='NameOwnerChanged',arg0='" + SERVICE + "'";
        bus.addSignalListener(ownerRule, this::ownerChanged);
        String rule = "type='signal',sender='" + SERVICE + "',interface='" + SETTINGS + "',member='SettingChanged'";
        bus.addSignalListener(rule, this::changed).whenComplete((_, _) -> {
            bus.call("org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus",
                    "GetNameOwner", s(SERVICE)).thenAccept(reply -> {
                if (reply.type() == 2 && !reply.body().isEmpty() && reply.body().getFirst().signature().equals("s")) {
                    sender = reply.body().getFirst().text();
                }
            });
            readSingleClick(bus, "ReadOne");
        });
    }

    /// Updates cached portal owner when the desktop portal restarts.
    private void ownerChanged(DbusMessage signal) {
        var body = signal.body();
        if (signal.sender().equals("org.freedesktop.DBus") && signal.member().equals("NameOwnerChanged")
                && body.size() == 3 && SERVICE.equals(body.get(0).text()) && body.get(2).signature().equals("s")) {
            String nextOwner = body.get(2).text();
            sender = nextOwner.isEmpty() ? null : nextOwner;
        }
    }

    /// Reads KDE `SingleClick` via `ReadOne` with fallback to legacy `Read`.
    private void readSingleClick(DbusConnection bus, String method) {
        bus.call(SERVICE, DESKTOP, SETTINGS, method, s(KDE_GROUP), s("SingleClick")).thenAccept(reply -> {
            if (method.equals("ReadOne") && reply.errorName().equals("org.freedesktop.DBus.Error.UnknownMethod")) {
                readSingleClick(bus, "Read");
            } else if (reply.type() == 2 && reply.body().size() == 1) {
                sender = reply.sender();
                apply(KDE_GROUP, "SingleClick", reply.body().getFirst().unwrap().unwrap());
            }
        });
    }

    /// Handles `SettingChanged` signals emitted by the active portal owner.
    private void changed(DbusMessage signal) {
        var body = signal.body();
        if (signal.sender().equals(sender) && signal.path().equals(DESKTOP)
                && signal.iface().equals(SETTINGS) && signal.member().equals("SettingChanged")
                && body.size() == 3 && body.get(0).signature().equals("s") && body.get(1).signature().equals("s")
                && body.get(2).signature().equals("v")) {
            apply(body.get(0).text(), body.get(1).text(), body.get(2).unwrap());
        }
    }

    /// Pure-Java helper applying a KDE `SingleClick` setting onto {@code base}.
    public static PlatformBehavior applySetting(PlatformBehavior base, String group, String key, DbusValue value) {
        if (KDE_GROUP.equals(group) && "SingleClick".equals(key) && value.signature().equals("b")) {
            return base.withItemActivationPolicy(
                    value.bool() ? ItemActivationPolicy.SINGLE_CLICK : ItemActivationPolicy.DOUBLE_CLICK);
        }
        return base;
    }

    /// Posts updated desktop conventions to the owning event loop when changed.
    private void apply(String group, String key, DbusValue value) {
        executor.execute(() -> {
            var next = applySetting(current, group, key, value);
            if (next.equals(current)) return;
            current = next;
            if (listener != null) listener.accept(next);
        });
    }

    /// Returns the current Linux desktop behavior snapshot.
    @Override
    public PlatformBehavior currentBehavior() {
        return current;
    }

    /// Replaces or clears the platform-thread observer.
    @Override
    public void setListener(@Nullable Consumer<PlatformBehavior> listener) {
        this.listener = listener;
    }
}
