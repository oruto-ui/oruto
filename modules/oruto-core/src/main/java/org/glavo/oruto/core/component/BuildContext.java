package org.glavo.oruto.core.component;

import java.time.Duration;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.LatestTaskSlot;
import org.glavo.oruto.base.reactive.OptimisticSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.base.reactive.WatchCallback;
import org.glavo.oruto.base.reactive.WatchOptions;
import org.glavo.oruto.core.DeferredSignal;
import org.glavo.oruto.core.FlushTiming;
import org.glavo.oruto.core.MountGuard;
import org.glavo.oruto.core.StateOwner;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.saveable.StateSaver;
import org.glavo.oruto.core.saveable.StateSavers;
import org.glavo.oruto.core.task.OptimisticTasks;
import org.glavo.oruto.core.task.ProgressDeliveryPolicy;
import org.glavo.oruto.core.task.RestartableTask;
import org.glavo.oruto.core.task.SuspensePolicy;
import org.glavo.oruto.core.task.SuspenseTracker;
import org.glavo.oruto.core.task.TaskDispatchers;
import org.glavo.oruto.core.task.UITask;
import org.glavo.oruto.core.task.UITaskBody;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable mount capture for a single component build and later event handlers.
@NotNullByDefault
public final class BuildContext {
    /// Persistent state, independent of the current mount.
    private final StateOwner owner;
    /// Lifetime of effects and asynchronous resources.
    private final EffectScope scope;
    /// Inherited snapshot retained for deferred access.
    private final Environment environment;
    /// Guard against stale callbacks.
    private final MountGuard guard;
    /// UI writer responsible for this mount.
    private final UIRuntime runtime;

    /// Captures the generation before invoking user code.
    BuildContext(Component component, StateOwner owner) {
        this.owner = owner;
        scope = component.mountScope();
        environment = component.environment();
        guard = component.mountGuard();
        runtime = component.host().runtime();
    }

    /// UI writer, including its animation clock.
    public UIRuntime runtime() {
        return runtime;
    }

    /// Lifetime for effects, callbacks and timers.
    public EffectScope scope() {
        return scope;
    }

    /// Registers a mount-scoped effect flushed in {@code timing}.
    public Subscription effect(FlushTiming timing, Runnable fn) {
        Objects.requireNonNull(timing, "timing");
        Objects.requireNonNull(fn, "fn");
        return timing == FlushTiming.POST_COMMIT ? postEffect(fn) : scope.effect(fn);
    }

    /// Registers a mount-scoped per-run cleanup effect flushed in {@code timing}.
    public Subscription effect(FlushTiming timing, Consumer<EffectScope> fn) {
        Objects.requireNonNull(timing, "timing");
        Objects.requireNonNull(fn, "fn");
        return timing == FlushTiming.POST_COMMIT ? postEffect(fn) : scope.effect(fn);
    }

    /// Registers a mount-scoped effect whose initial run and invalidations flush in Phase 8.
    public Subscription postEffect(Runnable fn) {
        Objects.requireNonNull(fn, "fn");
        return PostCommitEffects.schedule(runtime, scope, guard, post -> post.effect(fn));
    }

    /// Registers a mount-scoped per-run cleanup effect flushing in Phase 8.
    public Subscription postEffect(Consumer<EffectScope> fn) {
        Objects.requireNonNull(fn, "fn");
        return PostCommitEffects.schedule(runtime, scope, guard, post -> post.effect(fn));
    }

    /// Lazily watches {@code source} on this mount scope during {@link FlushTiming#REACTIVE}.
    public <T extends @Nullable Object> Subscription watch(
            Supplier<T> source, BiConsumer<@Nullable T, T> callback) {
        return scope.watch(source, callback);
    }

    /// Lazily watches {@code source} on this mount scope during {@link FlushTiming#REACTIVE}.
    public <T extends @Nullable Object> Subscription watch(
            ReadableSignal<T> source, BiConsumer<@Nullable T, T> callback) {
        return scope.watch(source, callback);
    }

