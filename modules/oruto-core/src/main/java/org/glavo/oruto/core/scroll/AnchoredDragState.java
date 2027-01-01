package org.glavo.oruto.core.scroll;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.FloatSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.animation.SpringState;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reusable multi-anchor drag and spring-settling state machine with built-in four-phase
/// {@link NestedScrollConnection} handoff and Zero-Idle-Cost ticking.
@NotNullByDefault
public final class AnchoredDragState<T> {
    /// Settled logical anchor value.
    private final Signal<T> currentValue;
    /// Active target anchor during dragging or settling.
    private final Signal<T> targetValue;
    /// Reactive continuous position in logical pixels ({@link Float#NaN} until anchors resolve).
    private final FloatSignal offsetSignal;
    /// Whether a user drag gesture is currently active.
    private final BooleanSignal draggingSignal = Signal.ofBoolean(false);
    /// Whether a spring settling animation is currently active.
    private final BooleanSignal settlingSignal = Signal.ofBoolean(false);
    /// Latest live position updated synchronously during drag and ticker frames.
    private float liveOffset = Float.NaN;
    /// Current logical anchor mirrored outside reactive tracking for phase-safe reads.
    private T liveCurrent;
    /// Current target anchor mirrored outside reactive tracking for phase-safe reads.
    private T liveTarget;
    /// Active anchor map.
    private DraggableAnchors<T> anchors = DraggableAnchors.empty();
    /// Physics and threshold configuration.
    private AnchoredDragConfig config = AnchoredDragConfig.DEFAULT;
    /// Optional veto predicate evaluated before accepting drag/settle transitions.
    private Predicate<? super T> confirmValueChange = _ -> true;
    /// Optional callback invoked when user drag or programmatic transition commits a new target anchor.
    private @Nullable Consumer<T> onTargetCommit;
    /// Mounted owner widget driving invalidation and reduced-motion checks.
    private @Nullable Widget owner;
    /// Target widget invalidated on offset changes (defaults to {@link #owner}).
    private @Nullable Widget invalidationTarget;
    /// Dirty domain invalidated on offset changes.
    private DirtyDomain invalidationDomain = DirtyDomain.LAYOUT;
    /// Reusable mount-scoped ticker registered lazily on the first animated transition.
    private @Nullable SnapTicker ticker;

    /// Creates a state initialized to {@code initialValue}.
    public AnchoredDragState(T initialValue) {
        Objects.requireNonNull(initialValue, "initialValue");
        this.liveCurrent = initialValue;
        this.liveTarget = initialValue;
        this.currentValue = Signal.of(initialValue);
        this.targetValue = Signal.of(initialValue);
        this.offsetSignal = Signal.ofFloat(Float.NaN);
    }

    /// Creates a state initialized to {@code initialValue} with explicit physics configuration.
    public AnchoredDragState(T initialValue, AnchoredDragConfig config) {
        this(initialValue);
        this.config = Objects.requireNonNull(config, "config");
    }

    /// Reactive signal exposing the settled anchor value.
    public ReadableSignal<T> currentValue() {
        return currentValue;
    }

    /// Returns the settled anchor value without subscribing.
    public T peekCurrentValue() {
        return liveCurrent;
    }

    /// Reactive signal exposing the active target anchor value.
    public ReadableSignal<T> targetValue() {
        return targetValue;
    }

    /// Returns the active target anchor value without subscribing.
    public T peekTargetValue() {
        return liveTarget;
    }

    /// Reactive signal exposing the continuous logical pixel offset.
    public ReadableFloatSignal offset() {
        return offsetSignal;
    }

    /// Returns the live continuous logical pixel offset without subscribing.
    public float peekOffset() {
        return liveOffset;
    }

    /// Reactive signal reporting whether a drag gesture is active.
    public ReadableBooleanSignal isDragging() {
        return draggingSignal;
    }

    /// Reports whether a drag gesture is active without subscribing.
    public boolean peekDragging() {
        return draggingSignal.peek();
    }

    /// Reactive signal reporting whether a settling spring is active.
    public ReadableBooleanSignal isSettling() {
        return settlingSignal;
    }

    /// Reports whether a settling spring is active without subscribing.
    public boolean peekSettling() {
        return ticker != null && ticker.active;
    }

