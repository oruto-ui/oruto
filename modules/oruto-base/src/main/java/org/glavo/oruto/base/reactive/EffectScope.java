package org.glavo.oruto.base.reactive;

import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Writer-confined owner of effects and LIFO disposal callbacks.
/// Closing a parent also closes its children. Failures are reported after every cleanup has run.
@NotNullByDefault
public final class EffectScope implements AutoCloseable {
    /// Intrusive node allowing O(1) LIFO insertion and O(1) arbitrary detachment.
    @NotNullByDefault
    private static final class Entry {
        /// Cleanup callback.
        final Runnable action;
        /// Owned {@link Effect} or child {@link EffectScope}, or {@code null} for plain cleanups.
        final @Nullable Object pausable;
        /// Adjacent registered entries in attachment order.
        @Nullable Entry prev, next;
        /// True once detached or consumed.
        boolean removed;

        /// Wraps one registration callback with an optional pausable target.
        Entry(Runnable action, @Nullable Object pausable) {
            this.action = action;
            this.pausable = pausable;
        }
    }

    /// Owning writer graph.
    private final ReactiveContext context = ReactiveContext.current();
    /// Invalidation scheduler inherited by ordinary children and restartable tasks.
    final Consumer<Runnable> scheduler;
    /// First and last live cleanup entries.
    private @Nullable Entry head, tail;
    /// Parent only while attached.
    private @Nullable EffectScope parent;
    /// Node representing this child in its parent's list.
    private @Nullable Entry parentEntry;
    /// Local hibernation flag independent of any ancestor pause state.
    private boolean localPaused;
    /// Becomes true before any teardown callback.
    private boolean disposed;

    /// Runs effects synchronously after the outermost batch.
    public EffectScope() {
        this(Runnable::run);
    }

    /// Runs the initial effect synchronously. Subsequent jobs are handed to the writer scheduler.
    public EffectScope(Consumer<Runnable> scheduler) {
        this.scheduler = Objects.requireNonNull(scheduler);
    }

    /// Appends one cleanup entry at the tail for LIFO release.
    private Entry append(Runnable action, @Nullable Object pausable) {
        var entry = new Entry(action, pausable);
        if (tail == null) {
            head = tail = entry;
        } else {
            entry.prev = tail;
            tail.next = entry;
            tail = entry;
        }
        return entry;
    }

    /// Detaches an entry in constant time.
    private void unlink(Entry entry) {
        if (entry.removed) return;
        entry.removed = true;
        if (entry.prev != null) entry.prev.next = entry.next;
        else head = entry.next;
        if (entry.next != null) entry.next.prev = entry.prev;
        else tail = entry.prev;
        entry.prev = entry.next = null;
    }

    /// Checks the writer even when cancellation follows disposal.
    void checkThread() {
        context.checkThread();
    }

    /// Rejects late registrations and cross-thread mutation.
    void checkActive() {
        context.checkThread();
        if (disposed) throw new IllegalStateException("Effect scope is disposed");
    }

    /// Creates a child with the same scheduler.
    public EffectScope childScope() {
        return child(scheduler);
    }

    /// Creates a child scope dispatching reactive invalidations through {@code scheduler}.
    /// Pausing or closing this parent propagates to the returned child.
    public EffectScope childScope(Consumer<Runnable> scheduler) {
        return child(Objects.requireNonNull(scheduler, "scheduler"));
    }

    /// Attaches a child at the current cleanup position.
    private EffectScope child(Consumer<Runnable> dispatch) {
        checkActive();
        var child = new EffectScope(dispatch);
        child.parent = this;
        child.parentEntry = append(child::close, child);
        return child;
    }

    /// Starts a provisional child whose effects roll back unless committed.
    public TentativeScope beginTentativeChild() {
        return beginTentativeChild(scheduler);
    }

    /// Starts a provisional child with a distinct dispatch policy.
    public TentativeScope beginTentativeChild(Consumer<Runnable> dispatch) {
        return new TentativeScope(child(dispatch));
    }

    /// Returns an idempotent O(1) subscription handle that unlinks {@code entry} and invokes its cleanup once.
    private Subscription detachable(Entry entry) {
        return () -> {
            context.checkThread();
            if (entry.removed || disposed) return;
            unlink(entry);
            Signal.untracked(entry.action);
        };
    }

    /// Registers a cleanup. Newer callbacks run first.
    /// The returned {@link Subscription} detaches and invokes {@code cleanup} immediately once.
    public Subscription onDispose(Runnable cleanup) {
        checkActive();
        return detachable(append(Objects.requireNonNull(cleanup), null));
    }

    /// Attaches an external {@link Subscription} to be unsubscribed when this scope closes.
    public Subscription own(Subscription subscription) {
        Objects.requireNonNull(subscription, "subscription");
        return onDispose(subscription::unsubscribe);
    }

