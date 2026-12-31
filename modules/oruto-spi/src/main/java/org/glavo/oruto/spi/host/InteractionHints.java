package org.glavo.oruto.spi.host;

import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable snapshot of host-reported interaction timing, pointer thresholds, and discrete scroll preferences.
@NotNullByDefault
public record InteractionHints(
        Duration doubleClickInterval,
        float mouseDoubleClickDistanceDp,
        float touchDoubleClickDistanceDp,
        float mouseDragDistanceDp,
        float touchDragDistanceDp,
        Duration dragHoldDuration,
        Duration longPressDuration,
        Duration caretBlinkInterval,
        Duration keyRepeatDelay,
        Duration keyRepeatInterval,
        int wheelScrollLines
) {
    /// Minimum accepted double-click interval.
    public static final Duration MIN_DOUBLE_CLICK_INTERVAL = Duration.ofMillis(100);
    /// Maximum accepted double-click interval.
    public static final Duration MAX_DOUBLE_CLICK_INTERVAL = Duration.ofMillis(2000);
    /// Sentinel indicating that one discrete mouse-wheel detent scrolls a viewport page instead of fixed lines.
    public static final int WHEEL_SCROLL_PAGE = -1;
    /// Default interaction hints matching Oruto's built-in gesture and scrolling baselines.
    public static final InteractionHints DEFAULT = new InteractionHints(
            Duration.ofMillis(300),
            12f,
            24f,
            5f,
            8f,
            Duration.ofMillis(500),
            Duration.ofMillis(500),
            Duration.ZERO,
            Duration.ofMillis(420),
            Duration.ofMillis(65),
            3);

    /// Validates all interaction timing, distance, and scroll fields.
    public InteractionHints {
        Objects.requireNonNull(doubleClickInterval, "doubleClickInterval");
        Objects.requireNonNull(dragHoldDuration, "dragHoldDuration");
        Objects.requireNonNull(longPressDuration, "longPressDuration");
        Objects.requireNonNull(caretBlinkInterval, "caretBlinkInterval");
        Objects.requireNonNull(keyRepeatDelay, "keyRepeatDelay");
        Objects.requireNonNull(keyRepeatInterval, "keyRepeatInterval");
        if (doubleClickInterval.compareTo(MIN_DOUBLE_CLICK_INTERVAL) < 0
                || doubleClickInterval.compareTo(MAX_DOUBLE_CLICK_INTERVAL) > 0) {
            throw new IllegalArgumentException("Invalid double-click interval: " + doubleClickInterval);
        }
        checkDistance("mouseDoubleClickDistanceDp", mouseDoubleClickDistanceDp);
        checkDistance("touchDoubleClickDistanceDp", touchDoubleClickDistanceDp);
        checkDistance("mouseDragDistanceDp", mouseDragDistanceDp);
        checkDistance("touchDragDistanceDp", touchDragDistanceDp);
        if (!dragHoldDuration.isPositive()) {
            throw new IllegalArgumentException("dragHoldDuration must be positive: " + dragHoldDuration);
        }
        if (!longPressDuration.isPositive()) {
            throw new IllegalArgumentException("longPressDuration must be positive: " + longPressDuration);
        }
        if (caretBlinkInterval.isNegative()) {
            throw new IllegalArgumentException("caretBlinkInterval must be non-negative: " + caretBlinkInterval);
        }
        if (!keyRepeatDelay.isPositive()) {
            throw new IllegalArgumentException("keyRepeatDelay must be positive: " + keyRepeatDelay);
        }
        if (!keyRepeatInterval.isPositive()) {
            throw new IllegalArgumentException("keyRepeatInterval must be positive: " + keyRepeatInterval);
        }
        if (wheelScrollLines != WHEEL_SCROLL_PAGE && wheelScrollLines < 1) {
            throw new IllegalArgumentException("Invalid wheelScrollLines: " + wheelScrollLines);
        }
    }

    /// Rejects negative or non-finite logical distances.
    private static void checkDistance(String name, float value) {
        if (!Float.isFinite(value) || value < 0f) {
            throw new IllegalArgumentException("Invalid " + name + ": " + value);
        }
    }

    /// Clamps a host-reported double-click interval into {@code [MIN_DOUBLE_CLICK_INTERVAL, MAX_DOUBLE_CLICK_INTERVAL]}.
    public static Duration clampDoubleClickInterval(Duration value) {
        Objects.requireNonNull(value, "value");
        if (!value.isPositive()) return DEFAULT.doubleClickInterval;
        if (value.compareTo(MIN_DOUBLE_CLICK_INTERVAL) < 0) return MIN_DOUBLE_CLICK_INTERVAL;
        if (value.compareTo(MAX_DOUBLE_CLICK_INTERVAL) > 0) return MAX_DOUBLE_CLICK_INTERVAL;
        return value;
    }

    /// Normalizes a host-reported logical distance, falling back when non-finite or negative.
    public static float clampDistanceDp(float value, float fallback) {
        return Float.isFinite(value) && value >= 0f ? value : fallback;
    }

    /// Normalizes a host-reported positive duration, falling back when zero or negative.
    public static Duration clampPositiveDuration(Duration value, Duration fallback) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(fallback, "fallback");
        return value.isPositive() ? value : fallback;
    }

    /// Normalizes a host-reported caret blink interval, treating negative values as solid non-blinking carets.
    public static Duration clampCaretBlinkInterval(Duration value) {
        Objects.requireNonNull(value, "value");
        return value.isNegative() ? Duration.ZERO : value;
    }

    /// Normalizes a host-reported wheel scroll line count, preserving {@link #WHEEL_SCROLL_PAGE}.
    public static int clampWheelScrollLines(int value) {
        if (value == WHEEL_SCROLL_PAGE) return WHEEL_SCROLL_PAGE;
        return value >= 1 ? value : DEFAULT.wheelScrollLines;
    }

    /// Returns {@link Duration#ZERO} when motion is reduced or targeting e-paper; otherwise returns {@link #caretBlinkInterval}.
    public Duration effectiveCaretBlinkInterval(boolean reducedMotion, DisplayMedium medium) {
        Objects.requireNonNull(medium, "medium");
        return reducedMotion || medium == DisplayMedium.E_PAPER ? Duration.ZERO : caretBlinkInterval;
    }

    /// Returns a copy with the supplied double-click interval.
    public InteractionHints withDoubleClickInterval(Duration value) {
        return doubleClickInterval.equals(value) ? this
                : new InteractionHints(value, mouseDoubleClickDistanceDp, touchDoubleClickDistanceDp,
                        mouseDragDistanceDp, touchDragDistanceDp, dragHoldDuration, longPressDuration,
                        caretBlinkInterval, keyRepeatDelay, keyRepeatInterval, wheelScrollLines);
    }

    /// Returns a copy with the supplied mouse double-click distance tolerance in logical units.
    public InteractionHints withMouseDoubleClickDistanceDp(float value) {
        return Float.compare(mouseDoubleClickDistanceDp, value) == 0 ? this
                : new InteractionHints(doubleClickInterval, value, touchDoubleClickDistanceDp,
                        mouseDragDistanceDp, touchDragDistanceDp, dragHoldDuration, longPressDuration,
                        caretBlinkInterval, keyRepeatDelay, keyRepeatInterval, wheelScrollLines);
    }

    /// Returns a copy with the supplied touch double-click distance tolerance in logical units.
    public InteractionHints withTouchDoubleClickDistanceDp(float value) {
        return Float.compare(touchDoubleClickDistanceDp, value) == 0 ? this
                : new InteractionHints(doubleClickInterval, mouseDoubleClickDistanceDp, value,
                        mouseDragDistanceDp, touchDragDistanceDp, dragHoldDuration, longPressDuration,
                        caretBlinkInterval, keyRepeatDelay, keyRepeatInterval, wheelScrollLines);
    }

    /// Returns a copy with the supplied mouse drag threshold in logical units.
    public InteractionHints withMouseDragDistanceDp(float value) {
        return Float.compare(mouseDragDistanceDp, value) == 0 ? this
                : new InteractionHints(doubleClickInterval, mouseDoubleClickDistanceDp, touchDoubleClickDistanceDp,
                        value, touchDragDistanceDp, dragHoldDuration, longPressDuration,
                        caretBlinkInterval, keyRepeatDelay, keyRepeatInterval, wheelScrollLines);
    }

    /// Returns a copy with the supplied touch drag threshold in logical units.
    public InteractionHints withTouchDragDistanceDp(float value) {
        return Float.compare(touchDragDistanceDp, value) == 0 ? this
                : new InteractionHints(doubleClickInterval, mouseDoubleClickDistanceDp, touchDoubleClickDistanceDp,
                        mouseDragDistanceDp, value, dragHoldDuration, longPressDuration,
                        caretBlinkInterval, keyRepeatDelay, keyRepeatInterval, wheelScrollLines);
    }

    /// Returns a copy with the supplied stationary drag hold duration.
    public InteractionHints withDragHoldDuration(Duration value) {
        return dragHoldDuration.equals(value) ? this
                : new InteractionHints(doubleClickInterval, mouseDoubleClickDistanceDp, touchDoubleClickDistanceDp,
                        mouseDragDistanceDp, touchDragDistanceDp, value, longPressDuration,
                        caretBlinkInterval, keyRepeatDelay, keyRepeatInterval, wheelScrollLines);
    }

    /// Returns a copy with the supplied long-press duration.
    public InteractionHints withLongPressDuration(Duration value) {
        return longPressDuration.equals(value) ? this
                : new InteractionHints(doubleClickInterval, mouseDoubleClickDistanceDp, touchDoubleClickDistanceDp,
                        mouseDragDistanceDp, touchDragDistanceDp, dragHoldDuration, value,
                        caretBlinkInterval, keyRepeatDelay, keyRepeatInterval, wheelScrollLines);
    }

    /// Returns a copy with the supplied caret blink interval (`Duration.ZERO` means solid non-blinking caret).
    public InteractionHints withCaretBlinkInterval(Duration value) {
        return caretBlinkInterval.equals(value) ? this
                : new InteractionHints(doubleClickInterval, mouseDoubleClickDistanceDp, touchDoubleClickDistanceDp,
                        mouseDragDistanceDp, touchDragDistanceDp, dragHoldDuration, longPressDuration,
                        value, keyRepeatDelay, keyRepeatInterval, wheelScrollLines);
    }

    /// Returns a copy with the supplied keyboard repeat delay.
    public InteractionHints withKeyRepeatDelay(Duration value) {
        return keyRepeatDelay.equals(value) ? this
                : new InteractionHints(doubleClickInterval, mouseDoubleClickDistanceDp, touchDoubleClickDistanceDp,
                        mouseDragDistanceDp, touchDragDistanceDp, dragHoldDuration, longPressDuration,
                        caretBlinkInterval, value, keyRepeatInterval, wheelScrollLines);
    }

    /// Returns a copy with the supplied keyboard repeat interval.
    public InteractionHints withKeyRepeatInterval(Duration value) {
        return keyRepeatInterval.equals(value) ? this
                : new InteractionHints(doubleClickInterval, mouseDoubleClickDistanceDp, touchDoubleClickDistanceDp,
                        mouseDragDistanceDp, touchDragDistanceDp, dragHoldDuration, longPressDuration,
                        caretBlinkInterval, keyRepeatDelay, value, wheelScrollLines);
    }

    /// Returns a copy with the supplied discrete mouse-wheel line count or {@link #WHEEL_SCROLL_PAGE}.
    public InteractionHints withWheelScrollLines(int value) {
        return wheelScrollLines == value ? this
                : new InteractionHints(doubleClickInterval, mouseDoubleClickDistanceDp, touchDoubleClickDistanceDp,
                        mouseDragDistanceDp, touchDragDistanceDp, dragHoldDuration, longPressDuration,
                        caretBlinkInterval, keyRepeatDelay, keyRepeatInterval, value);
    }
}
