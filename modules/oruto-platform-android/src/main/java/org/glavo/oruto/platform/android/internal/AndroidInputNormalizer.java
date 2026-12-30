package org.glavo.oruto.platform.android.internal;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.glavo.oruto.spi.surface.HostPointerAction;
import org.glavo.oruto.spi.surface.HostPointerEvent;
import org.glavo.oruto.spi.surface.HostPointerKind;
import org.glavo.oruto.spi.surface.HostScrollPhase;
import org.glavo.oruto.spi.surface.HostScrollSource;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Converts Android `MotionEvent` batches into normalized logical [HostPointerEvent] streams.
@NotNullByDefault
public final class AndroidInputNormalizer {
    /// Android `AMOTION_EVENT_ACTION_DOWN`.
    public static final int ACTION_DOWN = 0;
    /// Android `AMOTION_EVENT_ACTION_UP`.
    public static final int ACTION_UP = 1;
    /// Android `AMOTION_EVENT_ACTION_MOVE`.
    public static final int ACTION_MOVE = 2;
    /// Android `AMOTION_EVENT_ACTION_CANCEL`.
    public static final int ACTION_CANCEL = 3;
    /// Android `AMOTION_EVENT_ACTION_POINTER_DOWN`.
    public static final int ACTION_POINTER_DOWN = 5;
    /// Android `AMOTION_EVENT_ACTION_POINTER_UP`.
    public static final int ACTION_POINTER_UP = 6;
    /// Android `AMOTION_EVENT_ACTION_HOVER_MOVE`.
    public static final int ACTION_HOVER_MOVE = 7;
    /// Android `AMOTION_EVENT_ACTION_SCROLL`.
    public static final int ACTION_SCROLL = 8;
    /// Android `AMOTION_EVENT_ACTION_HOVER_ENTER`.
    public static final int ACTION_HOVER_ENTER = 9;
    /// Android `AMOTION_EVENT_ACTION_HOVER_EXIT`.
    public static final int ACTION_HOVER_EXIT = 10;

    /// Android `AMOTION_EVENT_TOOL_TYPE_STYLUS`.
    public static final int TOOL_TYPE_STYLUS = 2;
    /// Android `AMOTION_EVENT_TOOL_TYPE_MOUSE`.
    public static final int TOOL_TYPE_MOUSE = 3;
    /// Android `AMOTION_EVENT_TOOL_TYPE_ERASER`.
    public static final int TOOL_TYPE_ERASER = 4;

    /// Standard logical scroll distance per wheel notch.
    private static final float WHEEL_STEP_LOGICAL = 48f;

    /// Last delivered position, kind and pressure per active contact id.
    private final Map<Integer, ActivePointer> activePointers = new LinkedHashMap<>();

    /// Tracked state for an active pointer contact.
    @NotNullByDefault
    private record ActivePointer(HostPointerKind kind, float x, float y, float pressure, int buttonsMask) {}

    /// Creates an empty normalizer with no active pointers.
    public AndroidInputNormalizer() {}

    /// Reports whether an Android motion event source originates from a rotary encoder or digital crown.
    public static boolean isRotaryEncoder(int inputSource) {
        return (inputSource & AndroidControllers.SOURCE_ROTARY_ENCODER) == AndroidControllers.SOURCE_ROTARY_ENCODER;
    }

