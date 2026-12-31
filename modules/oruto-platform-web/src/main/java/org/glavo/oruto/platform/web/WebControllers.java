package org.glavo.oruto.platform.web;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.web.internal.net.Connection;
import org.glavo.oruto.spi.controller.*;
import java.util.*;

/// Per-session browser controller hub. Device indices are local to each tab.
@NotNullByDefault
final class WebControllers implements ControllerCapability {
    /// W3C standard ordering. Analog triggers occupy slots six and seven.
    private static final @Nullable GamepadButton @Unmodifiable [] BUTTONS = {
            GamepadButton.SOUTH, GamepadButton.EAST, GamepadButton.WEST, GamepadButton.NORTH,
            GamepadButton.LEFT_SHOULDER, GamepadButton.RIGHT_SHOULDER, null,
            null, GamepadButton.BACK, GamepadButton.START,
            GamepadButton.LEFT_STICK, GamepadButton.RIGHT_STICK, GamepadButton.DPAD_UP,
            GamepadButton.DPAD_DOWN, GamepadButton.DPAD_LEFT, GamepadButton.DPAD_RIGHT, GamepadButton.GUIDE};
    /// Connected interactive tabs.
    private final Set<Connection> peers = new HashSet<>();
    /// Public ids mapped to tab-specific hardware.
    private final Map<Long, Pad> devices = new LinkedHashMap<>();
    /// Input subscriber.
    private @Nullable ControllerListener listener;
    /// Negative ids avoid collisions with native XInput slots.
    private long sequence;

    /// Per-device diff history.
    @NotNullByDefault
    private record Pad(Connection peer, int index, ControllerInfo info, boolean[] buttons, float[] axes) {}

    /// Registers an interactive peer after hello.
    void join(Connection peer) {
        if (peer.role() == WebMirrorRole.INTERACTIVE && peers.add(peer) && listener != null) watch(peer, true);
    }

    /// Drops all hardware associated with a closed socket.
    void leave(Connection peer) {
        peers.remove(peer);
        for (var pad : List.copyOf(devices.values())) if (pad.peer == peer) remove(pad);
    }

    /// Removes before notification so snapshots are current.
    private void remove(Pad pad) {
        if (devices.remove(pad.info.id()) != null && listener != null) listener.onDisconnected(pad.info.id());
    }

    /// Enables sampling only when subscribed.
    private static void watch(Connection peer, boolean enabled) {
        peer.text(Wire.message("controller_watch", 0, "enabled", enabled));
    }

    /// Current devices across tabs.
    @Override public @Unmodifiable List<ControllerInfo> connectedControllers() {
        return devices.values().stream().map(Pad::info).toList();
    }

    /// Stops browser loops immediately on unsubscribe.
    @Override public void setListener(@Nullable ControllerListener next) {
        boolean changed = (listener == null) != (next == null);
        listener = next;
        if (next == null) devices.clear();
        if (changed) for (var peer : peers) watch(peer, next != null);
    }

    /// Addresses only the tab owning this actuator.
    @Override public boolean setRumble(long id, float low, float high, int duration) {
        low = ControllerCapability.strength(low, duration);
        high = ControllerCapability.strength(high, duration);
        @Nullable var device = devices.get(id);
        if (device == null || !device.info.hasRumble()) return false;
        device.peer.text(Wire.message("controller_rumble", 0, "id", device.index, "low", low, "high", high, "durationMs", duration));
        return true;
    }

    /// Accepts analog buttons or boolean snapshots.
    private static float value(List<?> values, int index) {
        if (index >= values.size()) return 0;
        var v = values.get(index);
        if (v instanceof Number n && Float.isFinite(n.floatValue())) return Math.clamp(n.floatValue(), -1f, 1f);
        return Boolean.TRUE.equals(v) ? 1 : 0;
    }

    /// Processes a complete state on the host loop.
    void receive(Connection peer, Wire wire) {
        if (listener == null || !peers.contains(peer)) return;
        int index = wire.integer("id");
        if (index < 0 || index >= 32) return;
        @Nullable Pad pad = null;
        for (var candidate : devices.values()) if (candidate.peer == peer && candidate.index == index) pad = candidate;
        if (wire.type().equals("controller_connected")) {
            if (pad != null || !wire.text("mapping", "standard").equals("standard")) return;
            String name = wire.text("name", "Gamepad");
            var info = new ControllerInfo(--sequence, name, 0, 0, "", ControllerKind.GAMEPAD,
                    ControllerGlyphStyle.infer(0, 0, name, false),
                    wire.flag("hasRumble"), false, false, -1, false, "web");
            devices.put(info.id(), new Pad(peer, index, info, new boolean[17], new float[6]));
            listener.onConnected(info);
        } else if (pad != null && wire.type().equals("controller_disconnected")) remove(pad);
        else if (pad != null && wire.type().equals("controller_state")
                && wire.fields().get("buttons") instanceof List<?> buttons && wire.fields().get("axes") instanceof List<?> axes) {
            long now = System.nanoTime();
            for (int i = 0; i < 17 && listener != null; i++) {
                if (BUTTONS[i] == null) continue;
                boolean down = value(buttons, i) >= .5f;
                if (down != pad.buttons[i]) {
                    pad.buttons[i] = down;
                    listener.onButtonChanged(pad.info.id(), BUTTONS[i], down, now);
                }
            }
            for (var axis : GamepadAxis.values()) {
                int i = axis.ordinal();
                float v = i < 4 ? value(axes, i) : Math.max(0, value(buttons, i + 2));
                if (listener != null && v != pad.axes[i]) {
                    pad.axes[i] = v;
                    listener.onAxisChanged(pad.info.id(), axis, v, now);
                }
            }
        }
    }
}
