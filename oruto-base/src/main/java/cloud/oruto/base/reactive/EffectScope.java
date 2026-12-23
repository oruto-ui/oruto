package cloud.oruto.base.reactive;

import java.util.ArrayList;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Writer-confined owner of effects and LIFO disposal callbacks.
/// Closing a parent also closes its children. Failures are reported after every cleanup has run.
@SuppressWarnings("exports")
@NotNullByDefault
public final class EffectScope implements AutoCloseable {
    /// Owning writer graph.
    private final ReactiveContext context = ReactiveContext.current();
    /// Invalidation scheduler inherited by ordinary children and restartable tasks.
    final Consumer<Runnable> scheduler;
    /// Cleanups in attachment order.
    private final ArrayList<Runnable> actions = new ArrayList<>();
    /// Parent only while attached.
    private @Nullable EffectScope parent;
    /// Stable identity used to detach a closed child.
    private final Runnable detach = this::close;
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

    /// Attaches a child at the current cleanup position.
    private EffectScope child(Consumer<Runnable> dispatch) {
        checkActive();
        var child = new EffectScope(dispatch);
        child.parent = this;
        actions.add(child.detach);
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

    /// Registers a cleanup. Newer callbacks run first.
    public void onDispose(Runnable cleanup) {
        checkActive();
        actions.add(Objects.requireNonNull(cleanup));
    }

    /// Tracks a callback immediately, discarding its subscriptions on initial failure.
    public void effect(Runnable fn) {
        checkActive();
        var effect = new Effect(scheduler, Objects.requireNonNull(fn));
        Runnable cleanup = effect::dispose;
        actions.add(cleanup);
        try {
            context.batch(effect);
        } catch (RuntimeException | Error ex) {
            actions.remove(cleanup);
            effect.dispose();
            throw ex;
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
            if (!parent.disposed) parent.actions.remove(detach);
            parent = null;
        }
        context.batch(this::release);
    }

    /// A cleanup may change signals. Dispatch only after the entire subtree has detached.
    private void release() {
        @Nullable Throwable failure = null;
        while (!actions.isEmpty()) {
            try {
                Signal.untracked(actions.removeLast());
            } catch (RuntimeException | Error ex) {
                if (failure == null) failure = ex;
                else if (failure != ex) failure.addSuppressed(ex);
            }
        }
        if (failure instanceof RuntimeException ex) throw ex;
        if (failure instanceof Error ex) throw ex;
    }
}
