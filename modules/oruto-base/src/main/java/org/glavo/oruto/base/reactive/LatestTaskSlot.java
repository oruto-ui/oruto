package org.glavo.oruto.base.reactive;

import org.glavo.oruto.base.CancellationSource;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Writer-confined latest-request-wins slot. Workers use only the cancellation token,
/// then marshal completion back to the writer before calling runIfCurrent.
@SuppressWarnings("exports")
@NotNullByDefault
public final class LatestTaskSlot {
    /// Host mount.
    private final EffectScope owner;
    /// Increasing request identity, never reused.
    private long requestEpoch;
    /// Cancellation source of the current request.
    private @Nullable CancellationSource cancellation;
    /// Retained only until supersession, cancellation or host disposal.
    private @Nullable EffectScope current;
    /// Rejects overlapping replacements from user cleanup callbacks.
    private boolean starting;

    /// The owner retains one cleanup regardless of the number of requests.
    private LatestTaskSlot(EffectScope owner) {
        this.owner = owner;
        owner.onDispose(this::cancelCurrent);
    }

    /// Attaches an idle slot to an active scope.
    public static LatestTaskSlot in(EffectScope owner) {
        return new LatestTaskSlot(owner);
    }

    /// Cancels the previous request and replaces its effect lifetime.
    public TaskHandle start() {
        owner.checkActive();
        if (starting) throw new IllegalStateException("Reentrant task replacement");
        starting = true;
        try {
            cancelCurrent();
            owner.checkActive();
            requestEpoch = Math.incrementExact(requestEpoch);
            var source = new CancellationSource();
            var scope = new EffectScope(owner.scheduler);
            cancellation = source;
            current = scope;
            scope.onDispose(source::cancel);
            return new TaskHandle(requestEpoch, source.token(), scope);
        } finally {
            starting = false;
        }
    }

    /// Checks both the epoch and host lifetime.
    public boolean isCurrent(long epoch) {
        return !owner.isDisposed() && epoch == requestEpoch && current != null && !current.isDisposed();
    }

    /// Runs a writer-side completion only for the currently active request.
    public boolean runIfCurrent(long epoch, Runnable action) {
        if (!isCurrent(epoch)) return false;
        action.run();
        return true;
    }

    /// Invalidates the epoch before invoking any user cleanup.
    public void cancelCurrent() {
        owner.checkThread();
        @Nullable EffectScope scope = current;
        if (scope == null) return;
        current = null;
        Objects.requireNonNull(cancellation).cancel();
        cancellation = null;
        scope.close();
    }
}
