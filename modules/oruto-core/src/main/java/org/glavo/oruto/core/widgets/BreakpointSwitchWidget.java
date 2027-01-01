package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.reactive.EffectScope;
import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.WindowSizeClass;
import org.glavo.oruto.core.layout.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Switches structural branches based on local constraints and reactive inputs. Use retained layouts for continuous resizing.
@NotNullByDefault
public final class BreakpointSwitchWidget<K> extends ContainerWidget {
    /// Key for an unconstrained initial mount.
    private final K initial;
    /// Optional mount-time classification.
    private final @Nullable Function<BreakpointSwitchWidget<K>, K> seed;
    /// Classifier for local dimensions and inherited settings.
    private final Function<AdaptiveContext, K> classify;
    /// Width-only factories retain their original seed and unbounded-width behavior.
    private final boolean contextual;
    /// Last finite local constraints, excluding viewport fallbacks.
    private float lastWidth = -1, lastHeight = -1;
    /// Reused while extents and the environment snapshot remain unchanged.
    private @Nullable AdaptiveContext context;
    /// Tracks the signals read for this particular local size.
    private @Nullable EffectScope observation;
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
    private BreakpointSwitchWidget(K initial, @Nullable Function<BreakpointSwitchWidget<K>, K> seed,
                             Function<AdaptiveContext, K> classify, Function<K, Widget> builder, boolean contextual) {
        this.contextual = contextual;
        this.initial = Objects.requireNonNull(initial);
        this.seed = seed;
        this.classify = Objects.requireNonNull(classify);
        pending = initial;
        active = new Branch(initial);
        children(SwitchWidget.of(active, builder));
    }

    /// Starts at an explicit key, then classifies local width.
    public static <K> BreakpointSwitchWidget<K> of(K initialKey, Function<Float, K> classifier, Function<K, Widget> builder) {
        Objects.requireNonNull(classifier);
        return new BreakpointSwitchWidget<>(initialKey, null, ctx -> classifier.apply(ctx.width()), builder, false);
    }

    /// Seeds custom thresholds from the configured viewport before measuring local constraints.
    public static <K> BreakpointSwitchWidget<K> ofWidth(Function<Float, K> classifier, Function<K, Widget> builder) {
        return new BreakpointSwitchWidget<>(classifier.apply(800f), node -> {
            return classifier.apply(node.fallbackWidth());
        }, ctx -> classifier.apply(ctx.width()), builder, false);
    }

    /// Classifies the configured viewport on mount and observes local dimensions and reactive reads.
    /// Before mounting, the key is evaluated against an 800 by 600 default environment.
    public static <K> BreakpointSwitchWidget<K> ofContext(Function<AdaptiveContext, K> classifier, Function<K, Widget> builder) {
        return ofContext(classifier.apply(new AdaptiveContext(800, 600, Environment.empty())), classifier, builder);
    }

    /// Uses the explicit key only until the mount's initial context is available.
    public static <K> BreakpointSwitchWidget<K> ofContext(K initialKey, Function<AdaptiveContext, K> classifier,
                                                   Function<K, Widget> builder) {
        return new BreakpointSwitchWidget<>(initialKey, null, classifier, builder, true);
    }

    /// Selects the compact branch below a physical width threshold.
    public static BreakpointSwitchWidget<Boolean> ofCompact(float breakpoint, Function<Boolean, Widget> builder) {
        AdaptiveLayout.extent(breakpoint);
        return new BreakpointSwitchWidget<>(800f < breakpoint, node -> {
            var env = node.environment();
            if (env.containsLocal(Environment.WINDOW_SIZE_CLASS)
                    && (breakpoint == 600 || breakpoint == 840 || breakpoint == 1200 || breakpoint == 1600)) {
                return env.get(Environment.WINDOW_SIZE_CLASS).isBelow(WindowSizeClass.forWidth(breakpoint));
            }
            @Nullable var viewport = node.runtime().viewportSize();
            return (viewport == null ? 800 : viewport.width()) < breakpoint;
        }, ctx -> ctx.isWidthBelow(breakpoint), builder, false);
    }

