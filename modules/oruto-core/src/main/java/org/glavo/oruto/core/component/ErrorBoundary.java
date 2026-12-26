package org.glavo.oruto.core.component;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;

/// Catches a descendant failure and lazily mounts one replacement per binding.
@SuppressWarnings("exports")
@NotNullByDefault
public final class ErrorBoundary extends Widget {
    /// Original description for later remounts.
    private final Widget child;
    /// Lazy recovery factory.
    private final Function<Throwable, ? extends Widget> fallback;
    /// A failing fallback must escalate to the next boundary.
    boolean recovering;

    /// Creates a new fault-isolation boundary.
    public ErrorBoundary(Widget child, Function<Throwable, ? extends Widget> fallback) {
        this.child = Objects.requireNonNull(child);
        this.fallback = Objects.requireNonNull(fallback);
    }

    /// Starts a fresh binding.
    @Override
    void attach() {
        recovering = false;
        host().replace(this, List.of(child));
    }

    /// Retires the failed subtree before creating the replacement.
    void recover(Throwable fault) {
        recovering = true;
        host().replace(this, List.of());
        var replacement = host().initialize(() -> fallback.apply(fault));
        host().replace(this, List.of(replacement));
    }

    /// Restores the original description for a possible later mount.
    @Override
    void detach() {
        clearGenerated();
    }
}
