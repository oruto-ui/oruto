package org.glavo.oruto.core;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.AcceleratorConflictPolicy;
import org.glavo.oruto.core.input.AcceleratorScope;
import org.glavo.oruto.core.input.ActiveKeySequence;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyChord;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.SequenceMatch;
import org.glavo.oruto.core.input.ShortcutOverrideEvent;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Tracks mounted keyboard accelerator owners and routes single- and multi-step sequences with
/// conflict resolution, `ShortcutOverrideEvent` negotiation, and one-shot timeout cleanup.
@NotNullByDefault
final class AcceleratorRouter {
    /// Default timeout before an incomplete multi-step key sequence resets automatically.
    static final Duration DEFAULT_SEQUENCE_TIMEOUT = Duration.ofMillis(1500);

    /// Owning runtime supplying the monotonic deadline scheduler.
    private final UIRuntime runtime;
    /// Mounted widgets owning keyboard accelerators or standard shortcuts.
    private final IdentityHashMap<Widget, Boolean> owners = new IdentityHashMap<>();
    /// Conflict resolution strategy when multiple accelerators match the same key event.
    private AcceleratorConflictPolicy conflictPolicy = AcceleratorConflictPolicy.NEAREST_FOCUS;
    /// Optional diagnostic listener notified on ambiguous or exact-vs-prefix collisions.
    /// Diagnostic listeners notified whenever multiple active accelerators match the same key event.
    private final List<BiConsumer<KeyEvent, @Unmodifiable List<Widget>>> ambiguousListeners = new ArrayList<>();
    /// Maximum pause allowed between steps of a multi-step chord sequence.
    private Duration sequenceTimeout = DEFAULT_SEQUENCE_TIMEOUT;
    /// Accumulated key-down events for the currently active prefix (empty when idle).
    private final ArrayList<KeyEvent> pendingEvents = new ArrayList<>(4);
    /// Owners referenced by the active prefix's continuation candidates.
    private final Set<Widget> pendingOwners = Collections.newSetFromMap(new IdentityHashMap<>());
    /// Physical keys whose `DOWN` started or advanced the current pending sequence.
    private final boolean[] consumedPrefixKeys = new boolean[PhysicalKey.values().length];
    /// Monotonic start timestamp of the active pending sequence.
    private long pendingStartedAtNanos;
    /// One-shot deadline handle cancelling an incomplete sequence (null when idle).
    private @Nullable DeadlineHandle timeoutHandle;
    /// Reactive snapshot of the active pending chord prefix and eligible continuations.
    private final Signal<@Nullable ActiveKeySequence> activeSequenceSignal = Signal.of(null);

    /// Creates a router bound to {@code runtime}.
    AcceleratorRouter(UIRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
    }

    /// Updates conflict resolution policy.
    void setConflictPolicy(AcceleratorConflictPolicy policy) {
        conflictPolicy = Objects.requireNonNull(policy, "policy");
    }

    /// Returns the active conflict resolution policy.
    AcceleratorConflictPolicy conflictPolicy() {
        return conflictPolicy;
    }

    /// Updates the inactivity timeout applied to incomplete multi-step key sequences.
    void setSequenceTimeout(Duration timeout) {
        Objects.requireNonNull(timeout, "timeout");
        if (!timeout.isPositive()) {
            throw new IllegalArgumentException("Sequence timeout must be positive: " + timeout);
        }
        sequenceTimeout = timeout;
    }

    /// Returns the active multi-step key sequence timeout.
    Duration sequenceTimeout() {
        return sequenceTimeout;
    }

    /// Returns the reactive signal exposing the active chord prefix and eligible continuations.
    ReadableSignal<@Nullable ActiveKeySequence> activeKeySequenceSignal() {
        return activeSequenceSignal;
    }

    /// Reports whether a multi-step prefix is currently awaiting follow-up keys.
    boolean hasPendingSequence() {
        return !pendingEvents.isEmpty();
    }

    /// Installs or clears the ambiguous-match diagnostic listener.
    Runnable addAmbiguousListener(BiConsumer<KeyEvent, @Unmodifiable List<Widget>> listener) {
        Objects.requireNonNull(listener, "listener");
        ambiguousListeners.add(listener);
        return () -> ambiguousListeners.remove(listener);
    }

    /// Synchronizes one widget's accelerator membership.
    void sync(Widget widget) {
        if (widget.isMounted() && widget.hasAccelerators()) {
            owners.put(widget, Boolean.TRUE);
        } else {
            remove(widget);
        }
    }

    /// Removes a widget during unmount teardown and cancels pending state if no candidate owners remain.
    void remove(Widget widget) {
        owners.remove(widget);
        if (!pendingEvents.isEmpty() && pendingOwners.remove(widget) && pendingOwners.isEmpty()) {
            cancelPendingSequence();
        }
    }

