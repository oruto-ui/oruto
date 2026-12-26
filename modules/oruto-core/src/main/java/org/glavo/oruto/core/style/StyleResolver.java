package org.glavo.oruto.core.style;

import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.StyleSheet.Layer;
import org.glavo.oruto.core.style.StyleSheet.Rule;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Per-mount cascade and presentation cache. Bindings are evaluated only during resolution.
@SuppressWarnings("exports")
@NotNullByDefault
public final class StyleResolver implements AutoCloseable {
    /// One property and the dependency scope of its winning binding.
    @NotNullByDefault
    private static final class Slot<T> {
        /// Typed access to this property's defaults.
        private final StyleKey<T> key;
        /// Presented and target samples.
        private final StyleTrack<T> track;
        /// Highest priority applicable declaration.
        private @Nullable Rule<T> winner;
        /// Cascade origin of the current winner.
        private int priority;
        /// Last subscribed rule.
        private @Nullable Rule<T> binding;
        /// Whether the previous resolution had a local winning declaration.
        private boolean hadLocalWinner;
        /// Value to publish after all binding expressions succeed.
        private T next;
        /// Reactive subscriptions for this expression.
        private @Nullable EffectScope subscriptions;
        /// Deferred pull scheduled on a source change.
        private @Nullable Runnable pending;

        /// Initializes a slot without subscribing to inactive expressions.
        Slot(StyleKey<T> key) {
            this.key = key;
            track = new StyleTrack<>(key);
            next = key.defaultValue();
        }

        /// Releases a binding as soon as it loses precedence.
        void detach() {
            if (subscriptions != null) subscriptions.close();
            subscriptions = null;
            pending = null;
            binding = null;
        }

        /// Evaluates only the winning expression and tracks its current signal dependencies.
        void evaluate(StyleResolver resolver) {
            @Nullable Rule<T> rule = winner;
            if (binding != rule) {
                detach();
                if (rule != null && rule.dynamic()) {
                    try (var child = resolver.owner.beginTentativeChild(job -> {
                        pending = job;
                        resolver.invalidate.run();
                    })) {
                        child.scope().effect(() -> next = Objects.requireNonNull(rule.value().get()));
                        subscriptions = child.commit();
                    }
                } else if (rule != null) {
                    next = rule.value().get();
                }
                binding = rule;
            } else if (pending != null) {
                var job = pending;
                pending = null;
                try {
                    job.run();
                } catch (RuntimeException | Error failure) {
                    detach();
                    throw failure;
                }
            }
            if (rule == null) next = resolver.inherited(key, false);
        }

        /// Samples a configured transition, or follows the inherited presentation directly.
        int present(StyleResolver resolver, long now, boolean reduced) {
            @Nullable TransitionSpec spec = reduced || winner == null && key.inherited() && !track.active() && !hadLocalWinner
                    ? null : resolver.transition(key);
            T instant = winner == null && !reduced ? resolver.inherited(key, true) : next;
            hadLocalWinner = winner != null;
            return track.update(next, instant, spec, now);
        }
    }

    /// Control defaults below all application rules.
    private final StyleSheet defaults;
    /// Widget-local rules.
    private StyleSheet sheet;
    /// Lifetime of all binding effects.
    private final EffectScope owner;
    /// Enqueues a future style phase for this widget.
    private final Runnable invalidate;
    /// Sparse storage only for properties in contributing sheets.
    private final Map<StyleKey<?>, Slot<?>> slots = new LinkedHashMap<>();
    /// Nearest ancestor with a retained style resolver.
    private @Nullable StyleResolver parent;
    /// Last environment used for rule selection.
    private @Nullable Environment environment;
    /// Last pseudo-state combination.
    private int states;
    /// Whether a property is still approaching its target.
    private boolean animating;
    /// True after the resolver has been detached.
    private boolean closed;

    /// Creates a resolver without evaluating any user code.
    public StyleResolver(StyleSheet sheet, EffectScope scope, Runnable invalidate) {
        this(sheet, scope, invalidate, StyleSheet.EMPTY);
    }

    /// Keeps control defaults available across application sheet replacements.
    public StyleResolver(StyleSheet sheet, EffectScope scope, Runnable invalidate, StyleSheet defaults) {
        this.defaults = defaults;
        this.sheet = Objects.requireNonNull(sheet);
        this.owner = Objects.requireNonNull(scope);
        this.invalidate = Objects.requireNonNull(invalidate);
        for (var key : defaults.transitions.keySet()) slot(key);
        for (var key : sheet.transitions.keySet()) slot(key);
    }

    /// Resolves a transition spec from local sheet, active theme, or control defaults.
    private @Nullable TransitionSpec transition(StyleKey<?> key) {
        @Nullable TransitionSpec local = sheet.transitions.get(key);
        if (local != null) return local;
        if (environment != null) {
            @Nullable TransitionSpec themed = environment.get(StyleSheet.THEME).transitions.get(key);
            if (themed != null) return themed;
        }
        return defaults.transitions.get(key);
    }

    /// Disconnects outgoing bindings immediately and retains presentation until the next resolution.
    public void replace(StyleSheet next) {
        if (closed || owner.isDisposed()) throw new IllegalStateException("Detached style resolver");
        if (sheet == next) return;
        sheet = Objects.requireNonNull(next);
        environment = null;
        for (var slot : slots.values()) {
            slot.detach();
            slot.winner = null;
        }
        for (var key : defaults.transitions.keySet()) slot(key);
        for (var key : sheet.transitions.keySet()) slot(key);
    }

    /// Only slots created with this key can be retrieved through it.
    @SuppressWarnings("unchecked")
    private <T> Slot<T> slot(StyleKey<T> key) {
        return (Slot<T>) slots.computeIfAbsent(key, Slot::new);
    }

