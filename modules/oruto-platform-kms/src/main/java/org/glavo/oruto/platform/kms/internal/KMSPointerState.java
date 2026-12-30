package org.glavo.oruto.platform.kms.internal;

import org.glavo.oruto.spi.surface.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.spi.surface.HostPointerAction.*;

/// Mouse and independent seat-wide contacts in logical surface coordinates.
@NotNullByDefault
public final class KMSPointerState {
    /// Rightmost representable position.
    private final float maxX;
    /// Bottommost representable position.
    private final float maxY;
    /// Most recent sample for each active contact.
    private final Map<Integer, HostPointerEvent> touches = new HashMap<>();
    /// Mouse position along the horizontal axis.
    private float x;
    /// Mouse position along the vertical axis.
    private float y;
    /// Held mouse buttons.
    private int buttons;

    /// Starts the pointer at the center of the logical viewport.
    public KMSPointerState(float width, float height) {
        maxX = Math.nextDown(width);
        maxY = Math.nextDown(height);
        x = width / 2;
        y = height / 2;
    }

    /// Moves by logical deltas.
    public HostPointerEvent relative(double dx, double dy, int mods) {
        return absolute(x + dx, y + dy, mods);
    }

    /// Constrains the mouse to the half-open viewport.
    public HostPointerEvent absolute(double px, double py, int mods) {
        x = Math.clamp((float) px, 0, maxX);
        y = Math.clamp((float) py, 0, maxY);
        return mouse(MOVE, 0, 0, 0, mods);
    }

    /// Converts evdev mouse buttons to host bit masks.
    public HostPointerEvent button(int code, boolean down, int mods) {
        int bit = code >= 0x110 && code <= 0x114 ? 1 << (code - 0x110) : 0;
        buttons = down ? buttons | bit : buttons & ~bit;
        return mouse(down ? DOWN : UP, bit, 0, 0, mods);
    }

    /// One conventional fifteen-degree wheel detent moves 48 logical pixels.
    public HostPointerEvent scroll(double dx, double dy, int mods) {
        return scroll(dx, dy, mods, 1);
    }

    /// Converts the legacy libinput axis source, preserving unknown older devices.
    public HostPointerEvent scroll(double dx, double dy, int mods, int axisSource) {
        var source = switch (axisSource) {
            case 1, 4 -> HostScrollSource.WHEEL;
            case 2 -> HostScrollSource.TRACKPAD;
            case 3 -> HostScrollSource.CONTINUOUS;
            default -> HostScrollSource.UNKNOWN;
        };
        boolean precise = source == HostScrollSource.TRACKPAD || source == HostScrollSource.CONTINUOUS;
        return new HostPointerEvent(1, HostPointerKind.MOUSE, SCROLL, x, y, (float) (dx * 3.2), (float) (dy * 3.2),
                0, buttons, mods, System.nanoTime(), source, precise ? HostScrollPhase.CHANGED : HostScrollPhase.NONE,
                precise, false);
    }

    /// Captures a mouse transition.
    private HostPointerEvent mouse(HostPointerAction action, int button, float dx, float dy, int mods) {
        return new HostPointerEvent(1, HostPointerKind.MOUSE, action, x, y, dx, dy, button, buttons, mods, System.nanoTime());
    }

    /// Ends a contact at its last known position and ignores orphaned transitions.
    public @Nullable HostPointerEvent touch(int slot, HostPointerAction action, double px, double py, int mods) {
        @Nullable var previous = touches.get(slot);
        if (slot < 0 || previous == null && action != DOWN) return null;
        boolean end = action == UP || action == CANCEL;
        var event = new HostPointerEvent(slot + 2, HostPointerKind.TOUCH, action,
                end ? previous.logicalX() : Math.clamp((float) px, 0, maxX),
                end ? previous.logicalY() : Math.clamp((float) py, 0, maxY),
                0, 0, action == MOVE ? 0 : 1, end ? 0 : 1, mods, System.nanoTime());
        if (end) touches.remove(slot);
        else touches.put(slot, event);
        return event;
    }

    /// Cancels held buttons and contacts when a seat is suspended.
    void cancel(SurfaceEventListener listener) {
        if (buttons != 0) {
            buttons = 0;
            listener.onPointerEvent(mouse(CANCEL, 0, 0, 0, 0));
        }
        for (int slot : List.copyOf(touches.keySet()))
            listener.onPointerEvent(Objects.requireNonNull(touch(slot, CANCEL, 0, 0, 0)));
    }
}
