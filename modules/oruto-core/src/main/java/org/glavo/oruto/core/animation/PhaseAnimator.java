package org.glavo.oruto.core.animation;

import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Zero-reflection declarative phase sequencer supporting triggered and repeating playback.
/// Automatically cancels timers on scope disposal and snaps to rest under reduced motion.
@NotNullByDefault
public final class PhaseAnimator<P> {
    /// Sentinel repeat count requesting continuous looping until disposal or {@link #reset()}.
    public static final int REPEAT_FOREVER = -1;

    /// Owning UI runtime scheduling deadlines.
    private final UIRuntime runtime;
    /// Lifetime scope owning cleanup and trigger subscriptions.
    private final EffectScope scope;
    /// Ordered sequence of distinct animation phases (`size >= 2`).
    private final @Unmodifiable List<P> phases;
    /// Per-phase dwell duration provider.
    private final Function<P, Duration> durationProvider;
    /// Optional reduced-motion predicate.
    private final BooleanSupplier reducedMotion;
    /// Optional phase-change callback.
    private final @Nullable Consumer<P> onPhase;
    /// Whether triggered sequences return from the final phase back to index `0`.
    private final boolean returnToInitial;
    /// Current active phase signal.
    private final Signal<P> phaseSignal;
    /// Current phase index in {@link #phases}.
    private int index;
    /// Remaining repeat cycles (`REPEAT_FOREVER`, `0`, or positive).
    private int remainingRepeats;
    /// Whether a sequence or repeat loop is currently running.
    private boolean running;
    /// Active scheduled deadline for the next phase step.
    private @Nullable DeadlineHandle pendingDeadline;
    /// Monotonic clock source for deadline scheduling.
    private long lastNowNanos;

