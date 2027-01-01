package org.glavo.oruto.platform.macos;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import org.glavo.oruto.nativeinput.controller.*;
import java.lang.foreign.MemorySegment;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.oruto.platform.macos.internal.MacOSObjc.*;
import static org.glavo.oruto.platform.macos.internal.MacOSControllerMapper.*;

/// AppKit-thread sampling of extended profiles, dormant without devices.
@NotNullByDefault
final class MacOSControllers implements ControllerCapability, AutoCloseable {
    /// Notifications can originate outside the AppKit thread.
    private static final Map<Long, MacOSControllers> ROUTES = new ConcurrentHashMap<>();
    /// Owner of the run loop.
    private final MacOSPlatformHost host;
    /// Retained controllers keyed by native identity.
    private final Map<Long, Pad> pads = new LinkedHashMap<>();
    /// Active subscriber.
    private @Nullable ControllerListener listener;
    /// Observer and sampling timer.
    private MemorySegment observer = NULL, timer = NULL;
    /// Stable public identities.
    private long sequence;
    /// Rejects subscriptions after shutdown.
    private boolean closed;

    /// Does not touch the framework before subscription.
    MacOSControllers(MacOSPlatformHost host) { this.host = host; }

    /// Requires a controller class that can enumerate connected devices.
    static boolean isSupported() { return responds(cls("GCController"), "controllers"); }

    /// Guards notification and timer callbacks.
    static void callback(long receiver, boolean tick) {
        @Nullable var service = ROUTES.get(receiver);
        if (service == null) return;
        try {
            if (tick) service.sample();
            else service.host.loop.post(() -> {
                try { service.scan(); } catch (Throwable error) { service.host.report(error); }
            });
        } catch (Throwable error) { service.host.report(error); }
    }

    /// Current extended profiles.
    @Override public @Unmodifiable List<ControllerInfo> connectedControllers() {
        return pads.values().stream().map(p -> p.info).toList();
    }

    /// No CoreHaptics backend.
    @Override public boolean setRumble(long id, float low, float high, int duration) {
        ControllerCapability.strength(low, duration);
        ControllerCapability.strength(high, duration);
        return false;
    }

    /// Installs hotplug observers only for an active subscriber.
    @Override public void setListener(@Nullable ControllerListener next) {
        if (!host.loop.isPlatformThread() || closed && next != null) throw new IllegalStateException();
        listener = next;
        if (next == null) {
            if (observer.address() == 0) return;
            ROUTES.remove(observer.address());
            send(ptr(cls("NSNotificationCenter"), "defaultCenter"), "removeObserver:", observer);
            for (var pad : pads.values()) send(pad.device, "release");
            pads.clear();
            updateTimer();
            send(observer, "release");
            observer = NULL;
        } else if (observer.address() == 0) {
            observer = ptr(cls("OrutoControllerObserver"), "new");
            ROUTES.put(observer.address(), this);
            var center = ptr(cls("NSNotificationCenter"), "defaultCenter");
            send(center, "addObserver:selector:name:object:", observer, sel("controllerConnected:"),
                    notificationName("GCControllerDidConnectNotification"), NULL);
            send(center, "addObserver:selector:name:object:", observer, sel("controllerDisconnected:"),
                    notificationName("GCControllerDidDisconnectNotification"), NULL);
            scan();
        }
    }

    /// Runs only while extended profiles are present.
    private void updateTimer() {
        if (pads.isEmpty() && timer.address() != 0) {
            send(timer, "invalidate");
            send(timer, "release");
            timer = NULL;
        } else if (!pads.isEmpty() && timer.address() == 0) {
            timer = ptr((MemorySegment) msg("pdpppb", cls("NSTimer"),
                    "scheduledTimerWithTimeInterval:target:selector:userInfo:repeats:",
                    .016, observer, sel("controllerTick:"), NULL, (byte) 1), "retain");
        }
    }

    /// Reconciles devices using a fresh framework snapshot.
    private void scan() {
        if (listener == null) return;
        var missing = new HashSet<>(pads.keySet());
        var devices = optional(cls("GCController"), "controllers");
        long count = number(devices, "count");
        try {
            for (long i = 0; i < count && listener != null; i++) {
                var device = (MemorySegment) msg("pl", devices, "objectAtIndex:", i);
                if (missing.remove(device.address()) || optional(device, "extendedGamepad").address() == 0) continue;
                var pad = new Pad(++sequence, device);
                pads.put(device.address(), pad);
                listener.onConnected(pad.info);
            }
            for (long key : missing) {
                if (listener == null) break;
                var pad = pads.remove(key);
                send(pad.device, "release");
                listener.onDisconnected(pad.info.id());
            }
        } finally { updateTimer(); }
    }