    /// Creates a per-run child scope inheriting scheduler and pause state without adding a separate
    /// parent cleanup entry, so the owning {@link Effect} closes it at its original LIFO position.
    EffectScope createRunScope() {
        checkActive();
        var run = new EffectScope(scheduler);
        run.parent = this;
        return run;
    }

    /// Tracks a callback immediately, discarding its subscriptions on initial failure.
    /// If this scope is currently paused, initial execution is deferred until resume.
    /// The returned {@link Subscription} disposes and unlinks the effect in O(1).
    public Subscription effect(Runnable fn) {
        checkActive();
        var effect = new Effect(this, scheduler, Objects.requireNonNull(fn));
        return registerEffect(effect);
    }

    /// Tracks a callback immediately, supplying a fresh per-run {@link EffectScope} that is closed
    /// in LIFO order before each subsequent re-run and when this effect or owning scope is disposed.
    ///
    /// Partial registrations made before an exception are rolled back immediately.
    /// If this scope is currently paused, initial execution is deferred until resume.
    /// The returned {@link Subscription} disposes and unlinks the effect in O(1).
    public Subscription effect(Consumer<EffectScope> fn) {
        checkActive();
        var effect = new Effect(this, scheduler, Objects.requireNonNull(fn, "fn"));
        return registerEffect(effect);
    }

    /// Attaches {@code effect} to this scope, deferring initial execution while paused.
    private Subscription registerEffect(Effect effect) {
        var entry = append(effect::dispose, effect);
        if (isPaused()) {
            effect.markDirtyWhilePaused();
            return detachable(entry);
        }
        try {
            effect.runInitial();
        } catch (RuntimeException | Error ex) {
            unlink(entry);
            effect.dispose();
            throw ex;
        }
        return detachable(entry);
    }

    /// Lazily observes {@code source}, invoking {@code callback} outside reactive tracking on distinct changes.
    public <T extends @Nullable Object> Subscription watch(
            Supplier<T> source, BiConsumer<@Nullable T, T> callback) {
        return watch(source, callback, WatchOptions.DEFAULT);
    }

    /// Lazily observes {@code source}, invoking {@code callback} outside reactive tracking on distinct changes.
    public <T extends @Nullable Object> Subscription watch(
            ReadableSignal<T> source, BiConsumer<@Nullable T, T> callback) {
        return watch(Objects.requireNonNull(source, "source")::get, callback, WatchOptions.DEFAULT);
    }

    /// Observes {@code source} under {@code options}, invoking {@code callback} outside reactive tracking.
    public <T extends @Nullable Object> Subscription watch(
            Supplier<T> source, BiConsumer<@Nullable T, T> callback, WatchOptions options) {
        return watchInternal(source, Objects.requireNonNull(callback, "callback"), null, options);
    }

    /// Observes {@code source} under {@code options}, invoking {@code callback} outside reactive tracking.
    public <T extends @Nullable Object> Subscription watch(
            ReadableSignal<T> source, BiConsumer<@Nullable T, T> callback, WatchOptions options) {
        return watchInternal(Objects.requireNonNull(source, "source")::get,
                Objects.requireNonNull(callback, "callback"), null, options);
    }

    /// Lazily observes {@code source}, invoking {@code callback} with a per-run cleanup scope on distinct changes.
    public <T extends @Nullable Object> Subscription watch(
            Supplier<T> source, WatchCallback<T> callback) {
        return watch(source, callback, WatchOptions.DEFAULT);
    }

    /// Lazily observes {@code source}, invoking {@code callback} with a per-run cleanup scope on distinct changes.
    public <T extends @Nullable Object> Subscription watch(
            ReadableSignal<T> source, WatchCallback<T> callback) {
        return watch(Objects.requireNonNull(source, "source")::get, callback, WatchOptions.DEFAULT);
    }

    /// Observes {@code source} under {@code options}, invoking {@code callback} with a per-run cleanup scope.
    public <T extends @Nullable Object> Subscription watch(
            Supplier<T> source, WatchCallback<T> callback, WatchOptions options) {
        return watchInternal(source, null, Objects.requireNonNull(callback, "callback"), options);
    }

    /// Observes {@code source} under {@code options}, invoking {@code callback} with a per-run cleanup scope.
    public <T extends @Nullable Object> Subscription watch(
            ReadableSignal<T> source, WatchCallback<T> callback, WatchOptions options) {
        return watchInternal(Objects.requireNonNull(source, "source")::get,
                null, Objects.requireNonNull(callback, "callback"), options);
    }