    /// Applies the highest matching rule in one sheet over earlier sheets.
    private <T> void consider(Rule<T> rule, boolean forced, int priority) {
        if ((states & rule.required()) != rule.required() || rule.layer() == Layer.FORCED && !forced) return;
        var slot = slot(rule.key());
        if (slot.winner != null && slot.winner.layer() == Layer.FORCED && rule.layer() != Layer.FORCED && priority < 2) {
            return;
        }
        if (slot.winner == null || slot.priority < priority || rule.overrides(slot.winner)) {
            slot.winner = rule;
            slot.priority = priority;
        }
    }

    /// Evaluates the theme, widget-local layers, then any environment policy.
    private void select(Environment env) {
        for (var slot : slots.values()) slot.winner = null;
        boolean forced = env.get(Environment.HIGH_CONTRAST);
        for (var rule : defaults.rules) consider(rule, forced, -1);
        var theme = env.get(StyleSheet.THEME);
        for (var rule : theme.rules) {
            if (rule.required() == 0 && rule.key().inherited() && parent != null && parent.environment != null
                    && parent.environment.get(StyleSheet.THEME) == theme) {
                @Nullable var existing = slots.get(rule.key());
                if (existing == null || existing.winner == null) continue;
            }
            consider(rule, forced, 0);
        }
        for (var rule : sheet.rules) consider(rule, forced, 1);
        if (forced) {
            for (var rule : env.get(StyleSheet.FORCED_COLORS).rules) consider(rule, true, 2);
        }
    }

    /// Resolves targets first, then advances presentations. Returns changed dirty-domain bits.
    public int resolve(Environment env, int pseudoStateMask, long frameTimeNanos, @Nullable StyleResolver parent) {
        if (closed || owner.isDisposed()) throw new IllegalStateException("Detached style resolver");
        if (this.parent != parent || (environment != env && !Objects.equals(environment, env))
                || states != pseudoStateMask) {
            this.parent = parent;
            environment = env;
            states = pseudoStateMask;
            select(env);
        }
        // Cache inherited layout and ink inputs once per node, including intermediate wrappers.
        if (parent != null) {
            slot(StyleKey.FONT_SIZE);
            slot(StyleKey.FONT_WEIGHT);
            slot(StyleKey.FOREGROUND);
            for (var key : parent.slots.keySet()) {
                if (key.inherited()) slot(key);
            }
        }
        for (var key : env.get(StyleSheet.THEME).transitions.keySet()) slot(key);
        for (var slot : slots.values()) slot.evaluate(this);
        boolean reduced = env.get(Environment.REDUCED_MOTION);
        int mask = 0;
        animating = false;
        for (var entries = slots.values().iterator(); entries.hasNext();) {
            var slot = entries.next();
            mask |= slot.present(this, frameTimeNanos, reduced);
            animating |= slot.track.active();
            if (slot.winner == null && !slot.key.inherited() && transition(slot.key) == null) {
                entries.remove();
            }
        }
        return mask;
    }

    /// Snapshots cached samples without evaluating bindings or advancing transitions.
    public @Unmodifiable List<StyleInspection> inspect() {
        var entries = new LinkedHashMap<StyleKey<?>, StyleInspection>();
        for (var slot : slots.values()) {
            @Nullable var winner = slot.winner;
            var origin = winner == null ? StyleOrigin.DEFAULT :
                    slot.priority < 0 ? StyleOrigin.CONTROL_DEFAULT : StyleOrigin.APPLICATION;
            entries.put(slot.key, new StyleInspection(slot.key, origin, winner != null && winner.dynamic(),
                    slot.track.active(), slot.track.target, slot.track.presented));
        }
        for (@Nullable var ancestor = parent; ancestor != null; ancestor = ancestor.parent) {
            for (var slot : ancestor.slots.values()) {
                @Nullable var winner = slot.winner;
                if (!slot.key.inherited() || winner == null && !slot.track.active()) continue;
                @Nullable var local = entries.get(slot.key);
                if (local != null && local.origin() != StyleOrigin.DEFAULT) continue;
                entries.put(slot.key, new StyleInspection(slot.key, StyleOrigin.INHERITED,
                        winner != null && winner.dynamic(), slot.track.active() || local != null && local.animating(),
                        target(slot.key), presented(slot.key)));
            }
        }
        return List.copyOf(entries.values());
    }

    /// Returns whether this mount needs another presentation sample.
    public boolean isAnimating() {
        return animating && !owner.isDisposed();
    }

    /// Resolved destination before any transition.
    public <T> T target(StyleKey<T> key) {
        return sample(key, false);
    }

    /// Value to use for drawing and layout at the most recent frame.
    public <T> T presented(StyleKey<T> key) {
        return sample(key, true);
    }

    /// Whether an application declaration overrides a built-in control default.
    public boolean overridesDefault(StyleKey<?> key) {
        @Nullable var slot = slots.get(key);
        return slot != null && slot.winner != null && slot.priority >= 0;
    }

    /// Returns an inherited sample or the property's default.
    private <T> T inherited(StyleKey<T> key, boolean presented) {
        return key.inherited() && parent != null ? parent.sample(key, presented) : key.defaultValue();
    }

    /// Key identity ensures the same type for all stored values.
    @SuppressWarnings("unchecked")
    private <T> T sample(StyleKey<T> key, boolean presented) {
        @Nullable Slot<T> slot = (Slot<T>) slots.get(key);
        if (slot == null) return inherited(key, presented);
        return presented ? slot.track.presented : slot.track.target;
    }

    /// Cancels active subscriptions without disposing the widget's mount.
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        for (var slot : slots.values()) slot.detach();
        slots.clear();
        animating = false;
        parent = null;
    }
}
