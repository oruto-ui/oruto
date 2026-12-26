package org.glavo.oruto.core.component;

import org.glavo.oruto.core.StateOwner;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;

/// Builds one description per mount. Reactive dependencies belong to bindings and effects.
@SuppressWarnings("exports")
@NotNullByDefault
public abstract class Component extends Widget {
    /// May be supplied by a compatible replacement.
    private final StateOwner owner;

    /// Allocates independent persistent state.
    protected Component() {
        this(new StateOwner());
    }

    /// Reuses compatible state without retaining earlier subscriptions.
    protected Component(StateOwner owner) {
        this.owner = Objects.requireNonNull(owner);
    }

    /// Stable owner across live moves or compatible remounts.
    public final StateOwner stateOwner() {
        return owner;
    }

    /// Retrieves state before or during build.
    protected final <T> T state(String key, Supplier<T> initializer) {
        return owner.state(key, initializer);
    }

    /// Called exactly once for each attempted mount.
    protected abstract Widget build(BuildContext cx);

    /// Whether to paint the component's styled background, shadow and border behind its child.
    /// Decoration does not affect measurement. The component reserves its own content insets.
    public boolean paintsDecoration() { return false; }

    /// Builds only within the local initialization barrier.
    @Override
    final void attach() {
        owner.initialize(() -> {
            var child = host().initialize(() -> build(new BuildContext(this, owner)));
            host().replace(this, List.of(child));
        });
    }

    /// Discards the description when its mount ends.
    @Override
    final void detach() {
        clearGenerated();
    }
}