    /// Watches {@code source} under {@code options} on this mount scope during {@link FlushTiming#REACTIVE}.
    public <T extends @Nullable Object> Subscription watch(
            Supplier<T> source, BiConsumer<@Nullable T, T> callback, WatchOptions options) {
        return scope.watch(source, callback, options);
    }

    /// Watches {@code source} under {@code options} on this mount scope during {@link FlushTiming#REACTIVE}.
    public <T extends @Nullable Object> Subscription watch(
            ReadableSignal<T> source, BiConsumer<@Nullable T, T> callback, WatchOptions options) {
        return scope.watch(source, callback, options);
    }

    /// Lazily watches {@code source} with a per-run cleanup scope during {@link FlushTiming#REACTIVE}.
    public <T extends @Nullable Object> Subscription watch(
            Supplier<T> source, WatchCallback<T> callback) {
        return scope.watch(source, callback);
    }

    /// Lazily watches {@code source} with a per-run cleanup scope during {@link FlushTiming#REACTIVE}.
    public <T extends @Nullable Object> Subscription watch(
            ReadableSignal<T> source, WatchCallback<T> callback) {
        return scope.watch(source, callback);
    }

    /// Watches {@code source} under {@code options} with a per-run cleanup scope during {@link FlushTiming#REACTIVE}.
    public <T extends @Nullable Object> Subscription watch(
            Supplier<T> source, WatchCallback<T> callback, WatchOptions options) {
        return scope.watch(source, callback, options);
    }

    /// Watches {@code source} under {@code options} with a per-run cleanup scope during {@link FlushTiming#REACTIVE}.
    public <T extends @Nullable Object> Subscription watch(
            ReadableSignal<T> source, WatchCallback<T> callback, WatchOptions options) {
        return scope.watch(source, callback, options);
    }

    /// Lazily watches {@code source} flushed in {@code timing}.
    public <T extends @Nullable Object> Subscription watch(
            FlushTiming timing, Supplier<T> source, BiConsumer<@Nullable T, T> callback) {
        Objects.requireNonNull(timing, "timing");
        return timing == FlushTiming.POST_COMMIT ? postWatch(source, callback) : scope.watch(source, callback);
    }

    /// Lazily watches {@code source} flushed in {@code timing}.
    public <T extends @Nullable Object> Subscription watch(
            FlushTiming timing, ReadableSignal<T> source, BiConsumer<@Nullable T, T> callback) {
        Objects.requireNonNull(timing, "timing");
        return timing == FlushTiming.POST_COMMIT ? postWatch(source, callback) : scope.watch(source, callback);
    }

    /// Watches {@code source} under {@code options} flushed in {@code timing}.
    public <T extends @Nullable Object> Subscription watch(
            FlushTiming timing, Supplier<T> source, BiConsumer<@Nullable T, T> callback, WatchOptions options) {
        Objects.requireNonNull(timing, "timing");
        return timing == FlushTiming.POST_COMMIT
                ? postWatch(source, callback, options)
                : scope.watch(source, callback, options);
    }

    /// Watches {@code source} under {@code options} flushed in {@code timing}.
    public <T extends @Nullable Object> Subscription watch(
            FlushTiming timing, ReadableSignal<T> source, BiConsumer<@Nullable T, T> callback, WatchOptions options) {
        Objects.requireNonNull(timing, "timing");
        return timing == FlushTiming.POST_COMMIT
                ? postWatch(source, callback, options)
                : scope.watch(source, callback, options);
    }

    /// Lazily watches {@code source} with a per-run cleanup scope flushed in {@code timing}.
    public <T extends @Nullable Object> Subscription watch(
            FlushTiming timing, Supplier<T> source, WatchCallback<T> callback) {
        Objects.requireNonNull(timing, "timing");
        return timing == FlushTiming.POST_COMMIT ? postWatch(source, callback) : scope.watch(source, callback);
    }

    /// Lazily watches {@code source} with a per-run cleanup scope flushed in {@code timing}.
    public <T extends @Nullable Object> Subscription watch(
            FlushTiming timing, ReadableSignal<T> source, WatchCallback<T> callback) {
        Objects.requireNonNull(timing, "timing");
        return timing == FlushTiming.POST_COMMIT ? postWatch(source, callback) : scope.watch(source, callback);
    }

