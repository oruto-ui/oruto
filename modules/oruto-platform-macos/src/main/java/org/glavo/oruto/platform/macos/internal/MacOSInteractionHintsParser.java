package org.glavo.oruto.platform.macos.internal;

import java.time.Duration;
import org.glavo.oruto.spi.host.InteractionHints;
import org.jetbrains.annotations.NotNullByDefault;

/// Pure-Java conversion helpers mapping AppKit / NSUserDefaults values into {@link InteractionHints}.
@NotNullByDefault
public final class MacOSInteractionHintsParser {
    /// Duration of one macOS keyboard repeat tick in milliseconds.
    private static final long KEY_REPEAT_TICK_MILLIS = 15L;

    /// Static conversion helpers only.
    private MacOSInteractionHintsParser() {}

    /// Converts `[NSEvent doubleClickInterval]` seconds into a clamped duration.
    public static Duration parseDoubleClickInterval(double seconds) {
        if (!Double.isFinite(seconds) || seconds <= 0.0) {
            return InteractionHints.DEFAULT.doubleClickInterval();
        }
        return InteractionHints.clampDoubleClickInterval(Duration.ofMillis(Math.max(1L, Math.round(seconds * 1000.0))));
    }

    /// Multiplies positive repeat ticks by 15 ms with overflow saturation.
    private static long saturatingTicksToMillis(long ticks) {
        return ticks > Long.MAX_VALUE / KEY_REPEAT_TICK_MILLIS ? Long.MAX_VALUE : ticks * KEY_REPEAT_TICK_MILLIS;
    }

    /// Converts `NSUserDefaults` `InitialKeyRepeat` (15ms ticks) into a positive delay.
    public static Duration parseInitialKeyRepeatTicks(long ticks) {
        if (ticks <= 0L) return InteractionHints.DEFAULT.keyRepeatDelay();
        return Duration.ofMillis(saturatingTicksToMillis(ticks));
    }

    /// Converts `NSUserDefaults` `KeyRepeat` (15ms ticks) into a positive interval.
    public static Duration parseKeyRepeatTicks(long ticks) {
        if (ticks <= 0L) return InteractionHints.DEFAULT.keyRepeatInterval();
        return Duration.ofMillis(saturatingTicksToMillis(ticks));
    }

    /// Converts `NSTextInsertionPointBlinkPeriodOn` / `Off` seconds into a caret blink half-period.
    public static Duration parseCaretBlinkInterval(double onSeconds, double offSeconds) {
        boolean hasOn = Double.isFinite(onSeconds) && onSeconds > 0.0;
        boolean hasOff = Double.isFinite(offSeconds) && offSeconds > 0.0;
        if (hasOn && hasOff) {
            return Duration.ofMillis(Math.max(1L, Math.round((onSeconds + offSeconds) * 500.0)));
        }
        if (hasOn) {
            return Duration.ofMillis(Math.max(1L, Math.round(onSeconds * 1000.0)));
        }
        return Duration.ZERO;
    }

    /// Builds a normalized {@link InteractionHints} snapshot from macOS user preference values.
    public static InteractionHints parse(double doubleClickSeconds, long initialKeyRepeatTicks,
                                         long keyRepeatTicks, double blinkOnSeconds, double blinkOffSeconds) {
        return InteractionHints.DEFAULT
                .withDoubleClickInterval(parseDoubleClickInterval(doubleClickSeconds))
                .withKeyRepeatDelay(parseInitialKeyRepeatTicks(initialKeyRepeatTicks))
                .withKeyRepeatInterval(parseKeyRepeatTicks(keyRepeatTicks))
                .withCaretBlinkInterval(parseCaretBlinkInterval(blinkOnSeconds, blinkOffSeconds));
    }
}