    /// Returns the active anchor map.
    public DraggableAnchors<T> anchors() {
        return anchors;
    }

    /// Returns the active drag configuration.
    public AnchoredDragConfig config() {
        return config;
    }

    /// Replaces physics and threshold configuration.
    public AnchoredDragState<T> config(AnchoredDragConfig value) {
        this.config = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Sets the veto predicate checked before committing a candidate target anchor.
    public AnchoredDragState<T> confirmValueChange(Predicate<? super T> predicate) {
        this.confirmValueChange = Objects.requireNonNull(predicate, "predicate");
        return this;
    }

    /// Sets an optional callback notified when a drag or programmatic call commits a target anchor.
    public AnchoredDragState<T> onTargetCommit(@Nullable Consumer<T> callback) {
        this.onTargetCommit = callback;
        return this;
    }

    /// Binds invalidation, spring ticking, and reduced-motion checks to {@code widget}'s mount lifetime.
    public void attach(Widget widget, DirtyDomain domain) {
        attach(widget, widget, domain);
    }

    /// Binds spring ticking and reduced-motion checks to {@code widget}'s mount lifetime while
    /// invalidating {@code target} (for example a descendant behind a tight relayout boundary).
    public void attach(Widget widget, Widget target, DirtyDomain domain) {
        Objects.requireNonNull(widget, "widget");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(domain, "domain");
        if (this.owner != widget) {
            detach();
            this.owner = widget;
        }
        this.invalidationTarget = target;
        this.invalidationDomain = domain;
    }

    /// Stops any active settling ticker and clears mount references.
    public void detach() {
        if (ticker != null) {
            ticker.stop();
            ticker = null;
        }
        setBooleanSafe(draggingSignal, false);
        setBooleanSafe(settlingSignal, false);
        invalidationTarget = null;
        owner = null;
    }

    /// Recomputes anchor geometry while preserving the logical target anchor without spurious callbacks.
    public void updateAnchors(DraggableAnchors<T> newAnchors) {
        Objects.requireNonNull(newAnchors, "newAnchors");
        if (newAnchors.equals(this.anchors)) return;
        this.anchors = newAnchors;
        if (newAnchors.isEmpty()) return;

        if (draggingSignal.peek()) {
            // Preserve raw drag position while the user holds the gesture.
            if (!Float.isFinite(liveOffset)) {
                float pos = newAnchors.positionOf(liveCurrent);
                setOffsetImmediate(Float.isNaN(pos) ? newAnchors.minAnchor() : pos, false);
            }
            return;
        }
        if (ticker != null && ticker.active) {
            float targetPos = newAnchors.positionOf(liveTarget);
            if (!Float.isNaN(targetPos)) {
                ticker.retarget(targetPos);
            } else {
                @Nullable T fallback = newAnchors.closestAnchor(Float.isFinite(liveOffset) ? liveOffset : newAnchors.minAnchor());
                if (fallback != null) {
                    liveTarget = fallback;
                    ticker.retarget(newAnchors.positionOf(fallback));
                    syncLogicalSignalsDeferred(liveCurrent, liveTarget, false);
                }
            }
            return;
        }
        float currentPos = newAnchors.positionOf(liveCurrent);
        if (!Float.isNaN(currentPos)) {
            setOffsetImmediate(currentPos, false);
        } else {
            float probe = Float.isFinite(liveOffset) ? liveOffset : newAnchors.minAnchor();
            @Nullable T closest = newAnchors.closestAnchor(probe);
            if (closest != null) {
                liveCurrent = closest;
                liveTarget = closest;
                setOffsetImmediate(newAnchors.positionOf(closest), false);
                syncLogicalSignalsDeferred(closest, closest, false);
            }
        }
    }

    /// Marks the beginning of a direct user drag gesture, interrupting any settling animation.
    public void dragStart() {
        stopTicker();
        setBooleanSafe(draggingSignal, true);
        setBooleanSafe(settlingSignal, false);
        if (!Float.isFinite(liveOffset) && !anchors.isEmpty()) {
            float pos = anchors.positionOf(liveCurrent);
            setOffsetImmediate(Float.isNaN(pos) ? anchors.minAnchor() : pos, true);
        }
    }

    /// Advances {@link #offset()} by {@code delta}, applying rubber-band resistance beyond permitted anchors.
    /// Returns the consumed delta in anchor coordinates.
    public float dispatchRawDelta(float delta) {
        return dispatchRawDelta(delta, true);
    }

    /// Advances {@link #offset()} by {@code delta}, optionally applying rubber-band damping beyond allowed bounds.
    private float dispatchRawDelta(float delta, boolean allowRubberBand) {
        if (delta == 0f || !Float.isFinite(delta) || anchors.isEmpty()) return 0f;
        stopTicker();
        float start = Float.isFinite(liveOffset) ? liveOffset : resolvePositionOrMin(liveCurrent);
        float minAllowed = minAllowedBound();
        float maxAllowed = maxAllowedBound();
        float raw = start + delta;
        if (!allowRubberBand) {
            float clamped = Math.clamp(raw, minAllowed, maxAllowed);
            float consumed = clamped - start;
            if (consumed != 0f) {
                setOffsetImmediate(clamped, true);
            }
            return consumed;
        }
        float next;
        float factor = config.rubberBandFactor();
        if (raw < minAllowed) {
            float overshoot = Math.min(start, minAllowed) - raw;
            float base = Math.min(start, minAllowed);
            next = start < minAllowed ? start + delta * factor : minAllowed - overshoot * factor;
            if (delta > 0f) next = Math.min(raw, minAllowed);
            else if (next > base) next = raw;
        } else if (raw > maxAllowed) {
            float base = Math.max(start, maxAllowed);
            next = start > maxAllowed ? start + delta * factor : maxAllowed + (raw - maxAllowed) * factor;
            if (delta < 0f) next = Math.max(raw, maxAllowed);
            else if (next < base) next = raw;
        } else {
            next = raw;
        }
        setOffsetImmediate(next, true);
        return delta;
    }

    /// Resolves the target anchor from current offset and release {@code velocity}, honors
    /// {@link #confirmValueChange}, animates to rest, and returns consumed velocity.
    public float settle(float velocity) {
        setBooleanSafe(draggingSignal, false);
        if (anchors.isEmpty()) return 0f;
        float currentOffset = Float.isFinite(liveOffset) ? liveOffset : resolvePositionOrMin(liveCurrent);
        T predicted = predictTarget(currentOffset, velocity);
        T chosen = confirmValueChange.test(predicted) ? predicted : nearestPermitted(currentOffset);
        commitTarget(chosen, true);
        animateToInternal(chosen, velocity);
        return velocity;
    }

    /// Cancels an active drag and snaps/springs back to the nearest permitted anchor.
    public void cancelDrag() {
        if (!draggingSignal.peek()) return;
        settle(0f);
    }

    /// Animates smoothly to {@code target} (or snaps immediately when animations are disabled).
    public void animateTo(T target) {
        Objects.requireNonNull(target, "target");
        animateTo(target, 0f);
    }

    /// Animates smoothly to {@code target} preserving {@code initialVelocity}.
    public void animateTo(T target, float initialVelocity) {
        Objects.requireNonNull(target, "target");
        setBooleanSafe(draggingSignal, false);
        commitTarget(target, false);
        animateToInternal(target, initialVelocity);
    }

    /// Immediately snaps {@code currentValue}, {@code targetValue}, and {@code offset} to {@code target}.
    public void snapTo(T target) {
        Objects.requireNonNull(target, "target");
        stopTicker();
        setBooleanSafe(draggingSignal, false);
        setBooleanSafe(settlingSignal, false);
        liveCurrent = target;
        liveTarget = target;
        float pos = anchors.positionOf(target);
        if (!Float.isNaN(pos)) {
            setOffsetImmediate(pos, true);
        }
        syncLogicalSignalsDeferred(target, target, false);
    }

    /// Returns normalized progress in {@code [0, 1]} between {@code from} and {@code to}.
    public float progress(T from, T to) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        float pFrom = anchors.positionOf(from);
        float pTo = anchors.positionOf(to);
        if (Float.isNaN(pFrom) || Float.isNaN(pTo) || pFrom == pTo || !Float.isFinite(liveOffset)) {
            return liveCurrent.equals(to) ? 1f : 0f;
        }
        return Math.clamp((liveOffset - pFrom) / (pTo - pFrom), 0f, 1f);
    }

