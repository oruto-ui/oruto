package org.glavo.oruto.core.widgets;

import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Switch;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.WindowSizeClass;
import org.glavo.oruto.core.layout.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Switches structural branches after local width changes. Use retained layouts for continuous resizing.
@NotNullByDefault
public final class BreakpointSwitch<K> extends ContainerWidget {
    /// Key for an unconstrained initial mount.
    private final K initial;
    /// Optional mount-time classification.
    private final @Nullable Function<BreakpointSwitch<K>, K> seed;
    /// Physical logical width classifier.
    private final Function<Float, K> classify;
    /// Published branch.
    private final Branch active;

    /// Mount-time initialization is synchronous. Only post-commit changes publish a revision.
    @NotNullByDefault
    private final class Branch implements ReadableSignal<K> {
        /// Current mount-local key.
        private K key;

        /// Starts at the pre-mount key.
        Branch(K key) { this.key = key; }
        /// Subscribers observe discrete layout changes.
        private final org.glavo.oruto.base.reactive.IntSignal revision = Signal.ofInt(0);

        /// Returns the key and subscribes to subsequent changes.
        @Override public K get() { revision.get(); return key; }
        /// Reads the current key without subscribing.
        @Override public K peek() { return key; }
        /// Publishes a change outside layout.
        void publish(K value) {
            if (key.equals(value)) return;
            key = value;
            revision.inc();
        }
    }
    /// Last requested key, including reversals before publication.
    private K pending;
    /// One deferred callback per live mount.
    private boolean scheduled;

    /// Connects the selector to a retained structural switch.
    private BreakpointSwitch(K initial, @Nullable Function<BreakpointSwitch<K>, K> seed,
                             Function<Float, K> classify, Function<K, Widget> builder) {
        this.initial = Objects.requireNonNull(initial);
        this.seed = seed;
        this.classify = Objects.requireNonNull(classify);
        pending = initial;
        active = new Branch(initial);
        children(Switch.of(active, builder));
    }

    /// Starts at an explicit key, then classifies local width.
    public static <K> BreakpointSwitch<K> of(K initialKey, Function<Float, K> classifier, Function<K, Widget> builder) {
        return new BreakpointSwitch<>(initialKey, null, classifier, builder);
    }

    /// Seeds custom thresholds from the configured viewport before measuring local constraints.
    public static <K> BreakpointSwitch<K> ofWidth(Function<Float, K> classifier, Function<K, Widget> builder) {
        return new BreakpointSwitch<>(classifier.apply(800f), node -> {
            @Nullable var viewport = node.runtime().viewportSize();
            if (viewport != null) return classifier.apply(viewport.width());
            float representative = switch (node.environment().get(Environment.WINDOW_SIZE_CLASS)) {
                case COMPACT -> 0;
                case MEDIUM -> 600;
                case EXPANDED -> 840;
                case LARGE -> 1200;
                case EXTRA_LARGE -> 1600;
            };
            return classifier.apply(representative);
        }, classifier, builder);
    }

    /// Selects the compact branch below a physical width threshold.
    public static BreakpointSwitch<Boolean> ofCompact(float breakpoint, Function<Boolean, Widget> builder) {
        AdaptiveLayout.extent(breakpoint);
        return new BreakpointSwitch<>(800f < breakpoint, node -> {
            var env = node.environment();
            if (env.containsLocal(Environment.WINDOW_SIZE_CLASS)
                    && (breakpoint == 600 || breakpoint == 840 || breakpoint == 1200 || breakpoint == 1600)) {
                return env.get(Environment.WINDOW_SIZE_CLASS).isBelow(WindowSizeClass.forWidth(breakpoint));
            }
            @Nullable var viewport = node.runtime().viewportSize();
            return (viewport == null ? 800 : viewport.width()) < breakpoint;
        }, width -> width < breakpoint, builder);
    }

    /// Starts with the logical window class, then adapts to the enclosing container.
    public static BreakpointSwitch<WindowSizeClass> ofSizeClass(Function<WindowSizeClass, Widget> builder) {
        return new BreakpointSwitch<>(WindowSizeClass.MEDIUM, node -> {
            var env = node.environment();
            @Nullable var viewport = node.runtime().viewportSize();
            return viewport == null || env.containsLocal(Environment.WINDOW_SIZE_CLASS)
                    ? env.get(Environment.WINDOW_SIZE_CLASS) : WindowSizeClass.forWidth(viewport.width());
        }, WindowSizeClass::forWidth, builder);
    }

    /// Current structural branch.
    public ReadableSignal<K> activeKey() { return active; }

    /// Selects the first branch before child attachment.
    @Override protected void onMount() {
        scheduled = false;
        pending = seed == null ? initial : Objects.requireNonNull(seed.apply(this));
        active.key = pending;
    }

    /// Publishes local changes outside layout and ignores work from retired mounts.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        if (Float.isFinite(limits.maxWidth())) {
            pending = Objects.requireNonNull(classify.apply(limits.maxWidth()));
            if (!scheduled && !pending.equals(active.peek())) {
                scheduled = true;
                var guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    if (!guard.isAlive()) return;
                    scheduled = false;
                    if (!active.peek().equals(pending)) {
                        active.publish(pending);
                        // Keep the commit cascade open until the new branch has been reconciled.
                        runtime().scheduleAfterCommit(() -> {});
                    }
                });
            }
        }
        return super.measure(cx, limits);
    }
}
