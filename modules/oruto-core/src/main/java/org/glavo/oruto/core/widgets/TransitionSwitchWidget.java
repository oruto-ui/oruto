package org.glavo.oruto.core.widgets;

import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.task.ProgressDeliveryPolicy;
import org.glavo.oruto.core.task.RestartableTask;
import org.glavo.oruto.core.task.TaskDispatchers;
import org.glavo.oruto.core.task.UITaskContext;
import org.glavo.oruto.core.task.UITaskState;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Stale-while-loading asynchronous branch switcher that keeps the previously committed branch
/// mounted, visible, and interactive while preparing the next key's data off the UI thread.
@NotNullByDefault
public final class TransitionSwitchWidget<K, D extends @Nullable Object> extends ContainerWidget {
    /// Reactive selector driving transitions.
    private final ReadableSignal<K> selector;
    /// Off-thread loader producing data for each requested key.
    private final BiFunction<? super K, UITaskContext, ? extends D> loader;
    /// Builder constructing the replacement branch on the UI thread after loading succeeds.
    private final BiFunction<? super K, ? super D, ? extends WidgetSpec> builder;
    /// Stable slot holding the currently visible branch (placeholder, committed branch, or error fallback).
    private final ContainerWidget contentHost = new ContainerWidget();
    /// Optional external controller; falls back to an internal instance when absent.
    private TransitionSwitchController activeController = new TransitionSwitchController();
    /// Optional error fallback builder; returning null retains the previous interactive branch.
    private @Nullable BiFunction<? super K, Throwable, @Nullable WidgetSpec> errorHandler;
    /// Optional explicit progress delivery policy; defaults to {@link TaskDispatchers#defaultProgressPolicy()}.
    private @Nullable ProgressDeliveryPolicy progressPolicy;
    /// Whether cancelling a superseded transition interrupts its worker thread.
    private boolean interruptOnCancel = true;

    /// Mount-scoped restartable task driving the active transition.
    private @Nullable RestartableTask<D> task;
    /// Whether {@link #committedKey} currently reflects a successfully committed branch.
    private boolean hasCommittedKey;
    /// Key whose branch is currently mounted in {@link #contentHost}.
    private @Nullable K committedKey;
    /// Most recently requested key.
    private @Nullable K requestedKey;
    /// True while a transition request is currently executing.
    private boolean inFlight;
    /// Monotonic local epoch preventing stale deferred completion callbacks from committing.
    private long transitionEpoch;

    /// Constructs a stale-while-loading switcher.
    private TransitionSwitchWidget(
            ReadableSignal<K> selector,
            BiFunction<? super K, UITaskContext, ? extends D> loader,
            BiFunction<? super K, ? super D, ? extends WidgetSpec> builder
    ) {
        this.selector = Objects.requireNonNull(selector, "selector");
        this.loader = Objects.requireNonNull(loader, "loader");
        this.builder = Objects.requireNonNull(builder, "builder");
        contentHost.children(BoxWidget.create());
        children(contentHost);
    }

    /// Creates a transition switch driven by {@code selector}, {@code loader}, and {@code builder}.
    public static <K, D extends @Nullable Object> TransitionSwitchWidget<K, D> of(
            ReadableSignal<K> selector,
            BiFunction<? super K, UITaskContext, ? extends D> loader,
            BiFunction<? super K, ? super D, ? extends WidgetSpec> builder
    ) {
        return new TransitionSwitchWidget<>(selector, loader, builder);
    }

    /// Attaches an external {@link TransitionSwitchController} before mounting.
    public TransitionSwitchWidget<K, D> controller(TransitionSwitchController controller) {
        checkBeforeMount();
        this.activeController = Objects.requireNonNull(controller, "controller");
        return this;
    }

    /// Configures the placeholder displayed only before the first successful load.
    public TransitionSwitchWidget<K, D> initialLoading(@Nullable Supplier<? extends WidgetSpec> placeholder) {
        checkBeforeMount();
        contentHost.children(placeholder != null ? placeholder.get().materialize() : BoxWidget.create());
        return this;
    }