    /// Creates a four-phase {@link NestedScrollConnection} coordinating scrollable descendants with this state.
    ///
    /// {@code directionSign} maps {@link NestedScrollDelta} / {@link NestedScrollVelocity} onto the anchor axis
    /// (for example {@code +1f} for a bottom sheet whose height increases as the user scrolls down/{@code dy > 0}).
    public NestedScrollConnection nestedScrollConnection(ScrollAxis axis, float directionSign,
                                                         boolean expandBeforeChildScroll) {
        Objects.requireNonNull(axis, "axis");
        if (!Float.isFinite(directionSign) || directionSign == 0f) {
            throw new IllegalArgumentException("directionSign must be finite and non-zero: " + directionSign);
        }
        return new NestedConnection(axis, directionSign, expandBeforeChildScroll);
    }

    /// Predicts the resting target anchor from current offset and release velocity.
    private T predictTarget(float currentOffset, float velocity) {
        List<AnchorPoint<T>> sorted = sortedAnchors();
        if (sorted.isEmpty()) return liveCurrent;
        if (sorted.size() == 1) return sorted.getFirst().value;

        float currentPos = anchors.positionOf(liveCurrent);
        if (Float.isNaN(currentPos)) currentPos = currentOffset;

        if (Math.abs(velocity) >= config.velocityThreshold()) {
            boolean upwards = velocity > 0f;
            if (upwards) {
                for (var pt : sorted) {
                    if (pt.position > currentOffset + 0.5f) return pt.value;
                }
                return sorted.getLast().value;
            } else {
                for (int i = sorted.size() - 1; i >= 0; i--) {
                    var pt = sorted.get(i);
                    if (pt.position < currentOffset - 0.5f) return pt.value;
                }
                return sorted.getFirst().value;
            }
        }

        // Positional threshold relative to the resting anchor in the movement direction.
        if (currentOffset > currentPos) {
            @Nullable AnchorPoint<T> next = null;
            for (var pt : sorted) {
                if (pt.position > currentPos + 0.5f) {
                    next = pt;
                    break;
                }
            }
            if (next != null) {
                float distance = next.position - currentPos;
                float threshold = config.positionalThreshold().applyAsFloat(distance);
                return (currentOffset - currentPos) >= threshold ? next.value : liveCurrent;
            }
        } else if (currentOffset < currentPos) {
            @Nullable AnchorPoint<T> prev = null;
            for (int i = sorted.size() - 1; i >= 0; i--) {
                var pt = sorted.get(i);
                if (pt.position < currentPos - 0.5f) {
                    prev = pt;
                    break;
                }
            }
            if (prev != null) {
                float distance = currentPos - prev.position;
                float threshold = config.positionalThreshold().applyAsFloat(distance);
                return (currentPos - currentOffset) >= threshold ? prev.value : liveCurrent;
            }
        }
        @Nullable T closest = anchors.closestAnchor(currentOffset);
        return closest != null ? closest : liveCurrent;
    }

