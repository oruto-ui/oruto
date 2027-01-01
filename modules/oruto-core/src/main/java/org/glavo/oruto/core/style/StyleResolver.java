package org.glavo.oruto.core.style;

import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReactiveContext;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.animation.AnimationTransaction;
import org.glavo.oruto.core.animation.TransactionPolicy;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.StyleSheet.Layer;
import org.glavo.oruto.core.style.StyleSheet.Rule;
import org.glavo.oruto.scene.composition.CompositionCurve;
import org.glavo.oruto.scene.composition.CompositionRepeat;
import org.glavo.oruto.scene.composition.CompositionSpring;
import org.glavo.oruto.scene.composition.ScalarMotion;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.ToIntFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Per-mount cascade and presentation cache. Bindings are evaluated only during resolution.
@NotNullByDefault
public final class StyleResolver implements AutoCloseable {
    /// One property and the dependency scope of its winning binding.
    @NotNullByDefault
    private static final class Slot<T> {
        /// Typed access to this property's defaults.
        private final StyleKey<T> key;
        /// Presented and target samples.
        private final StyleTrack<T> track;
        /// Render-side presentation for a widget opacity or transform channel.
        private @Nullable ScalarMotion offloadedMotion;
        /// Implicit timing lasts until the current destination changes or settles.
        private @Nullable TransitionSpec implicit;
        /// Individual dynamic bindings can have different causes within one widget.
        private @Nullable AnimationTransaction bindingCause;
        /// Whether a queued pull supplied this resolution's value.
        private boolean pulled;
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
            pulled = false;
            bindingCause = null;
            @Nullable Rule<T> rule = winner;
            if (binding != rule) {
                detach();
                if (rule != null && rule.dynamic()) {
                    try (var child = resolver.owner.beginTentativeChild(job -> {
                        pending = job;
                        resolver.invalidate.run();
                    })) {
                        child.scope().effect(() -> {
                            next = Objects.requireNonNull(rule.value().get());
                            bindingCause = ReactiveContext.mutationCause() instanceof AnimationTransaction tx ? tx : null;
                        });
                        subscriptions = child.commit();
                    }
                } else if (rule != null) {
                    next = rule.value().get();
                }
                binding = rule;
            } else if (pending != null) {
                pulled = true;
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
        int present(StyleResolver resolver, long now, boolean reduced, @Nullable AnimationTransaction commitTx,
                    TransactionPolicy policy) {
            @Nullable var tx = pulled ? bindingCause : commitTx;
            bindingCause = null;
            reduced |= policy == TransactionPolicy.DISABLE_ALL || tx != null && tx.disablesAnimation();
            @Nullable TransitionSpec spec = reduced ? null : resolver.transition(key);
            if (reduced || spec != null || !track.target.equals(next)) {
                implicit = null;
                if (!reduced && spec == null && tx != null && policy == TransactionPolicy.INHERIT
                        && key.domain() == DirtyDomain.PAINT && key.interpolator() != null
                        && (winner != null || hadLocalWinner)) {
                    implicit = tx.spec();
                    if (implicit != null && !track.initialized()) {
                        var baseline = resolver.inherited(key, true);
                        track.update(baseline, baseline, null, now);
                    }
                }
            }
            if (spec == null) spec = implicit;
            if (winner == null && key.inherited() && !track.active() && !hadLocalWinner) spec = null;
            T instant = winner == null && !reduced ? resolver.inherited(key, true) : next;
            hadLocalWinner = winner != null;
            if (resolver.part == null && spec != null && track.initialized() && isVisualChannel(key)) {
                if (spec instanceof SpringTransition spring && spring.spec().damping() > 0) {
                    return offload(now, resolver.compositionTimeNanos, spring, null);
                }
                if (spec instanceof TweenTransition tween && tween.durationNanos() > 0) {
                    @Nullable var curve = tween.easing().toCompositionCurve();
                    if (curve != null) return offload(now, resolver.compositionTimeNanos, tween, curve);
                }
            }
            if (offloadedMotion == null) return track.update(next, instant, spec, now);

            // Hand an interrupted channel back to the UI at its actual visual position.
            T current = reduced ? next : presented(resolver.compositionTimeNanos);
            offloadedMotion = null;
            track.update(current, current, null, now);
            return DirtyDomain.PAINT.mask() | track.update(next, instant, spec, now);
        }

        /// Only built-in scalar channels have independent scene decorators.
        private static boolean isVisualChannel(StyleKey<?> key) {
            return key == StyleKey.OPACITY || key == StyleKey.TRANSLATE_X || key == StyleKey.TRANSLATE_Y
                    || key == StyleKey.SCALE_X || key == StyleKey.SCALE_Y || key == StyleKey.ROTATION;
        }

        /// Publishes new destinations once and retires settled motion during ordinary resolution.
        private int offload(long now, long hostTime, TransitionSpec spec, @Nullable CompositionCurve curve) {
            int changes = 0;
            if (offloadedMotion != null && !offloadedMotion.isActiveAt(hostTime)) {
                offloadedMotion = null;
                changes = DirtyDomain.PAINT.mask();
            }
            // A replacement sheet can make an in-flight UI transition eligible for composition.
            if (track.active()) changes |= track.update(track.target, track.target, spec, now);
            if (track.target.equals(next) && !track.active()) return changes;

            var current = offloadedMotion != null ? offloadedMotion : new ScalarMotion.Constant((Float) track.presented);
            float destination = (Float) next;
            ScalarMotion redirected = switch (spec) {
                case SpringTransition spring -> {
                    var sp = spring.spec();
                    yield current.redirectToSpring(destination, hostTime,
                            new CompositionSpring(sp.stiffness(), sp.damping(), sp.mass(), sp.restThreshold()));
                }
                case TweenTransition tween -> {
                    var easing = Objects.requireNonNull(curve);
                    // A fresh tween follows the authored easing. Only interruptions need tangent correction.
                    yield current.isConstant()
                            ? new ScalarMotion.Tween(current.endpointValue(), destination, hostTime,
                                    tween.durationNanos(), easing, CompositionRepeat.ONCE)
                            : current.redirectToTween(destination, hostTime, tween.durationNanos(), easing);
                }
            };
            offloadedMotion = redirected.isConstant() ? null : redirected;
            track.update(next, next, null, now);
            return DirtyDomain.PAINT.mask();
        }

        /// Only Float keys can acquire offloaded motion. The logical track stores the endpoint.
        @SuppressWarnings("unchecked")
        private T presented(long hostTime) {
            if (offloadedMotion == null) return track.presented;
            float value = offloadedMotion.sample(hostTime);
            return (T) Float.valueOf(key == StyleKey.OPACITY ? Math.clamp(value, 0f, 1f) : value);
        }
    }

