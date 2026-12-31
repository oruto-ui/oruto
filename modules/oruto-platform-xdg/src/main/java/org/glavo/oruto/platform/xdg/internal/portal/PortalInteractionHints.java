package org.glavo.oruto.platform.xdg.internal.portal;

import java.time.Duration;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.glavo.oruto.platform.xdg.internal.dbus.DbusConnection;
import org.glavo.oruto.platform.xdg.internal.dbus.DbusMessage;
import org.glavo.oruto.platform.xdg.internal.dbus.DbusValue;
import org.glavo.oruto.spi.host.InteractionHints;
import org.glavo.oruto.spi.host.InteractionHintsCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.platform.xdg.internal.dbus.DbusValue.s;
import static org.glavo.oruto.platform.xdg.internal.portal.PortalFileDialog.DESKTOP;
import static org.glavo.oruto.platform.xdg.internal.portal.PortalFileDialog.SERVICE;

/// Live desktop interaction hints read via XDG Desktop Portal settings and Wayland `repeat_info`.
@NotNullByDefault
public final class PortalInteractionHints implements InteractionHintsCapability {
    /// Portal settings interface name.
    private static final String SETTINGS = "org.freedesktop.portal.Settings";
    /// GNOME mouse preference namespace.
    public static final String MOUSE_GROUP = "org.gnome.desktop.peripherals.mouse";
    /// GNOME interface preference namespace.
    public static final String INTERFACE_GROUP = "org.gnome.desktop.interface";
    /// GNOME keyboard preference namespace.
    public static final String KEYBOARD_GROUP = "org.gnome.desktop.peripherals.keyboard";

    /// Intermediate blink state combining `cursor-blink` and `cursor-blink-time`.
    @NotNullByDefault
    public record BlinkState(boolean enabled, int cycleMillis) {
        /// Initial disabled state preserving zero idle cost until both portal settings are known.
        public static final BlinkState UNKNOWN = new BlinkState(false, 0);

        /// Computes the effective caret blink half-period (`Duration.ZERO` when disabled or nonpositive).
        public Duration halfPeriod() {
            return enabled && cycleMillis > 0 ? Duration.ofMillis(Math.max(1L, cycleMillis / 2L)) : Duration.ZERO;
        }
    }

    /// Result of applying a single portal setting entry.
    @NotNullByDefault
    public record UpdateResult(InteractionHints hints, BlinkState blink) {}

    /// Serializes preference updates onto the platform event loop.
    private final Executor executor;
    /// Latest observed interaction hints snapshot.
    private volatile InteractionHints current = InteractionHints.DEFAULT;
    /// Tracked caret blink state across `cursor-blink` and `cursor-blink-time`.
    private BlinkState blink = BlinkState.UNKNOWN;
    /// Optional platform-thread observer.
    private @Nullable Consumer<InteractionHints> listener;
    /// Unique D-Bus name owning the settings portal.
    private volatile @Nullable String sender;

