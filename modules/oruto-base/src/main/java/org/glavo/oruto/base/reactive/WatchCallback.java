package org.glavo.oruto.base.reactive;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Callback invoked by {@link EffectScope#watch} when an observed value changes,
/// supplying the previous value, current value, and a per-run cleanup scope.
@FunctionalInterface
@NotNullByDefault
public interface WatchCallback<T extends @Nullable Object> {
    /// Runs outside reactive tracking whenever the watched source produces a distinct value.
    ///
    /// @param previous previous observed value, or {@code null} on an {@code immediate} initial run
    /// @param current  current observed value
    /// @param runScope cleanup scope closed before the next distinct change and on disposal
    void onChange(@Nullable T previous, T current, EffectScope runScope);
}