    /// Pins observation and any retained per-run cleanup scope inside a dedicated child slot.
    private <T extends @Nullable Object> Subscription watchInternal(
            Supplier<T> source,
            @Nullable BiConsumer<@Nullable T, T> plainCallback,
            @Nullable WatchCallback<T> scopedCallback,
            WatchOptions options) {
        checkActive();
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(options, "options");
        EffectScope watchSlot = childScope();
        boolean[] initialized = new boolean[1];
        boolean[] firedOnce = new boolean[1];
        @SuppressWarnings("unchecked")
        @Nullable T[] last = (T[]) new Object[1];
        @Nullable EffectScope[] activeRunScope = scopedCallback == null ? null : new EffectScope[1];
        @Nullable Subscription[] effectSub = new Subscription[1];
        try {
            Subscription sub = watchSlot.effect(() -> {
                T next = source.get();
                @Nullable T prev;
                if (!initialized[0]) {
                    initialized[0] = true;
                    last[0] = next;
                    if (!options.immediate()) return;
                    prev = null;
                } else {
                    if (Objects.equals(last[0], next)) return;
                    prev = last[0];
                    last[0] = next;
                }
                Signal.untracked(() -> {
                    if (options.once()) {
                        firedOnce[0] = true;
                        // Detach upstream immediately while keeping watchSlot alive for any active runScope.
                        if (effectSub[0] != null) effectSub[0].unsubscribe();
                    }
                    if (scopedCallback != null && activeRunScope != null) {
                        @Nullable EffectScope previousRun = activeRunScope[0];
                        if (previousRun != null) {
                            activeRunScope[0] = null;
                            previousRun.close();
                        }
                        if (watchSlot.isDisposed()) return;
                        EffectScope nextRun = watchSlot.childScope();
                        activeRunScope[0] = nextRun;
                        try {
                            scopedCallback.onChange(prev, next, nextRun);
                        } catch (RuntimeException | Error failure) {
                            if (activeRunScope[0] == nextRun) {
                                activeRunScope[0] = null;
                            }
                            try {
                                nextRun.close();
                            } catch (RuntimeException | Error cleanupFailure) {
                                if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure);
                            }
                            throw failure;
                        }
                    } else if (plainCallback != null) {
                        plainCallback.accept(prev, next);
                    }
                });
            });
            effectSub[0] = sub;
            if (firedOnce[0]) {
                sub.unsubscribe();
            }
        } catch (RuntimeException | Error ex) {
            watchSlot.close();
            throw ex;
        }
        return watchSlot::close;
    }

    /// Reports whether this scope or any enclosing ancestor scope is paused.
    public boolean isPaused() {
        context.checkThread();
        for (@Nullable EffectScope scope = this; scope != null; scope = scope.parent) {
            if (scope.localPaused) return true;
        }
        return false;
    }

    /// Reports whether this scope itself has been paused via {@link #setPaused(boolean)}.
    public boolean isLocallyPaused() {
        context.checkThread();
        return localPaused;
    }

    /// Pauses or resumes this scope without disposing subscriptions or child scopes.
    /// Resuming replays only effects invalidated while paused, coalesced in a single batch,
    /// and never resumes child scopes that are independently locally paused.
    public void setPaused(boolean paused) {
        checkActive();
        if (localPaused == paused) return;
        boolean wasEffective = isPaused();
        localPaused = paused;
        boolean nowEffective = isPaused();
        if (wasEffective && !nowEffective) {
            context.batch(() -> resumeSubtree(this));
        }
    }

    /// Recursively re-enqueues dirty effects inside unpaused descendants of {@code scope}.
    static void resumeSubtree(EffectScope scope) {
        for (@Nullable Entry entry = scope.head; entry != null; entry = entry.next) {
            if (entry.pausable instanceof Effect effect) {
                effect.resumeIfDirty();
            } else if (entry.pausable instanceof EffectScope child && !child.disposed && !child.localPaused) {
                resumeSubtree(child);
            }
        }
    }

    /// True from the start of disposal, including inside cleanup callbacks.
    public boolean isDisposed() {
        context.checkThread();
        return disposed;
    }

    /// Releases every registration exactly once. Later failures are suppressed on the first.
    @Override
    public void close() {
        context.checkThread();
        if (disposed) return;
        disposed = true;
        if (parent != null) {
            var owner = parent;
            var entry = parentEntry;
            parent = null;
            parentEntry = null;
            if (!owner.disposed && entry != null) owner.unlink(entry);
        }
        context.batch(this::release);
    }

    /// A cleanup may change signals. Dispatch only after the entire subtree has detached.
    private void release() {
        @Nullable Throwable failure = null;
        while (tail != null) {
            var entry = tail;
            unlink(entry);
            try {
                Signal.untracked(entry.action);
            } catch (RuntimeException | Error ex) {
                if (failure == null) failure = ex;
                else if (failure != ex) failure.addSuppressed(ex);
            }
        }
        if (failure instanceof RuntimeException ex) throw ex;
        if (failure instanceof Error ex) throw ex;
    }
}