    /// Subscribes to portal `SettingChanged` signals and reads initial interaction settings without polling.
    public PortalInteractionHints(@Nullable DbusConnection bus, Executor executor) {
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
            read(bus, MOUSE_GROUP, "double-click", "ReadOne");
            read(bus, MOUSE_GROUP, "drag-threshold", "ReadOne");
            read(bus, INTERFACE_GROUP, "cursor-blink", "ReadOne");
            read(bus, INTERFACE_GROUP, "cursor-blink-time", "ReadOne");
            read(bus, KEYBOARD_GROUP, "delay", "ReadOne");
            read(bus, KEYBOARD_GROUP, "repeat-interval", "ReadOne");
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

    /// Queries a portal setting using `ReadOne`, falling back to legacy `Read`.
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

    /// Handles `SettingChanged` signals emitted by the active portal owner.
    private void changed(DbusMessage signal) {
        var body = signal.body();
        if (signal.sender().equals(sender) && signal.path().equals(DESKTOP)
                && signal.iface().equals(SETTINGS) && signal.member().equals("SettingChanged")
                && body.size() == 3 && body.get(0).signature().equals("s") && body.get(1).signature().equals("s")
                && body.get(2).signature().equals("v")) {
            update(body.get(0).text(), body.get(1).text(), body.get(2).unwrap());
        }
    }

    /// Applies a single Wayland `wl_keyboard::repeat_info(rate, delay)` event on the platform thread.
    public void updateKeyboardRepeat(int ratePerSecond, int delayMillis) {
        executor.execute(() -> {
            var next = applyWaylandRepeatInfo(current, ratePerSecond, delayMillis);
            if (!next.equals(current)) {
                current = next;
                if (listener != null) listener.accept(next);
            }
        });
    }

    /// Pure-Java mapping for Wayland `wl_keyboard::repeat_info(rate, delay)`.
    public static InteractionHints applyWaylandRepeatInfo(InteractionHints base, int ratePerSecond, int delayMillis) {
        Duration delay = delayMillis > 0 ? Duration.ofMillis(delayMillis) : base.keyRepeatDelay();
        Duration interval = ratePerSecond > 0
                ? Duration.ofMillis(Math.max(1L, Math.round(1000.0 / ratePerSecond)))
                : base.keyRepeatInterval();
        return base.withKeyRepeatDelay(delay).withKeyRepeatInterval(interval);
    }

    /// Pure-Java parser applying one XDG portal setting value onto {@code base} and {@code blink}.
    public static UpdateResult applySetting(InteractionHints base, BlinkState blink,
                                            String group, String key, DbusValue value) {
        String sig = value.signature();
        if (MOUSE_GROUP.equals(group) && (sig.equals("i") || sig.equals("u"))) {
            int n = value.number().intValue();
            if ("double-click".equals(key) && n > 0) {
                return new UpdateResult(base.withDoubleClickInterval(
                        InteractionHints.clampDoubleClickInterval(Duration.ofMillis(n))), blink);
            }
            if ("drag-threshold".equals(key) && n >= 0) {
                return new UpdateResult(base.withMouseDragDistanceDp(n), blink);
            }
        } else if (INTERFACE_GROUP.equals(group)) {
            if ("cursor-blink".equals(key) && sig.equals("b")) {
                var nextBlink = new BlinkState(value.bool(), blink.cycleMillis());
                return new UpdateResult(base.withCaretBlinkInterval(nextBlink.halfPeriod()), nextBlink);
            }
            if ("cursor-blink-time".equals(key) && (sig.equals("i") || sig.equals("u"))) {
                var nextBlink = new BlinkState(blink.enabled(), Math.max(0, value.number().intValue()));
                return new UpdateResult(base.withCaretBlinkInterval(nextBlink.halfPeriod()), nextBlink);
            }
        } else if (KEYBOARD_GROUP.equals(group) && (sig.equals("u") || sig.equals("i"))) {
            int n = value.number().intValue();
            if ("delay".equals(key) && n > 0) {
                return new UpdateResult(base.withKeyRepeatDelay(Duration.ofMillis(n)), blink);
            }
            if ("repeat-interval".equals(key) && n > 0) {
                return new UpdateResult(base.withKeyRepeatInterval(Duration.ofMillis(n)), blink);
            }
        }
        return new UpdateResult(base, blink);
    }

    /// Dispatches a decoded portal setting change onto the owning event loop.
    private void update(String group, String key, DbusValue value) {
        executor.execute(() -> {
            var updated = applySetting(current, blink, group, key, value);
            blink = updated.blink();
            if (updated.hints().equals(current)) return;
            current = updated.hints();
            if (listener != null) listener.accept(updated.hints());
        });
    }

    /// Returns the latest observed interaction hints.
    @Override
    public InteractionHints currentHints() {
        return current;
    }

    /// Replaces or clears the platform-thread observer.
    @Override
    public void setListener(@Nullable Consumer<InteractionHints> listener) {
        this.listener = listener;
    }
}
