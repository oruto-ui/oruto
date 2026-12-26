package org.glavo.oruto.core.component;

import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.LatestTaskSlot;
import org.glavo.oruto.core.MountGuard;
import org.glavo.oruto.core.StateOwner;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.environment.Environment;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable mount capture for a single component build and later event handlers.
@SuppressWarnings("exports")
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
    private final UiRuntime runtime;

    /// Captures the generation before invoking user code.
    BuildContext(Component component, StateOwner owner) {
        this.owner = owner;
        scope = component.mountScope();
        environment = component.environment();
        guard = component.mountGuard();
        runtime = component.host().runtime();
    }

    /// UI writer, including its animation clock.
    public UiRuntime runtime() {
        return runtime;
    }

    /// Lifetime for effects, callbacks and timers.
    public EffectScope scope() {
        return scope;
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

    /// Persistent state initialized on first use.
    public <T> T state(String key, Supplier<T> initializer) {
        return owner.state(key, initializer);
    }

    /// Unboxed persistent counter.
    public IntSignal intState(String key, int initialValue) {
        return owner.intState(key, initialValue);
    }
}