    /// Finds the nearest anchor permitted by {@link #confirmValueChange}, falling back to {@link #liveCurrent}.
    private T nearestPermitted(float position) {
        @Nullable T best = null;
        float bestDist = Float.POSITIVE_INFINITY;
        for (T key : anchors.keys()) {
            if (!confirmValueChange.test(key)) continue;
            float dist = Math.abs(anchors.positionOf(key) - position);
            if (dist < bestDist) {
                bestDist = dist;
                best = key;
            }
        }
        return best != null ? best : liveCurrent;
    }

    /// Computes the minimum allowed anchor position respecting {@link #confirmValueChange}.
    private float minAllowedBound() {
        float best = Float.POSITIVE_INFINITY;
        for (T key : anchors.keys()) {
            if (!confirmValueChange.test(key)) continue;
            float pos = anchors.positionOf(key);
            if (pos < best) best = pos;
        }
        return Float.isFinite(best) ? best : anchors.minAnchor();
    }

    /// Computes the maximum allowed anchor position respecting {@link #confirmValueChange}.
    private float maxAllowedBound() {
        float best = Float.NEGATIVE_INFINITY;
        for (T key : anchors.keys()) {
            if (!confirmValueChange.test(key)) continue;
            float pos = anchors.positionOf(key);
            if (pos > best) best = pos;
        }
        return Float.isFinite(best) ? best : anchors.maxAnchor();
    }

