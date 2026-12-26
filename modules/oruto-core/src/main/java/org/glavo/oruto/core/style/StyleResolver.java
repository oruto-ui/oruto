package org.glavo.oruto.core.style;

import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.StyleSheet.Layer;
import org.glavo.oruto.core.style.StyleSheet.Rule;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.ToIntFunction;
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

    /// Whether descendants may see different inherited samples.
    private boolean inheritedChanged;

    /// Reports changed inherited targets or presentations in the latest resolution.
    public boolean inheritedChanged() {
        return inheritedChanged;
    }

    /// Part identity, absent on the owning widget resolver.
    private final @Nullable PartId part;
    /// Active declarations scoped to this resolver.
    private StyleSheet theme = StyleSheet.EMPTY, policy = StyleSheet.EMPTY;
    /// Independent caches for declared parts only.
    private @Nullable Map<PartId, StyleResolver> partResolvers;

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
        this(sheet, scope, invalidate, defaults, null);
    }

    /// Part resolvers use the mount lifetime without inheriting widget properties.
    private StyleResolver(StyleSheet sheet, EffectScope scope, Runnable invalidate, StyleSheet defaults,
                          @Nullable PartId part) {
        this.part = part;
        this.defaults = defaults;
        this.sheet = Objects.requireNonNull(sheet);
        this.owner = Objects.requireNonNull(scope);
        this.invalidate = Objects.requireNonNull(invalidate);
        for (var key : defaults.transitions.keySet()) slot(key);
        for (var key : sheet.transitions.keySet()) slot(key);
    }

    /// Resolves a transition spec from local sheet, active theme, or control defaults.
    private @Nullable TransitionSpec transition(StyleKey<?> key) {
        @Nullable TransitionSpec spec = policy.transitions.get(key);
        if (spec == null) spec = sheet.transitions.get(key);
        if (spec == null) spec = theme.transitions.get(key);
        return spec != null ? spec : defaults.transitions.get(key);
    }

    /// Disconnects outgoing bindings immediately and retains presentation until the next resolution.
    public void replace(StyleSheet next) {
        if (closed || owner.isDisposed()) throw new IllegalStateException("Detached style resolver");
        if (sheet == next) return;
        sheet = Objects.requireNonNull(next);
        environment = null;
        if (partResolvers != null) {
            partResolvers.forEach((id, child) -> child.replace(next.partSheet(id)));
        }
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
        theme = env.get(StyleSheet.THEME);
        policy = forced ? env.get(StyleSheet.FORCED_COLORS) : StyleSheet.EMPTY;
        if (part != null) {
            theme = theme.partSheet(part);
            policy = policy.partSheet(part);
        }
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
            for (var rule : policy.rules) consider(rule, true, 2);
        }
    }

    /// Resolves targets first, then advances presentations. Returns changed dirty-domain bits.
    public int resolve(Environment env, int pseudoStateMask, long frameTimeNanos, @Nullable StyleResolver parent) {
        return resolve(env, pseudoStateMask, frameTimeNanos, parent, null);
    }

    /// Whether part state is needed for this environment and local sheet.
    public boolean needsPartStates(Environment env) {
        if (environment == env) return partResolvers != null;
        return defaults.hasParts() || sheet.hasParts() || env.get(StyleSheet.THEME).hasParts()
                || env.get(Environment.HIGH_CONTRAST) && env.get(StyleSheet.FORCED_COLORS).hasParts();
    }

    /// Resolves widget declarations and the state of each declared part at the same time.
    public int resolve(Environment env, int pseudoStateMask, long frameTimeNanos, @Nullable StyleResolver parent,
                       @Nullable ToIntFunction<PartId> partStateMask) {
        int mask = resolveValues(env, pseudoStateMask, frameTimeNanos, parent);
        if (partResolvers == null) return mask;
        for (var entry : partResolvers.entrySet()) {
            var child = entry.getValue();
            int states = partStateMask == null ? pseudoStateMask : partStateMask.applyAsInt(entry.getKey());
            int changes = child.resolveValues(env, states, frameTimeNanos, null);
            mask |= changes;
            if (changes != 0) mask |= DirtyDomain.PAINT.mask();
            animating |= child.isAnimating();
        }
        return mask;
    }

    /// Reconciles identities only after a sheet or environment change.
    private int reconcileParts() {
        if (!defaults.hasParts() && !theme.hasParts() && !sheet.hasParts() && !policy.hasParts()) {
            if (partResolvers == null) return 0;
            closeParts();
            return DirtyDomain.PAINT.mask();
        }
        if (partResolvers == null) partResolvers = new IdentityHashMap<>();
        int mask = 0;
        for (var entries = partResolvers.entrySet().iterator(); entries.hasNext();) {
            var entry = entries.next();
            var id = entry.getKey();
            if (defaults.parts.containsKey(id) || theme.parts.containsKey(id)
                    || sheet.parts.containsKey(id) || policy.parts.containsKey(id)) continue;
            entry.getValue().close();
            entries.remove();
            mask |= DirtyDomain.PAINT.mask();
        }
        for (var source : List.of(defaults, theme, sheet, policy)) {
            for (var id : source.parts.keySet()) {
                if (!partResolvers.containsKey(id)) {
                    partResolvers.put(id, new StyleResolver(sheet.partSheet(id), owner, invalidate, defaults.partSheet(id), id));
                }
            }
        }
        return mask;
    }

    /// Resolves one set of slots without traversing part declarations.
    private int resolveValues(Environment env, int pseudoStateMask, long frameTimeNanos, @Nullable StyleResolver parent) {
        if (closed || owner.isDisposed()) throw new IllegalStateException("Detached style resolver");
        int mask = 0;
        boolean firstResolution = environment == null;
        boolean inheritedDelta = false;
        boolean changed = environment != env && !Objects.equals(environment, env);
        if (this.parent != parent || changed || states != pseudoStateMask) {
            this.parent = parent;
            environment = env;
            states = pseudoStateMask;
            select(env);
            if (changed) {
                for (var key : theme.transitions.keySet()) slot(key);
                for (var key : policy.transitions.keySet()) slot(key);
                if (part == null) mask |= reconcileParts();
            }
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
        for (var slot : slots.values()) slot.evaluate(this);
        boolean reduced = env.get(Environment.REDUCED_MOTION);
        animating = false;
        for (var entries = slots.values().iterator(); entries.hasNext();) {
            var slot = entries.next();
            // A newly explicit key can match its type default yet replace a different skin fallback.
            boolean present = part != null && (slot.hadLocalWinner || slot.track.active());
            var target = slot.track.target;
            var sample = slot.track.presented;
            mask |= slot.present(this, frameTimeNanos, reduced);
            if (slot.key.inherited() && (firstResolution && slot.winner != null
                    || !Objects.equals(target, slot.track.target) || !Objects.equals(sample, slot.track.presented))) {
                inheritedDelta = true;
            }
            if (part != null && present != (slot.winner != null || slot.track.active())) mask |= DirtyDomain.PAINT.mask();
            animating |= slot.track.active();
            if (slot.winner == null && !slot.key.inherited() && transition(slot.key) == null) {
                entries.remove();
            }
        }
        if (part == null) inheritedChanged = inheritedDelta;
        return mask;
    }

    /// Whether any contributing sheet targets this identity.
    public boolean hasPart(PartId id) {
        return partResolvers != null && partResolvers.containsKey(id);
    }

    /// Whether the skin should use a declaration or in-flight presentation instead of its fallback.
    public boolean hasPartValue(PartId id, StyleKey<?> key) {
        return partSlot(id, key) != null;
    }

    /// Keys retain the type of the slot created for them.
    @SuppressWarnings("unchecked")
    private <T> @Nullable Slot<T> partSlot(PartId id, StyleKey<T> key) {
        @Nullable var child = partResolvers == null ? null : partResolvers.get(id);
        if (child == null) return null;
        @Nullable Slot<T> slot = (Slot<T>) child.slots.get(key);
        return slot != null && (slot.winner != null || slot.track.active()) ? slot : null;
    }

    /// Sampled value, or null when the skin supplies the value.
    public <T> @Nullable T partPresentedOrNull(PartId id, StyleKey<T> key) {
        @Nullable var slot = partSlot(id, key);
        return slot == null ? null : slot.track.presented;
    }

    /// Destination, or null when the skin supplies the value.
    public <T> @Nullable T partTargetOrNull(PartId id, StyleKey<T> key) {
        @Nullable var slot = partSlot(id, key);
        return slot == null ? null : slot.track.target;
    }

    /// Immutable snapshot of each declared part's active values.
    public @Unmodifiable Map<PartId, @Unmodifiable List<StyleInspection>> inspectParts() {
        if (partResolvers == null) return Map.of();
        var snapshot = new IdentityHashMap<PartId, @Unmodifiable List<StyleInspection>>();
        partResolvers.forEach((id, child) -> snapshot.put(id, child.inspect()));
        return Map.copyOf(snapshot);
    }

    /// Snapshots cached samples without evaluating bindings or advancing transitions.
    public @Unmodifiable List<StyleInspection> inspect() {
        var entries = new LinkedHashMap<StyleKey<?>, StyleInspection>();
        for (var slot : slots.values()) {
            @Nullable var winner = slot.winner;
            if (part != null && winner == null && !slot.track.active()) continue;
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

    /// Releases all part-local binding scopes.
    private void closeParts() {
        if (partResolvers == null) return;
        for (var child : partResolvers.values()) child.close();
        partResolvers = null;
    }

    /// Cancels active subscriptions without disposing the widget's mount.
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        closeParts();
        for (var slot : slots.values()) slot.detach();
        slots.clear();
        animating = false;
        parent = null;
    }
}