    /// Samples all devices at one monotonic timestamp.
    private void sample() {
        long now = System.nanoTime();
        for (var pad : List.copyOf(pads.values())) {
            if (listener == null) break;
            pad.read(now, listener, () -> this.listener == listener);
        }
    }

    /// Returns nil for properties introduced by later SDKs.
    private static MemorySegment optional(MemorySegment object, String key) {
        return responds(object, key) ? ptr(object, key) : NULL;
    }

    /// Positional order through GUIDE.
    private static final String @Unmodifiable [] KEYS = {"buttonA", "buttonB", "buttonX", "buttonY",
            "up", "down", "left", "right", "leftShoulder", "rightShoulder", "leftThumbstickButton",
            "rightThumbstickButton", "buttonOptions", "buttonMenu", "buttonHome"};

    /// A retained controller and borrowed profile elements.
    @NotNullByDefault
    private static final class Pad {
        /// Lifetime owner of input elements.
        final MemorySegment device;
        /// Cached button and axis endpoints.
        final MemorySegment[] buttons = new MemorySegment[KEYS.length], axes = new MemorySegment[6];
        /// State comparison.
        final ControllerTransitions transitions;
        /// Latest identity and battery.
        ControllerInfo info;
        /// Battery sampling deadline.
        long refresh;

        /// Resolves optional controls once per connection.
        Pad(long id, MemorySegment controller) {
            var profile = ptr(controller, "extendedGamepad");
            var dpad = ptr(profile, "dpad");
            for (int i = 0; i < KEYS.length; i++)
                buttons[i] = optional(i >= 4 && i < 8 ? dpad : profile, KEYS[i]);
            for (int i = 0; i < 2; i++) {
                var stick = ptr(profile, i == 0 ? "leftThumbstick" : "rightThumbstick");
                axes[i * 2] = ptr(stick, "xAxis");
                axes[i * 2 + 1] = ptr(stick, "yAxis");
                axes[4 + i] = ptr(profile, i == 0 ? "leftTrigger" : "rightTrigger");
            }
            String vendor = text(optional(controller, "vendorName"));
            String category = text(optional(controller, "productCategory"));
            transitions = new ControllerTransitions(id);
            info = new ControllerInfo(id, vendor.isBlank() ? category : vendor, 0, 0, "",
                    ControllerKind.GAMEPAD,
                    inferGlyphStyle(vendor, category), false, false, false, -1, false, "gccontroller");
            device = ptr(controller, "retain");
            battery(System.nanoTime());
        }

        /// Refreshes battery metadata when supported.
        void battery(long now) {
            var source = optional(device, "battery");
            if (source.address() != 0) info = info.withBattery(batteryPercent(floatVal(source, "batteryLevel")),
                    isCharging(number(source, "batteryState")));
            refresh = now + 5_000_000_000L;
        }

        /// Holds the device across reentrant listener removal and stops immediately if unbound.
        void read(long now, ControllerListener listener, java.util.function.BooleanSupplier active) {
            ptr(device, "retain");
            try {
                var keys = GamepadButton.values();
                for (int i = 0; i < buttons.length; i++) {
                    if (!active.getAsBoolean()) return;
                    transitions.button(keys[i], flag(buttons[i], "isPressed"), now, listener);
                }
                for (var axis : GamepadAxis.values()) {
                    if (!active.getAsBoolean()) return;
                    float value = floatVal(axes[axis.ordinal()], "value");
                    transitions.axis(axis, axis == GamepadAxis.LEFT_Y || axis == GamepadAxis.RIGHT_Y
                            ? normalizeStickY(value) : value, now, listener);
                }
                if (active.getAsBoolean() && now - refresh >= 0) {
                    var old = info;
                    battery(now);
                    if (!old.equals(info)) listener.onBatteryChanged(info.id(), info.batteryPercent(), info.charging());
                }
            } finally { send(device, "release"); }
        }
    }

    /// Detaches all callbacks.
    @Override public void close() { setListener(null); closed = true; }
}