    /// Watches {@code source} under {@code options} with a per-run cleanup scope flushed in {@code timing}.
    public <T extends @Nullable Object> Subscription watch(
            FlushTiming timing, Supplier<T> source, WatchCallback<T> callback, WatchOptions options) {
        Objects.requireNonNull(timing, "timing");
        return timing == FlushTiming.POST_COMMIT
                ? postWatch(source, callback, options)
                : scope.watch(source, callback, options);
    }

    /// Watches {@code source} under {@code options} with a per-run cleanup scope flushed in {@code timing}.
    public <T extends @Nullable Object> Subscription watch(
            FlushTiming timing, ReadableSignal<T> source, WatchCallback<T> callback, WatchOptions options) {
        Objects.requireNonNull(timing, "timing");
        return timing == FlushTiming.POST_COMMIT
                ? postWatch(source, callback, options)
                : scope.watch(source, callback, options);
    }

    /// Lazily watches {@code source} on this mount, invoking {@code callback} in Phase 8 on distinct changes.
    public <T extends @Nullable Object> Subscription postWatch(
            Supplier<T> source, BiConsumer<@Nullable T, T> callback) {
        return postWatch(source, callback, WatchOptions.DEFAULT);
    }

    /// Lazily watches {@code source} on this mount, invoking {@code callback} in Phase 8 on distinct changes.
    public <T extends @Nullable Object> Subscription postWatch(
            ReadableSignal<T> source, BiConsumer<@Nullable T, T> callback) {
        return postWatch(Objects.requireNonNull(source, "source")::get, callback, WatchOptions.DEFAULT);
    }

