package org.glavo.oruto.platform.win32.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import java.lang.foreign.*;
import java.util.*;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.win32.internal.Win32XInputParser.*;

/// Mailbox-timed XInput polling with packet suppression and motor deadlines.
@NotNullByDefault
final class Win32Controllers implements ControllerCapability {
    /// Push-driven non-XInput controllers.
    final Win32RawInputHID hid = new Win32RawInputHID();
    /// Private mailbox timer.
    static final long TIMER = 0x5849;
    /// Event-loop owner.
    private final Win32EventLoop loop;
    /// Timer destination.
    private final MemorySegment mailbox;
    /// Scratch space for the current packet.
    private final MemorySegment state;
    /// Motor and battery scratch.
    private final MemorySegment command;
    /// Last received packet for each user.
    private final MemorySegment[] history = new MemorySegment[4];
    /// Live identities.
    private final @Nullable ControllerInfo[] devices = new ControllerInfo[4];
    /// Motor deadlines.
    private final long[] stop = new long[4];
    /// Next battery query.
    private final long[] refresh = new long[4];
    /// Optional system runtime.
    private @Nullable Win32XInput api;
    /// Active listener.
    private @Nullable ControllerListener listener;
    /// System GameInput availability for diagnostics.
    final boolean gameInputPresent = Win32GameInputProbe.isRuntimePresent();

    /// Allocates packet storage for the mailbox lifetime.
    Win32Controllers(Win32EventLoop loop, MemorySegment mailbox, Arena arena) {
        this.loop = loop;
        this.mailbox = mailbox;
        state = arena.allocate(16, 4);
        command = arena.allocate(4, 4);
        for (int i = 0; i < 4; i++) history[i] = arena.allocate(16, 4);
    }

    /// Snapshot in slot order.
    @Override public @Unmodifiable List<ControllerInfo> connectedControllers() {
        var result = new ArrayList<ControllerInfo>();
        for (@Nullable var slot : devices) if (slot != null) result.add(slot);
        hid.collect(result);
        return List.copyOf(result);
    }

    /// Starts or retires the sole polling timer.
    @Override public void setListener(@Nullable ControllerListener next) {
        if (!loop.isPlatformThread()) throw new IllegalStateException("Wrong controller thread");
        if (next != null) {
            loop.requireOpen();
            if (api == null) api = Win32XInput.load();
            if (api != null && listener == null && Call.SetTimer.exactLong(mailbox, TIMER, 16, MemorySegment.NULL) == 0)
                throw new IllegalStateException("Cannot start controller timer");
        } else if (listener != null) {
            if (!hid.stop()) loop.report(new IllegalStateException("Cannot remove Raw Input gamepad registrations"));
            if (api != null) Call.KillTimer.exactInt(mailbox, TIMER);
            for (int i = 0; i < 4; i++) {
                if (stop[i] != 0) setRumble(i, 0, 0, 0);
                devices[i] = null;
                stop[i] = 0;
            }
        }
        listener = next;
        if (next != null) hid.start(mailbox, next);
    }

    /// Applies one motor command on the event thread.
    @Override public boolean setRumble(long id, float low, float high, int duration) {
        if (!loop.isPlatformThread()) throw new IllegalStateException("Wrong controller thread");
        low = ControllerCapability.strength(low, duration);
        high = ControllerCapability.strength(high, duration);
        if (api == null || id < 0 || id >= 4 || devices[(int) id] == null) return false;
        command.set(JAVA_SHORT, 0, (short) Math.round(low * 65535));
        command.set(JAVA_SHORT, 2, (short) Math.round(high * 65535));
        if (!api.write((int) id, command)) return false;
        stop[(int) id] = duration == 0 ? 0 : System.nanoTime() + duration * 1_000_000L;
        return true;
    }

    /// Dispatches WM_TIMER on the window thread.
    void poll() {
        if (api == null || listener == null) return;
        long now = System.nanoTime();
        for (int i = 0; i < 4 && listener != null; i++) {
            if (!api.read(i, state)) {
                if (devices[i] != null) {
                    stop[i] = 0;
                    devices[i] = null;
                    listener.onDisconnected(i);
                }
                continue;
            }
            if (stop[i] != 0 && now - stop[i] >= 0) setRumble(i, 0, 0, 0);
            boolean first = devices[i] == null;
            if (first) {
                history[i].fill((byte) 0);
                refresh[i] = now;
                var style = ControllerGlyphStyle.infer(0, 0, "XInput",
                        SteamVirtualGamepadDetector.isSteamDeckEnvironment(System.getenv("SteamDeck")));
                devices[i] = new ControllerInfo(i, "XInput " + (i + 1), 0, 0, "", ControllerKind.GAMEPAD,
                        style, true, false, false, -1, false, "xinput");
                listener.onConnected(devices[i]);
            }
            if (listener != null && now - refresh[i] >= 0) {
                refresh[i] = now + 5_000_000_000L;
                if (api.battery(i, command)) {
                    var status = battery(command);
                    if (status.batteryPercent() != devices[i].batteryPercent()) {
                        devices[i] = devices[i].withBattery(status.batteryPercent(), status.charging());
                        listener.onBatteryChanged(i, status.batteryPercent(), status.charging());
                    }
                }
            }
            if (listener != null && (first || packet(state) != packet(history[i]))) diff(i, now);
        }
    }

    /// Emits only normalized transitions.
    private void diff(int slot, long now) {
        var previous = history[slot];
        for (var button : GamepadButton.values()) {
            boolean down = pressed(state, button);
            if (listener != null && down != pressed(previous, button)) listener.onButtonChanged(slot, button, down, now);
        }
        for (var axis : GamepadAxis.values()) {
            float value = axis(state, axis);
            if (listener != null && value != axis(previous, axis)) listener.onAxisChanged(slot, axis, value, now);
        }
        previous.copyFrom(state);
    }
}