    /// Monotonic sample time of the latest resolution, unaffected by UI time scaling.
    private long compositionTimeNanos;

    /// Inherited keys whose resolved target or presentation changed in the latest resolution.
    private @Nullable Set<StyleKey<?>> changedInherited;

    /// Whether this resolver has completed at least one resolution (survives {@link #replace}).
    private boolean everResolved;

    /// Reports changed inherited targets or presentations in the latest resolution.
    public boolean inheritedChanged() {
        return changedInherited != null && !changedInherited.isEmpty();
    }

    /// Reports whether the specified inherited key changed during the latest resolution.
    public boolean inheritedChanged(StyleKey<?> key) {
        return changedInherited != null && changedInherited.contains(key);
    }

    /// Records an inherited key whose effective value changed for descendants.
    private void markInheritedChanged(StyleKey<?> key) {
        if (changedInherited == null) changedInherited = new HashSet<>();
        changedInherited.add(key);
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
        return resolve(env, pseudoStateMask, frameTimeNanos, frameTimeNanos, parent, partStateMask);
    }

    /// Uses UI time for layout and paint transitions and raw host time for independent composition.
    public int resolve(Environment env, int pseudoStateMask, long frameTimeNanos, long hostTimeNanos,
                       @Nullable StyleResolver parent, @Nullable ToIntFunction<PartId> partStateMask) {
        return resolve(env, pseudoStateMask, frameTimeNanos, hostTimeNanos, parent, partStateMask,
                null, TransactionPolicy.INHERIT);
    }