    /// Returns anchors sorted ascending by position.
    private List<AnchorPoint<T>> sortedAnchors() {
        var list = new ArrayList<AnchorPoint<T>>(anchors.size());
        for (T key : anchors.keys()) {
            list.add(new AnchorPoint<>(key, anchors.positionOf(key)));
        }
        list.sort(Comparator.comparingDouble(p -> p.position));
        return list;
    }

    /// Updates target tracking and optionally notifies {@link #onTargetCommit}.
    private void commitTarget(T target, boolean notify) {
        boolean changed = !target.equals(liveTarget);
        liveTarget = target;
        if (changed) {
            syncLogicalSignalsDeferred(liveCurrent, target, false);
        }
        if (notify && onTargetCommit != null) {
            var cb = onTargetCommit;
            if (owner != null && owner.isMounted() && isReadOnlyPhase(owner)) {
                var guard = owner.mountGuard();
                owner.runtime().scheduleAfterCommit(() -> {
                    if (guard.isAlive()) cb.accept(target);
                });
            } else {
                cb.accept(target);
            }
        }
    }

    /// Drives the spring toward {@code target}'s position or snaps immediately when animations are disabled.
    private void animateToInternal(T target, float initialVelocity) {
        float targetPos = anchors.positionOf(target);
        if (Float.isNaN(targetPos)) {
            liveCurrent = target;
            liveTarget = target;
            syncLogicalSignalsDeferred(target, target, false);
            return;
        }
        float start = Float.isFinite(liveOffset) ? liveOffset : targetPos;
        @Nullable Widget w = owner;
        if (w == null || !w.isMounted() || !w.animationsEnabled()
                || (Math.abs(start - targetPos) <= config.springSpec().restThreshold()
                && Math.abs(initialVelocity) <= config.springSpec().restThreshold())) {
            stopTicker();
            liveCurrent = target;
            liveTarget = target;
            setOffsetImmediate(targetPos, true);
            syncLogicalSignalsDeferred(target, target, false);
            return;
        }
        if (ticker == null) {
            ticker = new SnapTicker(w);
            var scope = w.mountScope();
            scope.onDispose(() -> {
                if (ticker != null) {
                    ticker.stop();
                    ticker = null;
                }
            });
            w.runtime().addTicker(scope, ticker);
        }
        ticker.start(start, targetPos, initialVelocity);
        setBooleanSafe(settlingSignal, ticker.active);
        if (ticker.active) {
            w.runtime().notifyTickerActive();
        } else {
            liveCurrent = target;
            liveTarget = target;
            setOffsetImmediate(targetPos, true);
            syncLogicalSignalsDeferred(target, target, false);
        }
    }

    /// Stops any running settling ticker without modifying {@link #liveOffset}.
    private void stopTicker() {
        if (ticker != null) ticker.stop();
        setBooleanSafe(settlingSignal, false);
    }

    /// Resolves {@code value}'s anchor position, falling back to {@code minAnchor()}.
    private float resolvePositionOrMin(T value) {
        float pos = anchors.positionOf(value);
        return Float.isNaN(pos) ? anchors.minAnchor() : pos;
    }

    /// Updates {@link #liveOffset} and notifies the owner / signal safely.
    private void setOffsetImmediate(float next, boolean invalidate) {
        if (Float.compare(liveOffset, next) == 0) return;
        liveOffset = next;
        @Nullable Widget w = owner;
        if (w == null || !w.isMounted() || !isReadOnlyPhase(w)) {
            offsetSignal.set(next);
            if (invalidate && w != null && w.isMounted()) {
                Widget target = invalidationTarget != null && invalidationTarget.isMounted() ? invalidationTarget : w;
                target.markDirty(invalidationDomain);
                if (invalidationDomain != DirtyDomain.PAINT) target.markDirty(DirtyDomain.PAINT);
            }
        } else {
            var guard = w.mountGuard();
            w.runtime().scheduleAfterCommit(() -> {
                if (guard.isAlive()) offsetSignal.set(liveOffset);
            });
        }
    }

