package org.glavo.oruto.core.host;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import java.util.*;
import java.util.function.LongSupplier;

/// Synchronous controller injection driven by the host clock.
@NotNullByDefault
@SuppressWarnings("exports")
public final class VirtualControllerCapability implements ControllerCapability {
    /// Last accepted motor command.
    @NotNullByDefault public record Rumble(float lowFrequency, float highFrequency, int durationMillis) {}
    /// Connected devices in insertion order.
    private final Map<Long, ControllerInfo> devices = new LinkedHashMap<>();
    /// Motor commands retained for inspection.
    private final Map<Long, Rumble> motors = new HashMap<>();
    /// Event time source.
    private final LongSupplier clock;
    /// Active subscriber.
    private @Nullable ControllerListener listener;

    /// Uses a deterministic time supplier.
    public VirtualControllerCapability(LongSupplier clock) { this.clock = Objects.requireNonNull(clock); }
    /// Current devices.
    @Override public @Unmodifiable List<ControllerInfo> connectedControllers() { return List.copyOf(devices.values()); }
    /// Whether the virtual host is observing input.
    public boolean hasListener() { return listener != null; }
    /// Releases motor state on unsubscribe.
    @Override public void setListener(@Nullable ControllerListener listener) {
        this.listener = listener;
        if (listener == null) motors.clear();
    }
    /// Adds a unique device.
    public void connect(ControllerInfo info) {
        if (devices.putIfAbsent(info.id(), info) != null) throw new IllegalArgumentException("Duplicate controller");
        if (listener != null) listener.onConnected(info);
    }
    /// Removes a device and its motor state.
    public void disconnect(long id) {
        motors.remove(id);
        if (devices.remove(id) != null && listener != null) listener.onDisconnected(id);
    }
    /// Injects a button press.
    public void pressButton(long id, GamepadButton button) { button(id, button, true); }
    /// Injects a release.
    public void releaseButton(long id, GamepadButton button) { button(id, button, false); }
    /// Ignores samples from disconnected devices.
    private void button(long id, GamepadButton button, boolean pressed) {
        if (devices.containsKey(id) && listener != null) listener.onButtonChanged(id, button, pressed, clock.getAsLong());
    }
    /// Injects a normalized axis.
    public void setAxis(long id, GamepadAxis axis, float value) {
        if (!Float.isFinite(value) || value > 1 || value < (axis.ordinal() < 4 ? -1 : 0))
            throw new IllegalArgumentException("Invalid axis");
        if (devices.containsKey(id) && listener != null) listener.onAxisChanged(id, axis, value, clock.getAsLong());
    }
    /// Injects a single semantic press.
    public void emitNavigationAction(long id, UiNavigationAction action) { emitNavigationAction(id, action, false); }
    /// Injects a semantic press or repeat.
    public void emitNavigationAction(long id, UiNavigationAction action, boolean repeat) {
        if (devices.containsKey(id) && listener != null) listener.onNavigationAction(id, action, repeat, clock.getAsLong());
    }
    /// Last accepted motor command.
    public @Nullable Rumble lastRumble(long id) { return motors.get(id); }
    /// Records an available device's motor request.
    @Override public boolean setRumble(long id, float low, float high, int duration) {
        var request = new Rumble(ControllerCapability.strength(low, duration), ControllerCapability.strength(high, duration), duration);
        @Nullable var info = devices.get(id);
        if (info == null || !info.hasRumble()) return false;
        motors.put(id, request);
        return true;
    }
}
