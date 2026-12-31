package org.glavo.oruto.base.reactive;

import java.util.ArrayList;
import java.util.Objects;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reactive optimistic overlay folding FIFO pure reducer patches atop an authoritative {@link ReadableSignal}.
///
/// Steady state (zero active patches) passes upstream values through directly without extra allocations.
/// Concurrent patches compose cleanly over live upstream pushes, and {@link #commit(Subscription, Runnable)}
/// updates the source while removing the patch atomically in a single {@link Signal#batch(Runnable)}.
@NotNullByDefault
public final class OptimisticSignal<T extends @Nullable Object> implements ReadableSignal<T> {
    /// Single active reducer entry tracked by object identity.
    @NotNullByDefault
    private static final class Patch<T extends @Nullable Object> {
        /// Pure transform applied over the folded value.
        final UnaryOperator<T> reducer;
        /// False once removed or cleared so repeated unsubscribes are no-ops.
        boolean active = true;

        /// Wraps one optimistic reducer.
        Patch(UnaryOperator<T> reducer) {
            this.reducer = reducer;
        }
    }

    /// Writer graph enforcing single-thread access.
    private final ReactiveContext context = ReactiveContext.current();
    /// Authoritative upstream signal.
    private final ReadableSignal<T> source;
    /// Active optimistic overlays applied in FIFO order.
    private final ArrayList<Patch<T>> patches = new ArrayList<>();
    /// Version signal incremented before mutating {@link #patches} for guard-safe rollback.
    private final LongSignal patchVersion = Signal.ofLong(0L);
    /// Zero-boxing active patch count.
    private final IntSignal pendingCount = Signal.ofInt(0);
    /// Zero-boxing pending indicator.
    private final BooleanSignal pending = Signal.ofBoolean(false);
    /// Derived folded view providing automatic {@link Objects#equals} suppression.
    private final ReadableSignal<T> view;

    /// Constructs an optimistic overlay atop {@code source}.
    private OptimisticSignal(ReadableSignal<T> source) {
        this.source = Objects.requireNonNull(source, "source");
        this.view = Signal.computed(() -> {
            T current = source.get();
            patchVersion.get();
            int size = patches.size();
            if (size == 0) return current;
            for (int i = 0; i < size; i++) {
                current = patches.get(i).reducer.apply(current);
            }
            return current;
        });
    }

    /// Creates an optimistic overlay wrapping authoritative {@code source}.
    public static <T extends @Nullable Object> OptimisticSignal<T> of(ReadableSignal<T> source) {
        return new OptimisticSignal<>(source);
    }

    /// Subscribes to the folded value (authoritative value plus active optimistic patches).
    @Override
    public T get() {
        return view.get();
    }

    /// Reads the folded value without subscribing.
    @Override
    public T peek() {
        return view.peek();
    }

    /// Returns the authoritative upstream signal.
    public ReadableSignal<T> source() {
        return source;
    }

    /// Exposes a zero-boxing signal indicating whether any optimistic patch is active.
    public ReadableBooleanSignal pendingSignal() {
        return pending;
    }

    /// Exposes a zero-boxing signal tracking the number of active optimistic patches.
    public ReadableIntSignal pendingCountSignal() {
        return pendingCount;
    }

    /// Reports whether any optimistic patch is currently active (tracking {@link #pendingSignal()}).
    public boolean isPending() {
        return pending.get();
    }

    /// Returns the current number of active optimistic patches (tracking {@link #pendingCountSignal()}).
    public int pendingCount() {
        return pendingCount.get();
    }

    /// Applies a pure optimistic reducer overlay and returns an idempotent rollback handle.
    public Subscription apply(UnaryOperator<T> reducer) {
        Objects.requireNonNull(reducer, "reducer");
        context.checkThread();
        var patch = new Patch<T>(reducer);
        Signal.batch(() -> {
            // Validate write guards before mutating internal patch storage.
            patchVersion.inc();
            patches.add(patch);
            pendingCount.set(patches.size());
            pending.set(true);
        });
        return () -> removePatch(patch);
    }

    /// Applies an optimistic reducer bound to {@code scope} so disposal automatically rolls it back.
    public Subscription apply(EffectScope scope, UnaryOperator<T> reducer) {
        Objects.requireNonNull(scope, "scope");
        scope.checkActive();
        Subscription patchSub = apply(reducer);
        Subscription ownerCleanup = scope.onDispose(patchSub::unsubscribe);
        return () -> {
            ownerCleanup.unsubscribe();
            patchSub.unsubscribe();
        };
    }

    /// Shorthand applying a constant optimistic replacement value.
    public Subscription applyValue(T optimisticValue) {
        return apply(_ -> optimisticValue);
    }

    /// Scoped shorthand applying a constant optimistic replacement value rolled back on scope disposal.
    public Subscription applyValue(EffectScope scope, T optimisticValue) {
        return apply(scope, _ -> optimisticValue);
    }

    /// Atomically updates the authoritative source and removes {@code patch} inside one batch.
    /// The patch is always removed in a {@code finally} block even if {@code updateSource} throws.
    public void commit(Subscription patch, Runnable updateSource) {
        Objects.requireNonNull(patch, "patch");
        Objects.requireNonNull(updateSource, "updateSource");
        context.checkThread();
        Signal.batch(() -> {
            try {
                updateSource.run();
            } finally {
                patch.unsubscribe();
            }
        });
    }

    /// Removes all active optimistic patches atomically in one batch.
    public void clearPending() {
        context.checkThread();
        if (patches.isEmpty()) return;
        Signal.batch(() -> {
            patchVersion.inc();
            for (int i = 0; i < patches.size(); i++) {
                patches.get(i).active = false;
            }
            patches.clear();
            pendingCount.set(0);
            pending.set(false);
        });
    }

    /// Removes {@code patch} by identity inside a batch, validating write guards before mutation.
    private void removePatch(Patch<T> patch) {
        context.checkThread();
        if (!patch.active) return;
        Signal.batch(() -> {
            patchVersion.inc();
            patch.active = false;
            for (int i = 0; i < patches.size(); i++) {
                if (patches.get(i) == patch) {
                    patches.remove(i);
                    break;
                }
            }
            int remaining = patches.size();
            pendingCount.set(remaining);
            pending.set(remaining > 0);
        });
    }
}
