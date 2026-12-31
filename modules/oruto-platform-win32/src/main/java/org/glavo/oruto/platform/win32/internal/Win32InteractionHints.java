package org.glavo.oruto.platform.win32.internal;

import java.lang.foreign.Arena;
import java.time.Duration;
import java.util.function.Consumer;
import org.glavo.oruto.spi.host.DisplayInfo;
import org.glavo.oruto.spi.host.InteractionHints;
import org.glavo.oruto.spi.host.InteractionHintsCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.glavo.oruto.platform.win32.internal.Call.*;

/// Live Windows pointer, caret, keyboard-repeat, and wheel-scroll interaction preferences.
@NotNullByDefault
public final class Win32InteractionHints implements InteractionHintsCapability {
    /// `SM_CXDOUBLECLK` system metric index.
    private static final int SM_CXDOUBLECLK = 36;
    /// `SM_CYDOUBLECLK` system metric index.
    private static final int SM_CYDOUBLECLK = 37;
    /// `SM_CXDRAG` system metric index.
    private static final int SM_CXDRAG = 68;
    /// `SM_CYDRAG` system metric index.
    private static final int SM_CYDRAG = 69;
    /// `SPI_GETKEYBOARDSPEED` system parameter index.
    private static final int SPI_GETKEYBOARDSPEED = 0x000A;
    /// `SPI_GETKEYBOARDDELAY` system parameter index.
    private static final int SPI_GETKEYBOARDDELAY = 0x0016;
    /// `SPI_GETWHEELSCROLLLINES` system parameter index.
    private static final int SPI_GETWHEELSCROLLLINES = 0x0068;
    /// Minimum logical double-click tolerance applied after DPI conversion.
    private static final float MIN_DOUBLE_CLICK_DISTANCE_DP = 4f;

    /// Display topology provider used to normalize pixel metrics to logical units.
    private final Win32Displays displays;
    /// Latest observed interaction hints snapshot.
    private InteractionHints current;
    /// Optional platform-thread observer.
    private @Nullable Consumer<InteractionHints> listener;

    /// Captures the initial Windows interaction settings.
    Win32InteractionHints(Win32Displays displays) {
        this.displays = displays;
        this.current = read(displays);
    }

    /// Reads current Windows interaction preferences via user32 downcalls.
    private static InteractionHints read(Win32Displays displays) {
        float scale = primaryScale(displays);
        Duration doubleClick = parseDoubleClickInterval(GetDoubleClickTime.number());
        int dblPx = Math.max(GetSystemMetrics.number(SM_CXDOUBLECLK), GetSystemMetrics.number(SM_CYDOUBLECLK));
        float dblDp = parseMetricDp(dblPx, scale, MIN_DOUBLE_CLICK_DISTANCE_DP);
        int dragPx = Math.max(GetSystemMetrics.number(SM_CXDRAG), GetSystemMetrics.number(SM_CYDRAG));
        float dragDp = parseMetricDp(dragPx, scale, InteractionHints.DEFAULT.mouseDragDistanceDp());
        Duration caretBlink = parseCaretBlinkInterval(GetCaretBlinkTime.number());
        int wheelLines = InteractionHints.DEFAULT.wheelScrollLines();
        Duration keyDelay = InteractionHints.DEFAULT.keyRepeatDelay();
        Duration keyInterval = InteractionHints.DEFAULT.keyRepeatInterval();
        try (var arena = Arena.ofConfined()) {
            var value = arena.allocate(JAVA_INT);
            if (SystemParametersInfoW.number(SPI_GETWHEELSCROLLLINES, 0, value, 0) != 0) {
                wheelLines = parseWheelScrollLines(value.get(JAVA_INT, 0));
            }
            if (SystemParametersInfoW.number(SPI_GETKEYBOARDDELAY, 0, value, 0) != 0) {
                keyDelay = parseKeyRepeatDelay(value.get(JAVA_INT, 0));
            }
            if (SystemParametersInfoW.number(SPI_GETKEYBOARDSPEED, 0, value, 0) != 0) {
                keyInterval = parseKeyRepeatInterval(value.get(JAVA_INT, 0));
            }
        }
        return new InteractionHints(
                doubleClick,
                dblDp,
                InteractionHints.DEFAULT.touchDoubleClickDistanceDp(),
                dragDp,
                InteractionHints.DEFAULT.touchDragDistanceDp(),
                InteractionHints.DEFAULT.dragHoldDuration(),
                InteractionHints.DEFAULT.longPressDuration(),
                caretBlink,
                keyDelay,
                keyInterval,
                wheelLines);
    }

    /// Resolves the primary display scale factor, defaulting to {@code 1.0f} when unavailable.
    private static float primaryScale(Win32Displays displays) {
        try {
            var list = displays.displays();
            for (DisplayInfo info : list) {
                if (info.primary() && Float.isFinite(info.scaleFactor()) && info.scaleFactor() > 0f) {
                    return info.scaleFactor();
                }
            }
            if (!list.isEmpty()) {
                float first = list.getFirst().scaleFactor();
                if (Float.isFinite(first) && first > 0f) return first;
            }
        } catch (RuntimeException ignored) {
            // Fall back to system DPI or 1.0x when monitor enumeration is unavailable.
        }
        return 1f;
    }

    /// Converts a raw `GetDoubleClickTime` result in milliseconds into a clamped interval.
    public static Duration parseDoubleClickInterval(int millis) {
        if (millis <= 0) return InteractionHints.DEFAULT.doubleClickInterval();
        return InteractionHints.clampDoubleClickInterval(Duration.ofMillis(millis));
    }

    /// Converts a raw pixel metric to logical units with a minimum floor.
    public static float parseMetricDp(int px, float scale, float minDp) {
        if (px <= 0 || !Float.isFinite(scale) || scale <= 0f) return minDp;
        return Math.max(minDp, px / scale);
    }

    /// Converts a raw `GetCaretBlinkTime` result (`0xFFFFFFFF` / `-1` = no blink) into a duration.
    public static Duration parseCaretBlinkInterval(int millis) {
        if (millis == -1 || millis <= 0) return Duration.ZERO;
        return Duration.ofMillis(millis);
    }

    /// Converts a raw `SPI_GETWHEELSCROLLLINES` DWORD (`0xFFFFFFFF` / `-1` = page scroll) into line count.
    public static int parseWheelScrollLines(int rawValue) {
        return rawValue == -1 ? InteractionHints.WHEEL_SCROLL_PAGE
                : InteractionHints.clampWheelScrollLines(rawValue);
    }

    /// Converts a raw `SPI_GETKEYBOARDDELAY` level (`0..3`) into `250..1000ms`.
    public static Duration parseKeyRepeatDelay(int rawDelay) {
        int clamped = Math.clamp(rawDelay, 0, 3);
        return Duration.ofMillis((clamped + 1) * 250L);
    }

    /// Converts a raw `SPI_GETKEYBOARDSPEED` level (`0..31`, ~2.5Hz..30Hz) into repeat interval.
    public static Duration parseKeyRepeatInterval(int rawSpeed) {
        int clamped = Math.clamp(rawSpeed, 0, 31);
        double rateHz = 2.5 + clamped * (30.0 - 2.5) / 31.0;
        return Duration.ofMillis(Math.max(1L, Math.round(1000.0 / rateHz)));
    }

    /// Re-reads Windows settings and notifies the listener only when a field actually changed.
    void refresh() {
        var next = read(displays);
        if (!next.equals(current)) {
            current = next;
            if (listener != null) listener.accept(next);
        }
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
