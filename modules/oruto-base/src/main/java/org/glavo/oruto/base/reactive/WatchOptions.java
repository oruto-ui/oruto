package org.glavo.oruto.base.reactive;

import org.jetbrains.annotations.NotNullByDefault;

/// Execution policy for {@link EffectScope#watch}.
///
/// @param immediate whether to invoke the callback immediately on registration (with {@code previous == null})
/// @param once      whether to stop observing upstream after the first callback invocation
@NotNullByDefault
public record WatchOptions(boolean immediate, boolean once) {
    /// Lazy continuous observation (captures baseline silently, fires on every distinct change).
    public static final WatchOptions DEFAULT = new WatchOptions(false, false);
    /// Eager continuous observation (fires immediately with {@code previous == null}, then on changes).
    public static final WatchOptions IMMEDIATE = new WatchOptions(true, false);
    /// Lazy one-shot observation (fires once on the first distinct change, then unsubscribes upstream).
    public static final WatchOptions ONCE = new WatchOptions(false, true);
    /// Eager one-shot observation (fires immediately once, then unsubscribes upstream).
    public static final WatchOptions IMMEDIATE_ONCE = new WatchOptions(true, true);

    /// Returns a copy with {@link #immediate} replaced.
    public WatchOptions withImmediate(boolean immediate) {
        return this.immediate == immediate ? this : new WatchOptions(immediate, once);
    }

    /// Returns a copy with {@link #once} replaced.
    public WatchOptions withOnce(boolean once) {
        return this.once == once ? this : new WatchOptions(immediate, once);
    }
}