    /// Configures an optional non-blocking overlay layered above live content while loading.
    public TransitionSwitchWidget<K, D> pendingOverlay(@Nullable Supplier<? extends WidgetSpec> overlay) {
        checkBeforeMount();
        if (overlay != null) {
            var showOverlay = ShowWidget.when(
                    () -> activeController.hasContent().get() && activeController.isPending().get(),
                    () -> overlay.get().materialize());
            children(contentHost, showOverlay);
        } else {
            children(contentHost);
        }
        return this;
    }

    /// Configures an optional fallback builder on loader failure. Returning {@code null} retains the previous branch.
    public TransitionSwitchWidget<K, D> onError(
            @Nullable BiFunction<? super K, Throwable, @Nullable WidgetSpec> handler) {
        checkBeforeMount();
        this.errorHandler = handler;
        return this;
    }

    /// Configures the progress delivery policy forwarded to {@link RestartableTask}.
    public TransitionSwitchWidget<K, D> progressPolicy(@Nullable ProgressDeliveryPolicy policy) {
        checkBeforeMount();
        this.progressPolicy = policy;
        return this;
    }

    /// Configures whether superseding or cancelling an in-flight load interrupts its worker thread.
    public TransitionSwitchWidget<K, D> interruptOnCancel(boolean interrupt) {
        checkBeforeMount();
        this.interruptOnCancel = interrupt;
        return this;
    }

    /// Returns the controller backing this switch.
    public TransitionSwitchController controller() {
        return activeController;
    }

    /// Returns the currently displayed child inside the content host, or {@code null} if empty.
    public @Nullable Widget currentContent() {
        var list = contentHost.children();
        return list.isEmpty() ? null : list.getFirst();
    }

    /// Re-runs the loader for the currently requested key while keeping live content visible.
    void reload() {
        if (!isMounted()) return;
        K key = requestedKey != null ? requestedKey : selector.peek();
        runWhenUnguarded(() -> startTransition(key, true));
    }

    /// Cancels an in-flight transition and retains the currently displayed content.
    void cancelTransition() {
        if (!isMounted()) return;
        runWhenUnguarded(() -> {
            transitionEpoch++;
            inFlight = false;
            requestedKey = hasCommittedKey ? committedKey : requestedKey;
            if (task != null) task.cancel();
            Signal.batch(() -> {
                activeController.setPending(false);
                activeController.setProgress(-1.0);
                activeController.setMessage("");
            });
        });
    }

