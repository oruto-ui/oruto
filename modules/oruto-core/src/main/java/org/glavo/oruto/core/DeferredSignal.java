package org.glavo.oruto.core;

import java.time.Duration;
import java.util.Objects;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A low-priority view of a {@link ReadableSignal} that yields to urgent work in the current frame
/// and catches up on the next frame (or after an optional debounce delay) with updates coalesced.
@NotNullByDefault
public final class DeferredSignal<T extends @Nullable Object> implements ReadableSignal<T> {
    /// Owning UI runtime providing next-frame scheduling and deadlines.
    private final UIRuntime runtime;
    /// Scope owning the source subscription and any pending debounce handle.
    private final EffectScope scope;
    /// Urgent upstream signal.
    private final ReadableSignal<T> source;
    /// Optional debounce interval; {@link Duration#ZERO} means next-frame deferral.
    private final Duration minDelay;
    /// Lagging published signal read by heavy downstream consumers.
    private final Signal<T> deferred;
    /// Derived staleness indicator safe to read in any phase without mutating signals during propagation.
    private final ReadableBooleanSignal stale;
    /// True while a next-frame flush is already queued.
    private boolean flushScheduled;
    /// Pending debounce timer handle when {@link #minDelay} is positive.
    private @Nullable DeadlineHandle delayHandle;

    /// Constructs a deferred view bound to {@code scope}.
    private DeferredSignal(UIRuntime runtime, EffectScope scope, ReadableSignal<T> source, Duration minDelay) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.scope = Objects.requireNonNull(scope, "scope");
        this.source = Objects.requireNonNull(source, "source");
        this.minDelay = Objects.requireNonNull(minDelay, "minDelay");
        if (minDelay.isNegative()) {
            throw new IllegalArgumentException("minDelay must not be negative: " + minDelay);
        }
        this.deferred = Signal.of(source.peek());
        this.stale = Signal.computedBoolean(() -> !Objects.equals(source.get(), deferred.get()));
        scope.onDispose(() -> {
            flushScheduled = false;
            delayHandle = null;
        });
        scope.effect(this::onSourceChanged);
    }

    /// Creates a deferred signal that catches up on the next frame after urgent work commits.
    public static <T extends @Nullable Object> DeferredSignal<T> of(
            UIRuntime runtime, EffectScope scope, ReadableSignal<T> source) {
        return new DeferredSignal<>(runtime, scope, source, Duration.ZERO);
    }

    /// Creates a deferred signal that waits {@code minDelay} after the latest change before catching up.
    public static <T extends @Nullable Object> DeferredSignal<T> of(
            UIRuntime runtime, EffectScope scope, ReadableSignal<T> source, Duration minDelay) {
        return new DeferredSignal<>(runtime, scope, source, minDelay);
    }

    /// Tracks upstream changes without writing signals during reactive propagation.
    private void onSourceChanged() {
        T latest = source.get();
        if (Objects.equals(latest, deferred.peek())) {
            if (delayHandle != null) {
                delayHandle.cancel();
                delayHandle = null;
            }
            return;
        }
        if (minDelay.isZero()) {
            if (!flushScheduled) {
                flushScheduled = true;
                runtime.scheduleDeferred(this::flush);
            }
        } else {
            if (delayHandle != null) {
                delayHandle.cancel();
            }
            delayHandle = runtime.deadlines().scheduleAfter(scope, minDelay, this::flush);
        }
    }

    /// Applies the latest upstream value immediately if the owning scope is still live.
    private void flush() {
        flushScheduled = false;
        if (delayHandle != null) {
            delayHandle.cancel();
            delayHandle = null;
        }
        if (scope.isDisposed()) return;
        deferred.set(source.peek());
    }

    /// Subscribes to the deferred (lagging) value.
    @Override
    public T get() {
        return deferred.get();
    }

    /// Reads the deferred value without subscribing.
    @Override
    public T peek() {
        return deferred.peek();
    }

    /// Reactive flag reporting whether the urgent source differs from the currently committed deferred value.
    public ReadableBooleanSignal isStale() {
        return stale;
    }

    /// Reads the latest urgent upstream value without subscribing.
    public T latestPeek() {
        return source.peek();
    }

    /// Cancels any pending delay timer and publishes the latest upstream value synchronously.
    public void flushNow() {
        if (delayHandle != null) {
            delayHandle.cancel();
            delayHandle = null;
        }
        flush();
    }
}