    /// Applies the causal transaction only to eligible changes. Local timing takes precedence.
    /// Pass null for the initial mount. A later declaration starts at its inherited or default value.
    public int resolve(Environment env, int pseudoStateMask, long frameTimeNanos, long hostTimeNanos,
                       @Nullable StyleResolver parent, @Nullable ToIntFunction<PartId> partStateMask,
                       @Nullable AnimationTransaction commitTx, TransactionPolicy policy) {
        return resolve(env, pseudoStateMask, frameTimeNanos, hostTimeNanos, parent, partStateMask,
                commitTx, policy, !env.effectiveAnimationsEnabled());
    }

    /// Resolves declarations with an explicit {@code reducedMotion} flag derived from widget and OS policy.
    public int resolve(Environment env, int pseudoStateMask, long frameTimeNanos, long hostTimeNanos,
                       @Nullable StyleResolver parent, @Nullable ToIntFunction<PartId> partStateMask,
                       @Nullable AnimationTransaction commitTx, TransactionPolicy policy, boolean reducedMotion) {
        compositionTimeNanos = hostTimeNanos;
        int mask = resolveValues(env, pseudoStateMask, frameTimeNanos, parent, commitTx, policy, reducedMotion);
        if (partResolvers == null) return mask;
        for (var entry : partResolvers.entrySet()) {
            var child = entry.getValue();
            int states = partStateMask == null ? pseudoStateMask : partStateMask.applyAsInt(entry.getKey());
            int changes = child.resolveValues(env, states, frameTimeNanos, null, commitTx, policy, reducedMotion);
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
    private int resolveValues(Environment env, int pseudoStateMask, long frameTimeNanos, @Nullable StyleResolver parent,
                              @Nullable AnimationTransaction commitTx, TransactionPolicy policy, boolean reduced) {
        if (closed || owner.isDisposed()) throw new IllegalStateException("Detached style resolver");
        int mask = 0;
        boolean firstResolution = !everResolved;
        everResolved = true;
        if (part == null) changedInherited = null;
        @Nullable StyleResolver oldParent = this.parent;
        boolean parentChanged = oldParent != parent;
        boolean changed = environment != env && !Objects.equals(environment, env);
        if (parentChanged || changed || states != pseudoStateMask) {
            this.parent = parent;
            environment = env;
            states = pseudoStateMask;
            select(env);
            if (changed) {
                for (var key : theme.transitions.keySet()) slot(key);
                for (var key : this.policy.transitions.keySet()) slot(key);
                if (part == null) mask |= reconcileParts();
            }
        }
        // Inherited properties without local declarations or transitions resolve lazily through parent,
        // avoiding eager Slot/StyleTrack allocations on pure layout containers.
        for (var slot : slots.values()) slot.evaluate(this);
        animating = false;
        for (var entries = slots.values().iterator(); entries.hasNext();) {
            var slot = entries.next();
            // A newly explicit key can match its type default yet replace a different skin fallback.
            boolean present = part != null && (slot.hadLocalWinner || slot.track.active());
            var target = slot.track.target;
            var sample = slot.track.presented;
            mask |= slot.present(this, frameTimeNanos, reduced, commitTx, policy);
            if (!slot.track.active() && slot.offloadedMotion == null) slot.implicit = null;
            if (part == null && slot.key.inherited() && (firstResolution && slot.winner != null
                    || !Objects.equals(target, slot.track.target) || !Objects.equals(sample, slot.track.presented))) {
                markInheritedChanged(slot.key);
            }
            if (part != null && present != (slot.winner != null || slot.track.active())) mask |= DirtyDomain.PAINT.mask();
            animating |= slot.track.active();
            if (slot.winner == null && !slot.key.inherited() && transition(slot.key) == null && slot.implicit == null) {
                entries.remove();
            }
        }
        if (part == null) {
            if (parent != null && parent.changedInherited != null) {
                for (var key : parent.changedInherited) {
                    if (!slots.containsKey(key)) {
                        markInheritedChanged(key);
                        mask |= key.domain().mask();
                    }
                }
            }
            if (parentChanged && oldParent != null) {
                mask |= propagateReparentedInherited(oldParent, parent);
            }
        }
        return mask;
    }

    /// Detects inherited key changes when a node moves between parents without materializing slots.
    private int propagateReparentedInherited(StyleResolver oldParent, @Nullable StyleResolver newParent) {
        int mask = 0;
        for (@Nullable var ancestor = oldParent; ancestor != null; ancestor = ancestor.parent) {
            for (var key : ancestor.slots.keySet()) {
                if (!key.inherited() || slots.containsKey(key)) continue;
                if (changedInherited != null && changedInherited.contains(key)) continue;
                var before = oldParent.sample(key, true);
                var after = newParent == null ? key.defaultValue() : newParent.sample(key, true);
                if (!Objects.equals(before, after)) {
                    markInheritedChanged(key);
                    mask |= key.domain().mask();
                }
            }
        }
        for (@Nullable var ancestor = newParent; ancestor != null; ancestor = ancestor.parent) {
            for (var key : ancestor.slots.keySet()) {
                if (!key.inherited() || slots.containsKey(key)) continue;
                if (changedInherited != null && changedInherited.contains(key)) continue;
                var before = oldParent.sample(key, true);
                var after = newParent.sample(key, true);
                if (!Objects.equals(before, after)) {
                    markInheritedChanged(key);
                    mask |= key.domain().mask();
                }
            }
        }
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

    /// Computes the full on-demand style cascade for {@code widget} without allocating or storing a resolver.
    public static @Unmodifiable List<StylePropertyTrace> inspectCascade(Widget widget) {
        return Objects.requireNonNull(widget, "widget").inspectStyleCascade();
    }

    /// Computes an on-demand cascade snapshot from raw widget inputs when no {@link StyleResolver} is materialized.
    public static @Unmodifiable List<StylePropertyTrace> inspectCascade(
            Environment env, int pseudoStateMask, StyleSheet defaults, StyleSheet local,
            @Nullable StyleResolver parent) {
        Objects.requireNonNull(env, "env");
        Objects.requireNonNull(defaults, "defaults");
        Objects.requireNonNull(local, "local");
        return buildCascade(env, pseudoStateMask, defaults, local, null, parent, Map.of(), 0L);
    }

    /// Computes the full on-demand style cascade for this resolver's active sheets and pseudo-states.
    public @Unmodifiable List<StylePropertyTrace> inspectCascade() {
        @Nullable Environment env = environment;
        if (env == null) return List.of();
        return buildCascade(env, states, defaults, sheet, part, parent, slots, compositionTimeNanos);
    }

    /// Computes the full on-demand style cascade for each declared part resolver.
    public @Unmodifiable Map<PartId, @Unmodifiable List<StylePropertyTrace>> inspectPartCascades() {
        if (partResolvers == null) return Map.of();
        var snapshot = new IdentityHashMap<PartId, @Unmodifiable List<StylePropertyTrace>>();
        partResolvers.forEach((id, child) -> snapshot.put(id, child.inspectCascade()));
        return Map.copyOf(snapshot);
    }

    /// Mutable candidate accumulator used exclusively during on-demand cascade inspection.
    @NotNullByDefault
    private static final class CandidateEntry {
        final Rule<?> rule;
        final int sheetPriority;
        final StyleOrigin origin;
        final int rank;
        final String valueSummary;
        boolean winning;

        CandidateEntry(Rule<?> rule, int sheetPriority, StyleOrigin origin, int rank, String valueSummary) {
            this.rule = rule;
            this.sheetPriority = sheetPriority;
            this.origin = origin;
            this.rank = rank;
            this.valueSummary = valueSummary;
        }
    }

    /// Builds an immutable, priority-ordered cascade trace without subscribing to any reactive signals.
    private static @Unmodifiable List<StylePropertyTrace> buildCascade(
            Environment env, int pseudoStateMask, StyleSheet defaults, StyleSheet local,
            @Nullable PartId part, @Nullable StyleResolver parent,
            Map<StyleKey<?>, Slot<?>> slots, long hostTimeNanos) {
        boolean forced = env.get(Environment.HIGH_CONTRAST);
        StyleSheet theme = env.get(StyleSheet.THEME);
        StyleSheet policy = forced ? env.get(StyleSheet.FORCED_COLORS) : StyleSheet.EMPTY;
        if (part != null) {
            theme = theme.partSheet(part);
            policy = policy.partSheet(part);
        }
        var candidatesByKey = new LinkedHashMap<StyleKey<?>, ArrayList<CandidateEntry>>();
        var winnersByKey = new LinkedHashMap<StyleKey<?>, CandidateEntry>();
        collectSheet(defaults, -1, pseudoStateMask, forced, part, slots, candidatesByKey, winnersByKey, null, null);
        collectSheet(theme, 0, pseudoStateMask, forced, part, slots, candidatesByKey, winnersByKey, parent, theme);
        collectSheet(local, 1, pseudoStateMask, forced, part, slots, candidatesByKey, winnersByKey, null, null);
        if (forced) {
            collectSheet(policy, 2, pseudoStateMask, true, part, slots, candidatesByKey, winnersByKey, null, null);
        }

        // Ensure inherited keys declared on ancestors appear in the trace even without a local declaration.
        var inheritedSources = new LinkedHashMap<StyleKey<?>, Boolean>();
        if (part == null) {
            for (@Nullable var ancestor = parent; ancestor != null; ancestor = ancestor.parent) {
                for (var slot : ancestor.slots.values()) {
                    if (!slot.key.inherited() || slot.winner == null && !slot.track.active()) continue;
                    boolean dyn = slot.winner != null && slot.winner.dynamic();
                    inheritedSources.putIfAbsent(slot.key, dyn);
                }
            }
            for (var key : inheritedSources.keySet()) {
                candidatesByKey.computeIfAbsent(key, _ -> new ArrayList<>());
            }
            if (parent != null) {
                for (var core : List.of(StyleKey.FONT_SIZE, StyleKey.FONT_WEIGHT, StyleKey.FOREGROUND)) {
                    candidatesByKey.computeIfAbsent(core, _ -> new ArrayList<>());
                }
            }
        }
        for (var key : slots.keySet()) {
            candidatesByKey.computeIfAbsent(key, _ -> new ArrayList<>());
        }

        var traces = new ArrayList<StylePropertyTrace>(candidatesByKey.size());
        for (var entry : candidatesByKey.entrySet()) {
            StyleKey<?> key = entry.getKey();
            var matched = entry.getValue();
            @Nullable var winningEntry = winnersByKey.get(key);
            if (winningEntry != null) winningEntry.winning = true;

            @Nullable Slot<?> slot = slots.get(key);
            boolean animating = slot != null && (slot.track.active() || slot.offloadedMotion != null);
            String resolvedValue;
            String presentedValue;
            if (slot != null) {
                resolvedValue = String.valueOf(slot.track.target);
                presentedValue = String.valueOf(slot.presented(hostTimeNanos));
            } else if (winningEntry != null) {
                resolvedValue = winningEntry.valueSummary;
                presentedValue = winningEntry.valueSummary;
            } else if (key.inherited() && parent != null) {
                resolvedValue = String.valueOf(parent.sample(key, false));
                presentedValue = String.valueOf(parent.sample(key, true));
            } else {
                resolvedValue = String.valueOf(key.defaultValue());
                presentedValue = resolvedValue;
            }

            var candidateTraces = new ArrayList<StyleCandidateTrace>(matched.size() + 1);
            StyleOrigin winningOrigin;
            for (var c : matched) {
                candidateTraces.add(new StyleCandidateTrace(
                        c.origin,
                        pseudoStateSet(c.rule.required()),
                        c.rank,
                        c.rule.dynamic(),
                        c.winning,
                        c.valueSummary));
            }
            @Nullable Boolean inheritedDynamic = inheritedSources.get(key);
            if (part == null && key.inherited() && parent != null && inheritedDynamic != null) {
                boolean inheritedWon = winningEntry == null;
                String inheritedSummary = String.valueOf(parent.sample(key, false));
                candidateTraces.add(new StyleCandidateTrace(
                        StyleOrigin.INHERITED,
                        Set.of(),
                        0,
                        inheritedDynamic,
                        inheritedWon,
                        inheritedSummary));
                winningOrigin = winningEntry != null ? winningEntry.origin : StyleOrigin.INHERITED;
            } else if (winningEntry != null) {
                winningOrigin = winningEntry.origin;
            } else {
                String defSummary = String.valueOf(key.defaultValue());
                candidateTraces.add(new StyleCandidateTrace(
                        StyleOrigin.DEFAULT,
                        Set.of(),
                        -1,
                        false,
                        true,
                        defSummary));
                winningOrigin = StyleOrigin.DEFAULT;
            }

            candidateTraces.sort((a, b) -> {
                if (a.winning() != b.winning()) return a.winning() ? -1 : 1;
                return Integer.compare(b.priority(), a.priority());
            });
            traces.add(new StylePropertyTrace(
                    key,
                    key.name(),
                    resolvedValue,
                    presentedValue,
                    animating,
                    winningOrigin,
                    candidateTraces));
        }
        traces.sort(Comparator.comparing(StylePropertyTrace::keyName));
        return List.copyOf(traces);
    }

    /// Evaluates one stylesheet layer using the exact precedence rules of {@link #consider}.
    private static void collectSheet(
            StyleSheet sheet, int sheetPriority, int states, boolean forced, @Nullable PartId part,
            Map<StyleKey<?>, Slot<?>> slots,
            Map<StyleKey<?>, ArrayList<CandidateEntry>> candidatesByKey,
            Map<StyleKey<?>, CandidateEntry> winnersByKey,
            @Nullable StyleResolver parentForThemeSkip, @Nullable StyleSheet activeThemeForSkip) {
        for (var rule : sheet.rules) {
            if (sheetPriority == 0 && rule.required() == 0 && rule.key().inherited()
                    && parentForThemeSkip != null && parentForThemeSkip.environment != null
                    && activeThemeForSkip != null
                    && parentForThemeSkip.environment.get(StyleSheet.THEME) == activeThemeForSkip) {
                @Nullable var existing = winnersByKey.get(rule.key());
                if (existing == null) continue;
            }
            if ((states & rule.required()) != rule.required() || rule.layer() == Layer.FORCED && !forced) continue;
            StyleOrigin origin = originFor(rule, sheetPriority, part);
            int rank = rankFor(rule, sheetPriority);
            @Nullable Slot<?> slot = slots.get(rule.key());
            String summary = candidateValueSummary(rule, slot);
            var candidate = new CandidateEntry(rule, sheetPriority, origin, rank, summary);
            candidatesByKey.computeIfAbsent(rule.key(), _ -> new ArrayList<>()).add(candidate);
            @Nullable var previous = winnersByKey.get(rule.key());
            if (previous != null && previous.rule.layer() == Layer.FORCED
                    && rule.layer() != Layer.FORCED && sheetPriority < 2) {
                continue;
            }
            if (previous == null || previous.sheetPriority < sheetPriority || rule.overrides(previous.rule)) {
                winnersByKey.put(rule.key(), candidate);
            }
        }
    }

    /// Maps a rule's sheet priority and layer to its fine-grained {@link StyleOrigin}.
    private static StyleOrigin originFor(Rule<?> rule, int sheetPriority, @Nullable PartId part) {
        if (sheetPriority < 0) return StyleOrigin.CONTROL_DEFAULT;
        if (sheetPriority == 0) return StyleOrigin.THEME_SHEET;
        if (sheetPriority >= 2) return StyleOrigin.INLINE_OVERRIDE;
        if (part != null) return StyleOrigin.PART_SHEET;
        return rule.layer() == Layer.INLINE || rule.layer() == Layer.FORCED
                ? StyleOrigin.INLINE_OVERRIDE
                : StyleOrigin.LOCAL_SHEET;
    }

    /// Computes a monotonic integer priority matching {@link #consider}'s precedence order.
    private static int rankFor(Rule<?> rule, int sheetPriority) {
        int base = switch (sheetPriority) {
            case -1 -> 100;
            case 0 -> 200;
            case 1 -> rule.layer() == Layer.FORCED ? 400 : 300;
            default -> 500;
        };
        return base + rule.layer().ordinal() * 16 + Integer.bitCount(rule.required());
    }

    /// Formats a rule's value without subscribing reactive signals or re-evaluating active winning bindings.
    private static String candidateValueSummary(Rule<?> rule, @Nullable Slot<?> slot) {
        if (slot != null && slot.winner == rule) {
            return String.valueOf(slot.track.target);
        }
        if (!rule.dynamic()) {
            try {
                return String.valueOf(rule.value().get());
            } catch (RuntimeException ex) {
                return "<error>";
            }
        }
        try {
            return String.valueOf(Signal.untracked(rule.value()));
        } catch (RuntimeException ex) {
            return "<dynamic>";
        }
    }

    /// Decodes a pseudo-state bitmask into an immutable set of active enum constants.
    private static @Unmodifiable Set<PseudoState> pseudoStateSet(int mask) {
        if (mask == 0) return Set.of();
        var set = EnumSet.noneOf(PseudoState.class);
        for (var state : PseudoState.values()) {
            if ((mask & state.mask()) != 0) set.add(state);
        }
        return Set.copyOf(set);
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
                    slot.track.active() || slot.offloadedMotion != null, slot.track.target,
                    slot.presented(compositionTimeNanos)));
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
        if (part == null && parent != null) {
            for (var core : List.of(StyleKey.FONT_SIZE, StyleKey.FONT_WEIGHT, StyleKey.FOREGROUND)) {
                entries.computeIfAbsent(core, key -> new StyleInspection(key, StyleOrigin.DEFAULT,
                        false, false, key.defaultValue(), key.defaultValue()));
            }
        }
        return List.copyOf(entries.values());
    }

    /// Returns the independent channel retained at the last resolution, if any.
    public @Nullable ScalarMotion offloadedMotion(StyleKey<Float> key) {
        @Nullable var slot = slots.get(key);
        return slot == null ? null : slot.offloadedMotion;
    }

    /// Whether this widget has a visual transform declaration or transition.
    public boolean hasTransformStyle() {
        return slots.containsKey(StyleKey.TRANSLATE_X) || slots.containsKey(StyleKey.TRANSLATE_Y)
                || slots.containsKey(StyleKey.SCALE_X) || slots.containsKey(StyleKey.SCALE_Y)
                || slots.containsKey(StyleKey.ROTATION);
    }

    /// Returns whether this mount needs another UI-thread presentation sample.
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
        return presented ? slot.presented(compositionTimeNanos) : slot.track.target;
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
        changedInherited = null;
        animating = false;
        parent = null;
    }
}