    /// Normalizes a single Android `MotionEvent` batch into zero or more [HostPointerEvent]s.
    public @Unmodifiable List<HostPointerEvent> normalize(
            int actionMasked, int actionIndex, int pointerCount,
            int[] pointerIds, int[] toolTypes, float[] xs, float[] ys, float[] pressures,
            float scrollX, float scrollY, int buttonState, int metaState,
            long eventTimeNanos, float scaleFactor) {
        if (pointerCount <= 0 && actionMasked != ACTION_CANCEL) return List.of();
        int count = Math.min(pointerCount,
                Math.min(pointerIds.length, Math.min(toolTypes.length, Math.min(xs.length, ys.length))));
        float scale = Float.isFinite(scaleFactor) && scaleFactor > 0 ? scaleFactor : 1f;
        int modifiers = AndroidKeyMapper.mapModifiers(metaState);
        int mappedButtons = mapButtonState(buttonState);

        return switch (actionMasked) {
            case ACTION_DOWN, ACTION_POINTER_DOWN -> {
                int idx = Math.clamp(actionIndex, 0, Math.max(0, count - 1));
                if (count == 0) yield List.of();
                yield List.of(emitDown(idx, pointerIds, toolTypes, xs, ys, pressures,
                        mappedButtons, modifiers, eventTimeNanos, scale));
            }
            case ACTION_UP, ACTION_POINTER_UP -> {
                int idx = Math.clamp(actionIndex, 0, Math.max(0, count - 1));
                if (count == 0) yield List.of();
                yield List.of(emitUp(idx, pointerIds, toolTypes, xs, ys,
                        mappedButtons, modifiers, eventTimeNanos, scale));
            }
            case ACTION_MOVE -> emitMove(count, pointerIds, toolTypes, xs, ys, pressures,
                    mappedButtons, modifiers, eventTimeNanos, scale);
            case ACTION_CANCEL -> emitCancel(count, pointerIds, toolTypes, xs, ys, modifiers, eventTimeNanos, scale);
            case ACTION_HOVER_MOVE -> {
                if (count == 0) yield List.of();
                int idx = Math.clamp(actionIndex, 0, count - 1);
                yield List.of(hoverEvent(idx, HostPointerAction.MOVE, pointerIds, toolTypes, xs, ys,
                        modifiers, eventTimeNanos, scale));
            }
            case ACTION_HOVER_ENTER -> {
                if (count == 0) yield List.of();
                int idx = Math.clamp(actionIndex, 0, count - 1);
                yield List.of(hoverEvent(idx, HostPointerAction.ENTER, pointerIds, toolTypes, xs, ys,
                        modifiers, eventTimeNanos, scale));
            }
            case ACTION_HOVER_EXIT -> {
                if (count == 0) yield List.of();
                int idx = Math.clamp(actionIndex, 0, count - 1);
                yield List.of(hoverEvent(idx, HostPointerAction.LEAVE, pointerIds, toolTypes, xs, ys,
                        modifiers, eventTimeNanos, scale));
            }
            case ACTION_SCROLL -> {
                if (count == 0) yield List.of();
                int idx = Math.clamp(actionIndex, 0, count - 1);
                var kind = mapKind(toolTypes[idx]);
                float lx = xs[idx] / scale;
                float ly = ys[idx] / scale;
                yield List.of(new HostPointerEvent(
                        pointerIds[idx], kind, HostPointerAction.SCROLL, lx, ly,
                        scrollX * WHEEL_STEP_LOGICAL, -scrollY * WHEEL_STEP_LOGICAL,
                        0, mappedButtons, modifiers, eventTimeNanos,
                        HostScrollSource.WHEEL, HostScrollPhase.NONE, false, false));
            }
            default -> List.of();
        };
    }

    /// Emits a cancel event for every currently tracked pointer and clears state.
    public @Unmodifiable List<HostPointerEvent> cancelAll(long eventTimeNanos) {
        if (activePointers.isEmpty()) return List.of();
        var events = new ArrayList<HostPointerEvent>(activePointers.size());
        for (var entry : activePointers.entrySet()) {
            var p = entry.getValue();
            events.add(new HostPointerEvent(entry.getKey(), p.kind(), HostPointerAction.CANCEL,
                    p.x(), p.y(), 0, 0, 0, 0, 0, eventTimeNanos));
        }
        activePointers.clear();
        return List.copyOf(events);
    }

    /// Records and emits a single pointer contact transition.
    private HostPointerEvent emitDown(int idx, int[] pointerIds, int[] toolTypes, float[] xs, float[] ys,
                                      float[] pressures, int mappedButtons, int modifiers,
                                      long eventTimeNanos, float scale) {
        int id = pointerIds[idx];
        var kind = mapKind(toolTypes[idx]);
        float lx = xs[idx] / scale;
        float ly = ys[idx] / scale;
        float pressure = idx < pressures.length ? pressures[idx] : 1f;
        int buttons = kind == HostPointerKind.MOUSE && mappedButtons != 0 ? mappedButtons : (mappedButtons | 1);
        int button = kind == HostPointerKind.MOUSE && mappedButtons != 0 ? Integer.lowestOneBit(mappedButtons) : 1;
        activePointers.put(id, new ActivePointer(kind, lx, ly, pressure, buttons));
        return new HostPointerEvent(id, kind, HostPointerAction.DOWN, lx, ly, 0, 0, button, buttons,
                modifiers, eventTimeNanos);
    }

    /// Releases and emits a single pointer contact transition.
    private HostPointerEvent emitUp(int idx, int[] pointerIds, int[] toolTypes, float[] xs, float[] ys,
                                    int mappedButtons, int modifiers, long eventTimeNanos, float scale) {
        int id = pointerIds[idx];
        var previous = activePointers.remove(id);
        var kind = previous != null ? previous.kind() : mapKind(toolTypes[idx]);
        float lx = xs[idx] / scale;
        float ly = ys[idx] / scale;
        int releasedButton = previous != null && previous.buttonsMask() != 0
                ? Integer.lowestOneBit(previous.buttonsMask()) : 1;
        return new HostPointerEvent(id, kind, HostPointerAction.UP, lx, ly, 0, 0,
                releasedButton, mappedButtons, modifiers, eventTimeNanos);
    }