    /// Cancels any active multi-step prefix and disarms its one-shot timeout handle.
    void cancelPendingSequence() {
        if (timeoutHandle != null) {
            timeoutHandle.cancel();
            timeoutHandle = null;
        }
        if (!pendingEvents.isEmpty() || !pendingOwners.isEmpty()) {
            pendingEvents.clear();
            pendingOwners.clear();
            Arrays.fill(consumedPrefixKeys, false);
            pendingStartedAtNanos = 0L;
            if (activeSequenceSignal.peek() != null) {
                activeSequenceSignal.set(null);
            }
        } else if (activeSequenceSignal.peek() != null) {
            activeSequenceSignal.set(null);
        }
    }

    /// Clears all registrations and cancels pending sequence state on runtime shutdown.
    void clear() {
        cancelPendingSequence();
        owners.clear();
    }

    /// Continues or aborts an active multi-step sequence before normal key dispatch.
    /// When an incomplete tail matches no continuation (`NO_MATCH`), the sequence is cancelled
    /// and the stray key is consumed so partial chords never leak characters into focused inputs.
    boolean tryContinuePendingSequence(KeyEvent event, @Nullable FocusTarget focus,
                                       @Nullable HitTestSnapshot frame, EvaluatedPose pose) {
        if (pendingEvents.isEmpty()) return false;
        PhysicalKey key = event.physicalKey();
        if (key.isModifier()) return false;
        if (event.action() != KeyAction.DOWN) {
            int ord = key.ordinal();
            if (consumedPrefixKeys[ord]) {
                if (event.action() == KeyAction.UP) consumedPrefixKeys[ord] = false;
                return true;
            }
            return false;
        }
        if (key == PhysicalKey.ESCAPE) {
            cancelPendingSequence();
            return true;
        }
        if (frame == null || owners.isEmpty()) {
            cancelPendingSequence();
            return true;
        }
        var sequence = new ArrayList<KeyEvent>(pendingEvents.size() + 1);
        sequence.addAll(pendingEvents);
        sequence.add(event);
        return evaluate(sequence, event, focus, frame, pose, true);
    }

    /// Dispatches an unhandled key-down event against registered widget accelerators,
    /// starting a multi-step prefix when only `PARTIAL_MATCH` candidates exist.
    boolean tryDispatch(KeyEvent event, @Nullable FocusTarget focus, @Nullable HitTestSnapshot frame,
                        EvaluatedPose pose) {
        if (owners.isEmpty() || frame == null || event.action() != KeyAction.DOWN) return false;
        if (event.physicalKey().isModifier()) return false;
        return evaluate(List.of(event), event, focus, frame, pose, false);
    }