    /// Watches {@code source} under {@code options} on this mount, invoking {@code callback} in Phase 8.
    public <T extends @Nullable Object> Subscription postWatch(
            Supplier<T> source, BiConsumer<@Nullable T, T> callback, WatchOptions options) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(callback, "callback");
        Objects.requireNonNull(options, "options");
        return PostCommitEffects.schedule(runtime, scope, guard, post -> post.watch(source, callback, options));
    }

    /// Watches {@code source} under {@code options} on this mount, invoking {@code callback} in Phase 8.
    public <T extends @Nullable Object> Subscription postWatch(
            ReadableSignal<T> source, BiConsumer<@Nullable T, T> callback, WatchOptions options) {
        return postWatch(Objects.requireNonNull(source, "source")::get, callback, options);
    }

    /// Lazily watches {@code source} on this mount, invoking {@code callback} with a per-run scope in Phase 8.
    public <T extends @Nullable Object> Subscription postWatch(
            Supplier<T> source, WatchCallback<T> callback) {
        return postWatch(source, callback, WatchOptions.DEFAULT);
    }

    /// Lazily watches {@code source} on this mount, invoking {@code callback} with a per-run scope in Phase 8.
    public <T extends @Nullable Object> Subscription postWatch(
            ReadableSignal<T> source, WatchCallback<T> callback) {
        return postWatch(Objects.requireNonNull(source, "source")::get, callback, WatchOptions.DEFAULT);
    }

    /// Watches {@code source} under {@code options} on this mount, invoking {@code callback} with a per-run scope in Phase 8.
    public <T extends @Nullable Object> Subscription postWatch(
            Supplier<T> source, WatchCallback<T> callback, WatchOptions options) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(callback, "callback");
        Objects.requireNonNull(options, "options");
        return PostCommitEffects.schedule(runtime, scope, guard, post -> post.watch(source, callback, options));
    }

    /// Watches {@code source} under {@code options} on this mount, invoking {@code callback} with a per-run scope in Phase 8.
    public <T extends @Nullable Object> Subscription postWatch(
            ReadableSignal<T> source, WatchCallback<T> callback, WatchOptions options) {
        return postWatch(Objects.requireNonNull(source, "source")::get, callback, options);
    }

    /// Immutable mount-time context.
    public Environment environment() {
        return environment;
    }

    /// Captured mount generation.
    public MountGuard mountGuard() {
        return guard;
    }

    /// New independent slot that supersedes only its own requests.
    public LatestTaskSlot latestTaskSlot() {
        return LatestTaskSlot.in(scope);
    }

    /// Creates a next-frame deferred view of {@code source} scoped to this mount.
    public <T extends @Nullable Object> DeferredSignal<T> deferred(ReadableSignal<T> source) {
        return DeferredSignal.of(runtime, scope, source);
    }

    /// Creates a debounced deferred view of {@code source} scoped to this mount.
    public <T extends @Nullable Object> DeferredSignal<T> deferred(
            ReadableSignal<T> source, Duration minDelay) {
        return DeferredSignal.of(runtime, scope, source, minDelay);
    }

    /// Resolves {@link TaskDispatchers#KEY} from this mount's environment or throws clearly.
    private TaskDispatchers requireTaskDispatchers() {
        var dispatchers = environment.get(TaskDispatchers.KEY);
        if (dispatchers == null) {
            throw new IllegalStateException("No TaskDispatchers configured in Environment (TaskDispatchers.KEY)");
        }
        return dispatchers;
    }

    /// Starts a mount-scoped background {@link UITask} using {@link TaskDispatchers#KEY}.
    public <T> UITask<T> runTask(UITaskBody<T> body) {
        var dispatchers = requireTaskDispatchers();
        return UITask.start(runtime, scope, dispatchers, Objects.requireNonNull(body, "body"));
    }

    /// Starts a mount-scoped background {@link UITask} with an explicit {@link ProgressDeliveryPolicy}.
    public <T> UITask<T> runTask(UITaskBody<T> body, ProgressDeliveryPolicy policy) {
        var dispatchers = requireTaskDispatchers();
        return UITask.start(runtime, scope, dispatchers, Objects.requireNonNull(body, "body"),
                Objects.requireNonNull(policy, "policy"), true);
    }

    /// Returns the nearest enclosing {@link SuspenseTracker}, or {@code null} outside a {@code Suspense} boundary.
    public @Nullable SuspenseTracker suspenseTracker() {
        return environment.get(Environment.SUSPENSE_TRACKER);
    }

    /// Suspends the nearest enclosing {@code Suspense} boundary while {@code pending} is {@code true}.
    public Subscription suspendWhile(ReadableBooleanSignal pending) {
        Objects.requireNonNull(pending, "pending");
        @Nullable SuspenseTracker tracker = suspenseTracker();
        return tracker == null ? Subscription.EMPTY : tracker.track(scope, pending);
    }

    /// Registers an existing {@link UITask} with the nearest enclosing {@code Suspense} boundary.
    public Subscription suspendTask(UITask<?> task, SuspensePolicy policy) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(policy, "policy");
        @Nullable SuspenseTracker tracker = suspenseTracker();
        return tracker == null ? Subscription.EMPTY : tracker.trackTask(scope, task, policy);
    }

    /// Registers an existing {@link RestartableTask} with the nearest enclosing {@code Suspense} boundary.
    public Subscription suspendTask(RestartableTask<?> task, SuspensePolicy policy) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(policy, "policy");
        @Nullable SuspenseTracker tracker = suspenseTracker();
        return tracker == null ? Subscription.EMPTY : tracker.trackTask(scope, task, policy);
    }

    /// Starts a mount-scoped background {@link UITask} opted into the nearest {@code Suspense} boundary.
    public <T extends @Nullable Object> UITask<T> runTask(UITaskBody<T> body, SuspensePolicy suspensePolicy) {
        var dispatchers = requireTaskDispatchers();
        return runTask(body, dispatchers.defaultProgressPolicy(), suspensePolicy);
    }

    /// Starts a mount-scoped background {@link UITask} with explicit delivery and suspense policies.
    public <T extends @Nullable Object> UITask<T> runTask(
            UITaskBody<T> body, ProgressDeliveryPolicy policy, SuspensePolicy suspensePolicy) {
        Objects.requireNonNull(suspensePolicy, "suspensePolicy");
        var task = runTask(body, policy);
        if (suspensePolicy != SuspensePolicy.NONE) {
            suspendTask(task, suspensePolicy);
        }
        return task;
    }

    /// Runs a mount-scoped background mutation with an optimistic overlay committed atomically on success.
    public <T extends @Nullable Object, R extends @Nullable Object> UITask<R> runOptimistic(
            OptimisticSignal<T> target,
            UnaryOperator<T> optimisticPatch,
            UITaskBody<R> body,
            @Nullable Consumer<? super R> onSuccess
    ) {
        return OptimisticTasks.run(runtime, scope, requireTaskDispatchers(),
                target, optimisticPatch, body, onSuccess);
    }

    /// Runs a mount-scoped background mutation with an optimistic overlay, atomic commit, and failure callback.
    public <T extends @Nullable Object, R extends @Nullable Object> UITask<R> runOptimistic(
            OptimisticSignal<T> target,
            UnaryOperator<T> optimisticPatch,
            UITaskBody<R> body,
            @Nullable Consumer<? super R> onSuccess,
            @Nullable Consumer<Throwable> onFailure
    ) {
        return OptimisticTasks.run(runtime, scope, requireTaskDispatchers(),
                target, optimisticPatch, body, onSuccess, onFailure);
    }

    /// Creates a mount-scoped {@link RestartableTask} using {@link TaskDispatchers#KEY}.
    public <T> RestartableTask<T> restartableTask() {
        return new RestartableTask<>(runtime, scope, requireTaskDispatchers());
    }

    /// Creates a mount-scoped {@link RestartableTask} with an explicit default {@link ProgressDeliveryPolicy}.
    public <T> RestartableTask<T> restartableTask(ProgressDeliveryPolicy defaultPolicy) {
        return new RestartableTask<>(runtime, scope, requireTaskDispatchers(),
                Objects.requireNonNull(defaultPolicy, "defaultPolicy"));
    }

    /// Persistent state initialized on first use.
    public <T> T state(String key, Supplier<T> initializer) {
        return owner.state(key, initializer);
    }

    /// Unboxed persistent counter.
    public IntSignal intState(String key, int initialValue) {
        return owner.intState(key, initialValue);
    }

    /// Persistent state automatically restored from and saved to {@link Environment#SAVEABLE_STATE_REGISTRY}
    /// across branch unmounts and LRU evictions. Adds zero overhead when no registry is installed.
    public <T, S> T saveable(String key, StateSaver<T, S> saver, Supplier<T> initializer) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(saver, "saver");
        Objects.requireNonNull(initializer, "initializer");
        @Nullable var registry = environment.get(Environment.SAVEABLE_STATE_REGISTRY);
        T value = owner.state(key, () -> {
            if (registry != null) {
                @Nullable S saved = registry.consumeRestored(key, saver.snapshotType());
                if (saved != null) {
                    @Nullable T restored = saver.restore(saved);
                    if (restored != null) return restored;
                }
            }
            return initializer.get();
        });
        if (registry != null) {
            registry.registerProvider(scope, key, () -> saver.save(value));
        }
        return value;
    }

    /// Saveable {@link Signal} backed by {@link StateSavers#signal(StateSaver)}.
    public <T, S> Signal<T> saveableSignal(String key, StateSaver<T, S> saver, Supplier<T> initialValue) {
        Objects.requireNonNull(initialValue, "initialValue");
        return saveable(key, StateSavers.signal(saver), () -> Signal.of(initialValue.get()));
    }

    /// Saveable {@link String} signal.
    public Signal<String> saveableString(String key, String initial) {
        Objects.requireNonNull(initial, "initial");
        return saveable(key, StateSavers.stringSignal(), () -> Signal.of(initial));
    }

    /// Saveable unboxed {@link IntSignal}.
    public IntSignal saveableInt(String key, int initial) {
        return saveable(key, StateSavers.intSignal(), () -> Signal.ofInt(initial));
    }

    /// Saveable unboxed {@link BooleanSignal}.
    public BooleanSignal saveableBoolean(String key, boolean initial) {
        return saveable(key, StateSavers.booleanSignal(), () -> Signal.ofBoolean(initial));
    }
}