    /// Runs {@code action} immediately when outside guarded commit phases, or defers to post-commit.
    private void runWhenUnguarded(Runnable action) {
        CommitPhase phase = runtime().currentPhase();
        if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH || phase == CommitPhase.POST_COMMIT_EFFECTS) {
            action.run();
        } else {
            var guard = mountGuard();
            runtime().scheduleAfterCommit(() -> {
                if (guard.isAlive()) action.run();
            });
        }
    }

    /// Initiates or short-circuits a transition toward {@code nextKey}.
    private void startTransition(K nextKey, boolean forceReload) {
        if (!isMounted()) return;
        var currentTask = task;
        if (currentTask == null) return;
        if (!forceReload && hasCommittedKey && Objects.equals(nextKey, committedKey)) {
            transitionEpoch++;
            inFlight = false;
            requestedKey = nextKey;
            currentTask.cancel();
            Signal.batch(() -> {
                activeController.setPending(false);
                activeController.setError(null);
                activeController.setProgress(-1.0);
                activeController.setMessage("");
            });
            return;
        }
        if (!forceReload && inFlight && Objects.equals(nextKey, requestedKey)) {
            return;
        }
        transitionEpoch++;
        requestedKey = nextKey;
        inFlight = true;
        var dispatchers = environment().get(TaskDispatchers.KEY);
        ProgressDeliveryPolicy policy = progressPolicy != null
                ? progressPolicy
                : (dispatchers != null ? dispatchers.defaultProgressPolicy() : ProgressDeliveryPolicy.FRAME_PACED);
        Signal.batch(() -> {
            activeController.setError(null);
            activeController.setProgress(-1.0);
            activeController.setMessage("");
            activeController.setPending(true);
        });
        currentTask.restart(cx -> loader.apply(nextKey, cx), policy, interruptOnCancel, true);
    }

    /// Applies terminal transition outcome on the UI writer thread when its epoch is still active.
    private void handleTaskState(long epoch, K targetKey, UITaskState state,
                                 @Nullable D result, @Nullable Throwable error) {
        if (!isMounted() || epoch != transitionEpoch) return;
        if (state == UITaskState.SUCCEEDED) {
            inFlight = false;
            try {
                Widget nextBranch = Objects.requireNonNull(
                        builder.apply(targetKey, result),
                        "TransitionSwitch builder returned null"
                ).materialize();
                contentHost.children(nextBranch);
                committedKey = targetKey;
                hasCommittedKey = true;
                Signal.batch(() -> {
                    activeController.setHasContent(true);
                    activeController.setError(null);
                    activeController.setPending(false);
                });
            } catch (RuntimeException failure) {
                Signal.batch(() -> {
                    activeController.setError(failure);
                    activeController.setPending(false);
                });
            }
        } else if (state == UITaskState.FAILED) {
            inFlight = false;
            Throwable cause = error != null ? error : new IllegalStateException("Transition load failed");
            @Nullable WidgetSpec fallback = errorHandler != null ? errorHandler.apply(targetKey, cause) : null;
            if (fallback != null) {
                contentHost.children(fallback.materialize());
                committedKey = null;
                hasCommittedKey = false;
            }
            Signal.batch(() -> {
                activeController.setError(cause);
                activeController.setPending(false);
            });
        } else if (state == UITaskState.CANCELLED) {
            inFlight = false;
            activeController.setPending(false);
        }
    }

    /// Stacks the optional pending overlay directly over {@link #contentHost}.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float width = limits.minWidth();
        float height = limits.minHeight();
        float alphabetic = Float.NaN;
        float central = Float.NaN;
        var list = activeChildren();
        for (int i = 0; i < list.size(); i++) {
            var child = list.get(i);
            var metrics = cx.layout(child, limits, i == 0 && cx.parentUsesBaseline());
            if (i == 0) {
                alphabetic = metrics.alphabeticBaseline();
                central = metrics.centralBaseline();
            }
            width = Math.max(width, metrics.width());
            height = Math.max(height, metrics.height());
            cx.place(child, 0f, 0f);
        }
        return new LayoutMetrics(width, height, alphabetic, central);
    }

    /// Binds controller and task dispatchers and observes selector and task signals.
    @Override
    protected void onMount() {
    super.onMount();
        activeController.attach(this);
        var dispatchers = environment().get(TaskDispatchers.KEY);
        if (dispatchers == null) {
            throw new IllegalStateException("No TaskDispatchers configured in Environment (TaskDispatchers.KEY)");
        }
        ProgressDeliveryPolicy defaultPolicy = progressPolicy != null
                ? progressPolicy
                : dispatchers.defaultProgressPolicy();
        var restartable = new RestartableTask<D>(runtime(), mountScope(), dispatchers, defaultPolicy);
        this.task = restartable;

        mountScope().effect(() -> {
            double progress = restartable.progressSignal().get();
            runWhenUnguarded(() -> activeController.setProgress(progress));
        });
        mountScope().effect(() -> {
            String message = restartable.messageSignal().get();
            runWhenUnguarded(() -> activeController.setMessage(message));
        });
        mountScope().effect(() -> {
            UITaskState state = restartable.stateSignal().get();
            if (!state.isTerminal()) return;
            long epoch = transitionEpoch;
            @Nullable K targetKey = requestedKey;
            if (targetKey == null) return;
            @Nullable D value = restartable.valueSignal().peek();
            @Nullable Throwable error = restartable.exceptionSignal().peek();
            runWhenUnguarded(() -> handleTaskState(epoch, targetKey, state, value, error));
        });
        mountScope().effect(() -> {
            K next = selector.get();
            runWhenUnguarded(() -> startTransition(next, false));
        });
    }

    /// Cancels in-flight work and detaches the controller on unmount.
    @Override
    protected void onUnmount() {
        transitionEpoch++;
        inFlight = false;
        if (task != null) {
            task.cancel();
            task = null;
        }
        activeController.detach(this, mountId());
        super.onUnmount();
    }
}
