package org.glavo.oruto.spi.controller;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import java.util.function.BiConsumer;
import static org.glavo.oruto.spi.controller.UiNavigationAction.*;

/// Caller-clocked cardinal navigation with hysteresis.
@NotNullByDefault
@SuppressWarnings("exports")
public final class StickNavigationRepeater {
    /// Activation magnitude on the dominant axis.
    private final float press;
    /// Release magnitude.
    private final float release;
    /// First repeat delay.
    private final long delay;
    /// Subsequent repeat period.
    private final long interval;
    /// Held direction, if any.
    private @Nullable UiNavigationAction held;
    /// Next repeat deadline.
    private long next;

    /// Uses 350 ms delay and 90 ms repeat.
    public StickNavigationRepeater() { this(.55f, .35f, 350_000_000L, 90_000_000L); }

    /// Sets thresholds and nanosecond intervals.
    public StickNavigationRepeater(float press, float release, long delay, long interval) {
        if (!(0 < release && release < press && press <= 1) || delay < 0 || interval <= 0)
            throw new IllegalArgumentException("Invalid repeat configuration");
        this.press = press;
        this.release = release;
        this.delay = delay;
        this.interval = interval;
    }

    /// Emits immediately on a new press.
    public void update(float x, float y, long now, BiConsumer<UiNavigationAction, Boolean> sink) {
        var direction = Math.abs(x) > Math.abs(y) ? (x < 0 ? LEFT : RIGHT) : (y < 0 ? UP : DOWN);
        if (held != null && !(switch (held) {
            case LEFT -> -x; case RIGHT -> x; case UP -> -y; default -> y;
        } >= release)) reset();
        if (direction != held && Math.max(Math.abs(x), Math.abs(y)) >= press) {
            held = direction;
            next = now + delay;
            sink.accept(direction, false);
        } else tick(now, sink);
    }

    /// Skips missed periods without bursting after a long frame.
    public void tick(long now, BiConsumer<UiNavigationAction, Boolean> sink) {
        if (held != null && now - next >= 0) {
            next = now + interval - (now - next) % interval;
            sink.accept(held, true);
        }
    }

    /// Whether repeats are pending.
    public boolean active() { return held != null; }

    /// Cancels the current hold.
    public void reset() { held = null; }
}
