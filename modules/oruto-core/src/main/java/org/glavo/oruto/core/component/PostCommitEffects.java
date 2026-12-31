package org.glavo.oruto.core.component;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.MountGuard;
import org.glavo.oruto.core.UIRuntime;
import org.jetbrains.annotations.NotNullByDefault;

/// Schedules mount-scoped reactive effects and watches on Phase 8 ({@code POST_COMMIT_EFFECTS}).
@NotNullByDefault
final class PostCommitEffects {
    /// Utility holder.
    private PostCommitEffects() {}

    /// Registers an effect or watch inside a child scope whose initial run and subsequent invalidations
    /// execute in Phase 8 after layout and projection, pausing cleanly under hidden activities.
    static Subscription schedule(UIRuntime runtime, EffectScope mountScope, MountGuard guard,
                                 Consumer<EffectScope> registerOnPostScope) {
        Objects.requireNonNull(runtime, "runtime");
        Objects.requireNonNull(mountScope, "mountScope");
        Objects.requireNonNull(guard, "guard");
        Objects.requireNonNull(registerOnPostScope, "registerOnPostScope");
        EffectScope postScope = mountScope.childScope(job -> runtime.scheduleAfterCommit(() -> {
            if (guard.isAlive()) job.run();
        }));
        // Defer initial registration so build()-time calls never run synchronously before layout completes.
        runtime.scheduleAfterCommit(() -> {
            if (guard.isAlive() && !postScope.isDisposed()) {
                registerOnPostScope.accept(postScope);
            }
        });
        return postScope::close;
    }
}