    /// Emits move updates only for active pointers whose position, pressure or buttons changed.
    private @Unmodifiable List<HostPointerEvent> emitMove(
            int count, int[] pointerIds, int[] toolTypes, float[] xs, float[] ys, float[] pressures,
            int mappedButtons, int modifiers, long eventTimeNanos, float scale) {
        var events = new ArrayList<HostPointerEvent>(count);
        for (int i = 0; i < count; i++) {
            int id = pointerIds[i];
            var kind = mapKind(toolTypes[i]);
            float lx = xs[i] / scale;
            float ly = ys[i] / scale;
            float pressure = i < pressures.length ? pressures[i] : 1f;
            int buttons = kind == HostPointerKind.MOUSE ? mappedButtons : (mappedButtons | 1);
            var previous = activePointers.get(id);
            if (previous != null && previous.x() == lx && previous.y() == ly
                    && previous.pressure() == pressure && previous.buttonsMask() == buttons) {
                continue;
            }
            activePointers.put(id, new ActivePointer(kind, lx, ly, pressure, buttons));
            events.add(new HostPointerEvent(id, kind, HostPointerAction.MOVE, lx, ly, 0, 0,
                    0, buttons, modifiers, eventTimeNanos));
        }
        return events.isEmpty() ? List.of() : List.copyOf(events);
    }

    /// Emits cancel events for tracked pointers or the supplied batch if tracking is empty.
    private @Unmodifiable List<HostPointerEvent> emitCancel(
            int count, int[] pointerIds, int[] toolTypes, float[] xs, float[] ys,
            int modifiers, long eventTimeNanos, float scale) {
        if (!activePointers.isEmpty()) {
            var events = new ArrayList<HostPointerEvent>(activePointers.size());
            for (var entry : activePointers.entrySet()) {
                var p = entry.getValue();
                events.add(new HostPointerEvent(entry.getKey(), p.kind(), HostPointerAction.CANCEL,
                        p.x(), p.y(), 0, 0, 0, 0, modifiers, eventTimeNanos));
            }
            activePointers.clear();
            return List.copyOf(events);
        }
        if (count == 0) return List.of();
        var events = new ArrayList<HostPointerEvent>(count);
        for (int i = 0; i < count; i++) {
            events.add(new HostPointerEvent(pointerIds[i], mapKind(toolTypes[i]), HostPointerAction.CANCEL,
                    xs[i] / scale, ys[i] / scale, 0, 0, 0, 0, modifiers, eventTimeNanos));
        }
        return List.copyOf(events);
    }

    /// Creates a zero-button hover sample.
    private static HostPointerEvent hoverEvent(int idx, HostPointerAction action, int[] pointerIds, int[] toolTypes,
                                               float[] xs, float[] ys, int modifiers, long eventTimeNanos, float scale) {
        return new HostPointerEvent(pointerIds[idx], mapKind(toolTypes[idx]), action,
                xs[idx] / scale, ys[idx] / scale, 0, 0, 0, 0, modifiers, eventTimeNanos);
    }

    /// Maps Android `AMOTION_EVENT_TOOL_TYPE_*` constants to [HostPointerKind].
    public static HostPointerKind mapKind(int toolType) {
        return switch (toolType) {
            case TOOL_TYPE_STYLUS, TOOL_TYPE_ERASER -> HostPointerKind.PEN;
            case TOOL_TYPE_MOUSE -> HostPointerKind.MOUSE;
            default -> HostPointerKind.TOUCH;
        };
    }

    /// Maps Android `AMOTION_EVENT_BUTTON_*` bits (including stylus barrel buttons) into host button bits.
    public static int mapButtonState(int buttonState) {
        int mask = buttonState & 0x1F;
        if ((buttonState & 32) != 0) mask |= 2; // STYLUS_PRIMARY -> secondary button
        if ((buttonState & 64) != 0) mask |= 4; // STYLUS_SECONDARY -> tertiary button
        return mask;
    }

    /// Returns the last pressure recorded for [pointerId], or 0 if inactive.
    public float lastPressure(int pointerId) {
        var pointer = activePointers.get(pointerId);
        return pointer == null ? 0f : pointer.pressure();
    }
}
