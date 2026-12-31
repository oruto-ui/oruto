package org.glavo.oruto.platform.xdg.internal.portal;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.platform.xdg.internal.dbus.DbusConnection;
import org.glavo.oruto.platform.xdg.internal.dbus.DbusMessage;
import org.glavo.oruto.platform.xdg.internal.dbus.DbusValue;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.host.SystemAppearanceCapability;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.platform.xdg.internal.dbus.DbusValue.s;
import static org.glavo.oruto.platform.xdg.internal.portal.PortalFileDialog.DESKTOP;
import static org.glavo.oruto.platform.xdg.internal.portal.PortalFileDialog.SERVICE;

/// Live desktop preferences delivered on the owning event loop.
@NotNullByDefault
public final class PortalAppearance implements SystemAppearanceCapability {
    /// Portal settings API.
    private static final String SETTINGS = "org.freedesktop.portal.Settings";
    /// Standardized appearance keys.
    private static final String APPEARANCE = "org.freedesktop.appearance";
    /// Optional animation preference.
    private static final String GNOME = "org.gnome.desktop.interface";
    /// Serializes preference updates with other host events.
    private final Executor executor;
    /// Most recent platform snapshot.
    private volatile SystemAppearance current = SystemAppearance.DEFAULT;
    /// Optional listener on the platform thread.
    private @Nullable Consumer<SystemAppearance> listener;
    /// Unique owner of the settings service.
    private volatile @Nullable String sender;

    /// Subscribes before resolving the portal owner and reading the initial preferences.
    public PortalAppearance(@Nullable DbusConnection bus, Executor executor) {
        this.executor = executor;
        if (bus == null) return;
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
            read(bus, APPEARANCE, "color-scheme", "ReadOne");
            read(bus, APPEARANCE, "contrast", "ReadOne");
            read(bus, APPEARANCE, "accent-color", "ReadOne");
            read(bus, GNOME, "enable-animations", "ReadOne");
            read(bus, GNOME, "text-scaling-factor", "ReadOne");
        });
    }

    /// Tracks portal desktop service restarts so SettingChanged remains bound across unique-name changes.
    private void ownerChanged(DbusMessage signal) {
        var body = signal.body();
        if (signal.sender().equals("org.freedesktop.DBus") && signal.member().equals("NameOwnerChanged")
                && body.size() == 3 && SERVICE.equals(body.get(0).text()) && body.get(2).signature().equals("s")) {
            String nextOwner = body.get(2).text();
            sender = nextOwner.isEmpty() ? null : nextOwner;
        }
    }

    /// Legacy Read wraps its result in an extra variant.
    private void read(DbusConnection bus, String group, String key, String method) {
        bus.call(SERVICE, DESKTOP, SETTINGS, method, s(group), s(key)).thenAccept(reply -> {
            if (method.equals("ReadOne") && reply.errorName().equals("org.freedesktop.DBus.Error.UnknownMethod")) {
                read(bus, group, key, "Read");
            } else if (reply.type() == 2 && reply.body().size() == 1) {
                sender = reply.sender();
                update(group, key, reply.body().getFirst().unwrap().unwrap());
            }
        });
    }

    /// Ignores unrelated bus traffic.
    private void changed(DbusMessage signal) {
        var body = signal.body();
        if (signal.sender().equals(sender) && signal.path().equals(DESKTOP)
                && signal.iface().equals(SETTINGS) && signal.member().equals("SettingChanged")
                && body.size() == 3 && body.get(0).signature().equals("s") && body.get(1).signature().equals("s")
                && body.get(2).signature().equals("v")) {
            update(body.get(0).text(), body.get(1).text(), body.get(2).unwrap());
        }
    }

    /// Updates only the field addressed by a supported setting.
    private void update(String group, String key, DbusValue value) {
        executor.execute(() -> {
            ColorScheme scheme = current.colorScheme();
            boolean contrast = current.highContrast();
            boolean reduced = current.reducedMotion();
            @Nullable Color accent = current.accentColor();
            float textScale = current.textScale();
            if (APPEARANCE.equals(group) && value.signature().equals("u")) {
                boolean enabled = value.number().intValue() == 1;
                if ("color-scheme".equals(key)) scheme = enabled ? ColorScheme.DARK : ColorScheme.LIGHT;
                else if ("contrast".equals(key)) contrast = enabled;
                else return;
            } else if (APPEARANCE.equals(group) && "accent-color".equals(key) && value.signature().equals("(ddd)")) {
                accent = parseAccentColor(value);
            } else if (GNOME.equals(group) && "enable-animations".equals(key) && value.signature().equals("b")) {
                reduced = !value.bool();
            } else if (GNOME.equals(group) && "text-scaling-factor".equals(key) && value.signature().equals("d")) {
                textScale = SystemAppearance.clampTextScale((float) value.number().doubleValue());
            } else return;
            var next = new SystemAppearance(scheme, contrast, reduced, accent, textScale, true, false);
            if (next.equals(current)) return;
            current = next;
            if (listener != null) listener.accept(next);
        });
    }

    /// Parses the freedesktop `(ddd)` sRGB accent tuple, returning null for out-of-range values.
    private static @Nullable Color parseAccentColor(DbusValue value) {
        var items = value.items();
        if (items.size() != 3) return null;
        double r = items.get(0).number().doubleValue();
        double g = items.get(1).number().doubleValue();
        double b = items.get(2).number().doubleValue();
        if (!Double.isFinite(r) || !Double.isFinite(g) || !Double.isFinite(b)
                || r < 0.0 || r > 1.0 || g < 0.0 || g > 1.0 || b < 0.0 || b > 1.0) {
            return null;
        }
        return Color.srgb((float) r, (float) g, (float) b);
    }

    /// Defaults to light until a preference is available.
    @Override public SystemAppearance currentAppearance() { return current; }

    /// Replaces the platform-thread observer.
    @Override public void setListener(@Nullable Consumer<SystemAppearance> listener) { this.listener = listener; }
}