    /// Starts with the logical window class, then adapts to the enclosing container.
    public static BreakpointSwitchWidget<WindowSizeClass> ofSizeClass(Function<WindowSizeClass, Widget> builder) {
        return new BreakpointSwitchWidget<>(WindowSizeClass.MEDIUM, node -> {
            var env = node.environment();
            @Nullable var viewport = node.runtime().viewportSize();
            return viewport == null || env.containsLocal(Environment.WINDOW_SIZE_CLASS)
                    ? env.get(Environment.WINDOW_SIZE_CLASS) : WindowSizeClass.forWidth(viewport.width());
        }, AdaptiveContext::widthSizeClass, builder, false);
    }

    /// Current structural branch.
    public ReadableSignal<K> activeKey() { return active; }

    /// Selects the first branch before child attachment.
    @Override protected void onMount() {
    super.onMount();
        scheduled = false;
        if (contextual) {
            observe(fallbackWidth(), fallbackHeight());
        } else {
            pending = seed == null ? initial : Objects.requireNonNull(seed.apply(this));
            active.key = pending;
        }
    }

    /// Discards all local measurements and subscriptions with the mount.
    @Override protected void onUnmount() {
        lastWidth = lastHeight = -1;
        context = null;
        observation = null;
    }

    /// Resolves an unbounded width without leaking infinity to a classifier.
    private float fallbackWidth() {
        if (lastWidth >= 0) return lastWidth;
        @Nullable var viewport = runtime().viewportSize();
        if (viewport != null) return viewport.width();
        return switch (environment().get(Environment.WINDOW_SIZE_CLASS)) {
            case COMPACT -> 0;
            case MEDIUM -> 600;
            case EXPANDED -> 840;
            case LARGE -> 1200;
            case EXTRA_LARGE -> 1600;
        };
    }

    /// Scroll containers can leave the height unbounded.
    private float fallbackHeight() {
        if (lastHeight >= 0) return lastHeight;
        @Nullable var viewport = runtime().viewportSize();
        if (viewport != null) return viewport.height();
        return switch (environment().get(Environment.WINDOW_HEIGHT_SIZE_CLASS)) {
            case COMPACT -> 0;
            case MEDIUM -> 480;
            case EXPANDED -> 900;
        };
    }

    /// Reuses the snapshot for signal-only changes.
    private AdaptiveContext snapshot(float width, float height) {
        var env = environment();
        if (context == null || context.width() != width || context.height() != height || context.environment() != env)
            context = new AdaptiveContext(width, height, env);
        return context;
    }

    /// Recollects conditional dependencies when a resize changes which inputs the classifier reads.
    private void observe(float width, float height) {
        if (observation != null) observation.close();
        observation = mountScope().childScope();
        observation.effect(() -> {
            boolean initialRead = context == null;
            var next = Objects.requireNonNull(classify.apply(snapshot(width, height)));
            if (initialRead) active.key = pending = next;
            else schedule(next);
        });
    }

    /// Coalesces requests, including reversals before publication.
    private void schedule(K next) {
        pending = next;
        if (scheduled || pending.equals(active.peek())) return;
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

    /// Measures only the current branch. Reactive writes are deferred until after layout.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float w = limits.maxWidth(), h = limits.maxHeight();
        if (Float.isFinite(w)) lastWidth = w;
        else w = fallbackWidth();
        if (Float.isFinite(h)) lastHeight = h;
        else h = fallbackHeight();
        if (contextual) {
            if (context == null || context.width() != w || context.height() != h) observe(w, h);
        } else if (Float.isFinite(limits.maxWidth())) {
            schedule(Objects.requireNonNull(classify.apply(snapshot(w, h))));
        }
        return super.measure(cx, limits);
    }
}