    /// Synchronizes {@code currentValue}, {@code targetValue}, and {@code settlingSignal} safely.
    private void syncLogicalSignalsDeferred(T current, T target, boolean settling) {
        @Nullable Widget w = owner;
        if (w == null || !w.isMounted() || !isReadOnlyPhase(w)) {
            if (!Objects.equals(currentValue.peek(), current)) currentValue.set(current);
            if (!Objects.equals(targetValue.peek(), target)) targetValue.set(target);
            if (settlingSignal.peek() != settling) settlingSignal.set(settling);
            return;
        }
        var guard = w.mountGuard();
        w.runtime().scheduleAfterCommit(() -> {
            if (!guard.isAlive()) return;
            if (!Objects.equals(currentValue.peek(), liveCurrent)) currentValue.set(liveCurrent);
            if (!Objects.equals(targetValue.peek(), liveTarget)) targetValue.set(liveTarget);
            if (settlingSignal.peek() != peekSettling()) settlingSignal.set(peekSettling());
        });
    }

    /// Writes a boolean signal immediately in writable phases or defers after commit.
    private void setBooleanSafe(BooleanSignal signal, boolean value) {
        if (signal.peek() == value) return;
        @Nullable Widget w = owner;
        if (w == null || !w.isMounted() || !isReadOnlyPhase(w)) {
            signal.set(value);
        } else {
            var guard = w.mountGuard();
            w.runtime().scheduleAfterCommit(() -> {
                if (guard.isAlive() && signal.peek() != value) signal.set(value);
            });
        }
    }

    /// Reports whether {@code widget}'s runtime is in a phase that prohibits immediate signal writes.
    private static boolean isReadOnlyPhase(Widget widget) {
        var phase = widget.runtime().currentPhase();
        return phase != CommitPhase.IDLE && phase != CommitPhase.EVENT_BATCH
                && phase != CommitPhase.POST_COMMIT_EFFECTS;
    }

    /// Sorted anchor value and position pair.
    @NotNullByDefault
    private record AnchorPoint<T>(T value, float position) {}

    /// Built-in four-phase nested scroll adapter.
    @NotNullByDefault
    private final class NestedConnection implements NestedScrollConnection {
        /// Scroll axis coupled to this drag state.
        private final ScrollAxis axis;
        /// Signed mapping from {@link NestedScrollDelta} to anchor offset delta.
        private final float directionSign;
        /// Whether pre-scroll expands this container before inner content scrolls.
        private final boolean expandBeforeChildScroll;

        /// Stores axis mapping parameters.
        NestedConnection(ScrollAxis axis, float directionSign, boolean expandBeforeChildScroll) {
            this.axis = axis;
            this.directionSign = directionSign;
            this.expandBeforeChildScroll = expandBeforeChildScroll;
        }

        /// Expands this container strictly within {@code [minAllowed, maxAllowed]} before child content scrolls.
        @Override
        public NestedScrollDelta onPreScroll(NestedScrollDelta available, NestedScrollSource source) {
            if (!expandBeforeChildScroll || anchors.isEmpty() || source == NestedScrollSource.FLING) {
                return NestedScrollDelta.ZERO;
            }
            float raw = (float) available.component(axis) * directionSign;
            if (raw <= 0f) return NestedScrollDelta.ZERO;
            float consumedAnchor = dispatchRawDelta(raw, false);
            return consumedAnchor == 0f
                    ? NestedScrollDelta.ZERO
                    : NestedScrollDelta.forAxis(axis, consumedAnchor / directionSign);
        }

        /// Consumes unconsumed trailing scroll deltas past child bounds with rubber-band resistance.
        @Override
        public NestedScrollDelta onPostScroll(NestedScrollDelta consumed, NestedScrollDelta available,
                                              NestedScrollSource source) {
            if (anchors.isEmpty() || source == NestedScrollSource.FLING) {
                return NestedScrollDelta.ZERO;
            }
            float raw = (float) available.component(axis) * directionSign;
            if (raw == 0f) return NestedScrollDelta.ZERO;
            float consumedAnchor = dispatchRawDelta(raw, true);
            return consumedAnchor == 0f
                    ? NestedScrollDelta.ZERO
                    : NestedScrollDelta.forAxis(axis, consumedAnchor / directionSign);
        }