    /// Shared evaluator for both initial key presses and pending sequence continuations.
    private boolean evaluate(List<KeyEvent> sequence, KeyEvent event, @Nullable FocusTarget focus,
                             HitTestSnapshot frame, EvaluatedPose pose, boolean continuing) {
        boolean editingText = !continuing && focus != null
                && focus.widget() instanceof TextInputClient client && client.acceptsEdits();
        var candidates = List.copyOf(owners.keySet());
        var exactOwners = new ArrayList<Widget>(2);
        var exactBindings = new ArrayList<Widget.AcceleratorBinding>(2);
        var partialOwners = new ArrayList<Widget>(4);
        var partialBindings = new ArrayList<Widget.AcceleratorBinding>(4);
        boolean anyWindowScoped = false;

        for (var owner : candidates) {
            if (!owner.isMounted() || owner.isDisabled()) continue;
            @Nullable var hit = frame.entry(owner, null);
            if (hit == null || frame.isBlocked(owner, null, pose)) continue;
            int primaryMask = owner.environment().get(Environment.PRIMARY_MODIFIER_MASK);
            for (var binding : owner.acceleratorBindings()) {
                var acc = binding.accelerator();
                SequenceMatch match = acc.matchSequence(sequence, primaryMask);
                if (match == SequenceMatch.NO_MATCH) continue;
                if (editingText && acc.isBarePrintable(primaryMask)) continue;
                if (acc.scope() == AcceleratorScope.FOCUS_SUBTREE) {
                    if (focus == null || !isDescendantOrSelf(focus.widget(), owner)) continue;
                }
                if (binding.enabled() != null && !binding.enabled().getAsBoolean()) continue;
                if (acc.scope() == AcceleratorScope.WINDOW) anyWindowScoped = true;
                if (match == SequenceMatch.EXACT_MATCH) {
                    exactOwners.add(owner);
                    exactBindings.add(binding);
                } else {
                    partialOwners.add(owner);
                    partialBindings.add(binding);
                }
            }
        }

        if (exactBindings.isEmpty() && partialBindings.isEmpty()) {
            if (continuing) {
                cancelPendingSequence();
                return true;
            }
            return false;
        }

        // Negotiate ShortcutOverrideEvent before firing or entering a window-scoped sequence.
        if (!continuing && anyWindowScoped && focus != null) {
            var overrideEvent = new ShortcutOverrideEvent(event, focus.widget());
            for (@Nullable Widget cur = focus.widget(); cur != null; cur = cur.parent()) {
                var handler = cur.shortcutOverrideHandler();
                if (handler != null) {
                    handler.accept(overrideEvent);
                    if (overrideEvent.isOverridden()) return false;
                }
                if (cur instanceof Control<?, ?> control && control.claimsInputMapOverride(event)) {
                    return false;
                }
            }
        }

        if (!exactBindings.isEmpty()) {
            if (continuing) cancelPendingSequence();
            if (exactBindings.size() > 1 || !partialBindings.isEmpty()) {
                if (!ambiguousListeners.isEmpty()) {
                    var all = new ArrayList<Widget>(exactOwners.size() + partialOwners.size());
                    all.addAll(exactOwners);
                    all.addAll(partialOwners);
                    var snapshot = List.copyOf(all);
                    for (var listener : List.copyOf(ambiguousListeners)) {
                        listener.accept(event, snapshot);
                    }
                }
                if (exactBindings.size() > 1 && conflictPolicy == AcceleratorConflictPolicy.DISALLOW_AMBIGUOUS) {
                    return false;
                }
            }
            int winner = 0;
            if (exactBindings.size() > 1 && conflictPolicy == AcceleratorConflictPolicy.NEAREST_FOCUS && focus != null) {
                int bestDistance = focusDistance(focus.widget(), exactOwners.getFirst());
                for (int i = 1; i < exactOwners.size(); i++) {
                    int dist = focusDistance(focus.widget(), exactOwners.get(i));
                    if (dist < bestDistance) {
                        bestDistance = dist;
                        winner = i;
                    }
                }
            }
            exactBindings.get(winner).action().run();
            return true;
        }

        enterPending(sequence, event, partialOwners, partialBindings);
        return true;
    }

    /// Stores the matched prefix, arms the single-shot timeout deadline, and publishes continuations.
    private void enterPending(List<KeyEvent> sequence, KeyEvent latest,
                              List<Widget> partialOwners, List<Widget.AcceleratorBinding> partialBindings) {
        if (timeoutHandle != null) {
            timeoutHandle.cancel();
            timeoutHandle = null;
        }
        long now = runtime.deadlines().nowNanos();
        if (pendingEvents.isEmpty()) {
            pendingStartedAtNanos = now;
        }
        pendingEvents.clear();
        pendingEvents.addAll(sequence);
        pendingOwners.clear();
        pendingOwners.addAll(partialOwners);
        consumedPrefixKeys[latest.physicalKey().ordinal()] = true;

        int prefixSize = sequence.size();
        @Unmodifiable List<KeyChord> prefix = partialBindings.getFirst().accelerator().steps().subList(0, prefixSize);
        var continuations = new ArrayList<ActiveKeySequence.Continuation>(partialBindings.size());
        for (int i = 0; i < partialBindings.size(); i++) {
            var binding = partialBindings.get(i);
            var acc = binding.accelerator();
            continuations.add(new ActiveKeySequence.Continuation(
                    partialOwners.get(i),
                    binding.description(),
                    acc,
                    acc.steps().subList(prefixSize, acc.stepCount())));
        }
        long expires = DeadlineScheduler.deadlineAfter(now, sequenceTimeout);
        timeoutHandle = runtime.deadlines().scheduleAt(expires, this::cancelPendingSequence);
        activeSequenceSignal.set(new ActiveKeySequence(prefix, continuations, pendingStartedAtNanos, expires));
    }

    /// Computes ancestor distance from {@code focused} to {@code candidate}, or {@link Integer#MAX_VALUE} if unrelated.
    private static int focusDistance(Widget focused, Widget candidate) {
        int dist = 0;
        for (@Nullable Widget cur = focused; cur != null; cur = cur.parent(), dist++) {
            if (cur == candidate) return dist;
        }
        return Integer.MAX_VALUE;
    }

    /// Reports whether {@code widget} is {@code ancestor} or lies within its subtree.
    private static boolean isDescendantOrSelf(Widget widget, Widget ancestor) {
        for (@Nullable Widget cur = widget; cur != null; cur = cur.parent()) {
            if (cur == ancestor) return true;
        }
        return false;
    }
}