    /// Constructs a phase animator bound to {@code runtime} and {@code scope}.
    private PhaseAnimator(UIRuntime runtime, EffectScope scope, List<P> phases,
                          Function<P, Duration> durationProvider, BooleanSupplier reducedMotion,
                          @Nullable Consumer<P> onPhase, boolean returnToInitial) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.scope = Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(phases, "phases");
        if (phases.size() < 2) {
            throw new IllegalArgumentException("PhaseAnimator requires at least 2 phases, got " + phases.size());
        }
        this.phases = List.copyOf(phases);
        this.durationProvider = Objects.requireNonNull(durationProvider, "durationProvider");
        this.reducedMotion = Objects.requireNonNull(reducedMotion, "reducedMotion");
        this.onPhase = onPhase;
        this.returnToInitial = returnToInitial;
        this.phaseSignal = Signal.of(this.phases.getFirst());
        scope.onDispose(this::cancelPending);
    }

    /// Creates a triggered phase animator using an explicit ordered phase list.
    public static <P> PhaseAnimator<P> trigger(UIRuntime runtime, EffectScope scope, List<P> phases,
                                               ReadableSignal<?> trigger, Function<P, Duration> phaseDuration,
                                               BooleanSupplier reducedMotion, @Nullable Consumer<P> onPhase,
                                               boolean returnToInitial) {
        var animator = new PhaseAnimator<>(runtime, scope, phases, phaseDuration, reducedMotion, onPhase, returnToInitial);
        final boolean[] seeded = {false};
        scope.effect(() -> {
            trigger.get();
            if (!seeded[0]) {
                seeded[0] = true;
                return;
            }
            animator.trigger();
        });
        return animator;
    }

    /// Creates a triggered phase animator for all constants of an enum (reflection-free via {@link EnumSet}).
    public static <E extends Enum<E>> PhaseAnimator<E> trigger(Widget owner, Class<E> enumClass,
                                                               ReadableSignal<?> trigger,
                                                               Function<E, Duration> phaseDuration,
                                                               @Nullable Consumer<E> onPhase) {
        var list = List.copyOf(EnumSet.allOf(Objects.requireNonNull(enumClass, "enumClass")));
        return trigger(owner.runtime(), owner.mountScope(), list, trigger, phaseDuration,
                () -> owner.environment().get(Environment.REDUCED_MOTION), onPhase, true);
    }

    /// Creates a repeating phase animator cycling continuously or for {@code repeatCount} cycles.
    public static <P> PhaseAnimator<P> repeat(UIRuntime runtime, EffectScope scope, List<P> phases,
                                              int repeatCount, Function<P, Duration> phaseDuration,
                                              BooleanSupplier reducedMotion, @Nullable Consumer<P> onPhase) {
        var animator = new PhaseAnimator<>(runtime, scope, phases, phaseDuration, reducedMotion, onPhase, true);
        if (repeatCount != 0 && !reducedMotion.getAsBoolean()) {
            animator.startSequence(repeatCount);
        }
        return animator;
    }

    /// Creates a repeating phase animator bound to an enum sequence (reflection-free).
    public static <E extends Enum<E>> PhaseAnimator<E> repeat(UIRuntime runtime, EffectScope scope,
                                                              Class<E> enumClass, int repeatCount,
                                                              Function<E, Duration> phaseDuration,
                                                              BooleanSupplier reducedMotion,
                                                              @Nullable Consumer<E> onPhase) {
        var list = List.copyOf(EnumSet.allOf(Objects.requireNonNull(enumClass, "enumClass")));
        return repeat(runtime, scope, list, repeatCount, phaseDuration, reducedMotion, onPhase);
    }

    /// Returns the reactive signal carrying the current phase.
    public ReadableSignal<P> phaseSignal() {
        return phaseSignal;
    }

    /// Returns the current phase without subscribing.
    public P currentPhase() {
        return phaseSignal.peek();
    }

    /// Reports whether a phase transition sequence is actively scheduled.
    public boolean isRunning() {
        return running;
    }

    /// Starts or restarts a single triggered cycle from {@code phases.get(1)}.
    public void trigger() {
        trigger(lastNowNanos);
    }

    /// Starts or restarts a single triggered cycle anchored at {@code nowNanos}.
    public void trigger(long nowNanos) {
        lastNowNanos = nowNanos;
        cancelPending();
        if (scope.isDisposed() || reducedMotion.getAsBoolean()) {
            setPhase(0);
            running = false;
            return;
        }
        startSequence(1);
    }

    /// Cancels any active sequence and snaps immediately back to the initial resting phase.
    public void reset() {
        cancelPending();
        running = false;
        remainingRepeats = 0;
        setPhase(0);
    }

    /// Begins cycling from phase index `1` for {@code cycles} iterations.
    private void startSequence(int cycles) {
        remainingRepeats = cycles;
        running = true;
        setPhase(1);
        scheduleNext(lastNowNanos);
    }

    /// Updates the current phase signal and invokes {@link #onPhase} when changed.
    private void setPhase(int nextIndex) {
        index = nextIndex;
        P next = phases.get(nextIndex);
        if (!Objects.equals(phaseSignal.peek(), next)) {
            phaseSignal.set(next);
            if (onPhase != null) onPhase.accept(next);
        }
    }

    /// Cancels any pending deadline handle.
    private void cancelPending() {
        if (pendingDeadline != null) {
            pendingDeadline.cancel();
            pendingDeadline = null;
        }
    }

    /// Schedules the deadline advancing from the current phase to the next.
    private void scheduleNext(long nowNanos) {
        cancelPending();
        if (scope.isDisposed() || !running) return;
        Duration d = Objects.requireNonNull(durationProvider.apply(phases.get(index)), "phaseDuration");
        long nanos = Math.max(0L, d.toNanos());
        long due = nowNanos + nanos;
        pendingDeadline = runtime.deadlines().scheduleAt(scope, due, () -> {
            pendingDeadline = null;
            lastNowNanos = due;
            advance(due);
        });
    }

    /// Advances to the next phase or concludes at rest.
    private void advance(long nowNanos) {
        if (scope.isDisposed() || !running) return;
        if (reducedMotion.getAsBoolean()) {
            reset();
            return;
        }
        int next = index + 1;
        if (next < phases.size()) {
            setPhase(next);
            scheduleNext(nowNanos);
            return;
        }
        if (remainingRepeats == REPEAT_FOREVER) {
            setPhase(0);
            scheduleNext(nowNanos);
            return;
        }
        remainingRepeats--;
        if (remainingRepeats > 0) {
            setPhase(0);
            scheduleNext(nowNanos);
            return;
        }
        running = false;
        if (returnToInitial) {
            setPhase(0);
        }
    }
}