        /// Intercepts velocity toward expansion when the container is not yet fully expanded.
        @Override
        public NestedScrollVelocity onPreFling(NestedScrollVelocity available) {
            if (!expandBeforeChildScroll || anchors.isEmpty()) return NestedScrollVelocity.ZERO;
            float v = (float) available.component(axis) * directionSign;
            float offset = Float.isFinite(liveOffset) ? liveOffset : resolvePositionOrMin(liveCurrent);
            float maxAllowed = maxAllowedBound();
            if (v > 0f && offset < maxAllowed - 0.5f) {
                float used = settle(v);
                return NestedScrollVelocity.forAxis(axis, used / directionSign);
            }
            return NestedScrollVelocity.ZERO;
        }

        /// Settles using residual velocity or whenever left between anchors after a gesture ends.
        @Override
        public NestedScrollVelocity onPostFling(NestedScrollVelocity consumed, NestedScrollVelocity available) {
            if (anchors.isEmpty()) return NestedScrollVelocity.ZERO;
            float v = (float) available.component(axis) * directionSign;
            float offset = Float.isFinite(liveOffset) ? liveOffset : resolvePositionOrMin(liveCurrent);
            boolean between = Math.abs(offset - resolvePositionOrMin(liveCurrent)) > 0.5f
                    || Math.abs(offset - resolvePositionOrMin(liveTarget)) > 0.5f;
            if (between || Math.abs(v) > 0f) {
                float used = settle(v);
                return NestedScrollVelocity.forAxis(axis, used / directionSign);
            }
            return NestedScrollVelocity.ZERO;
        }
    }

    /// Zero-idle-cost analytical spring ticker advancing {@link #liveOffset} until rest.
    @NotNullByDefault
    private final class SnapTicker implements FrameTicker {
        /// Owning mounted widget.
        private final Widget widget;
        /// Active spring state, or {@code null} when idle.
        private @Nullable SpringState spring;
        /// Current spring destination.
        private float targetPos;
        /// Previous frame timestamp in nanoseconds.
        private long lastNanos;
        /// Whether more frames are requested.
        private boolean active;

        /// Creates an idle ticker attached to {@code widget}.
        SnapTicker(Widget widget) {
            this.widget = widget;
        }

        /// Starts a spring from {@code from} toward {@code to} preserving {@code velocity}.
        void start(float from, float to, float velocity) {
            this.targetPos = to;
            this.spring = new SpringState(config.springSpec(), from, velocity, to);
            this.lastNanos = Long.MIN_VALUE;
            this.active = !spring.isAtRest();
        }

        /// Updates destination when anchors recompute mid-flight.
        void retarget(float newTarget) {
            this.targetPos = newTarget;
            if (spring != null) {
                spring.setTarget(newTarget);
            }
        }

        /// Stops ticking immediately.
        void stop() {
            this.active = false;
            this.spring = null;
        }

        /// Requests frames while settling so disabling animations mid-flight still runs a final snap tick.
        @Override
        public boolean isActive() {
            return active && widget.isMounted();
        }

        /// Advances the closed-form spring and flushes reactive signals after commit.
        @Override
        public void tick(long now) {
            if (!active || spring == null) return;
            boolean finished;
            float next;
            if (!widget.animationsEnabled()) {
                finished = true;
                next = targetPos;
                stop();
            } else {
                if (lastNanos == Long.MIN_VALUE) lastNanos = now;
                float dt = Math.clamp((now - lastNanos) / 1_000_000_000f, 0f, 0.05f);
                lastNanos = now;
                spring.advance(dt);
                finished = spring.isAtRest();
                next = finished ? targetPos : spring.position();
                if (finished) stop();
            }
            liveOffset = next;
            if (finished) liveCurrent = liveTarget;
            Widget target = invalidationTarget != null && invalidationTarget.isMounted() ? invalidationTarget : widget;
            widget.runtime().invalidateTickerOwner(target, invalidationDomain);
            if (invalidationDomain != DirtyDomain.PAINT) {
                widget.runtime().invalidateTickerOwner(target, DirtyDomain.PAINT);
            }
            var guard = widget.mountGuard();
            widget.runtime().scheduleAfterCommit(() -> {
                if (!guard.isAlive()) return;
                offsetSignal.set(liveOffset);
                if (finished) {
                    if (!Objects.equals(currentValue.peek(), liveCurrent)) currentValue.set(liveCurrent);
                    if (!Objects.equals(targetValue.peek(), liveTarget)) targetValue.set(liveTarget);
                    settlingSignal.set(false);
                }
            });
        }
    }
}
