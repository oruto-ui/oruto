package org.glavo.oruto.core.interaction;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Synchronous, zero-default-overhead emitter backing {@link InteractionSource}.
///
/// Active interactions are matched by reference identity so overlapping gestures at identical
/// coordinates remain distinct. Listener lists are copied only when mutated during dispatch.
@NotNullByDefault
public final class MutableInteractionSource implements InteractionSource {
    /// Active listeners in registration order, allocated lazily on first subscription.
    private @Nullable ArrayList<InteractionListener> listeners;
    /// Nesting depth of active {@link #emit(Interaction)} dispatches.
    private int dispatchDepth;
    /// Open press interactions matched by identity.
    private @Nullable ArrayList<PressInteraction.Press> activePresses;
    /// Open hover interactions matched by identity.
    private @Nullable ArrayList<HoverInteraction.Enter> activeHovers;
    /// Open focus interactions matched by identity.
    private @Nullable ArrayList<FocusInteraction.Focus> activeFocuses;
    /// Open drag interactions matched by identity.
    private @Nullable ArrayList<DragInteraction.Start> activeDrags;
    /// Lazily created reactive press signal.
    private @Nullable BooleanSignal pressedSignal;
    /// Lazily created reactive hover signal.
    private @Nullable BooleanSignal hoveredSignal;
    /// Lazily created reactive focus signal.
    private @Nullable BooleanSignal focusedSignal;
    /// Lazily created reactive focus-visible signal.
    private @Nullable BooleanSignal focusVisibleSignal;
    /// Lazily created reactive drag signal.
    private @Nullable BooleanSignal draggedSignal;
    /// Optional writer-thread check installed when bound to a mounted widget or runtime.
    private @Nullable Runnable writerThreadCheck;

    /// Creates an empty mutable interaction source.
    private MutableInteractionSource() {}

    /// Creates a new empty {@link MutableInteractionSource}.
    public static MutableInteractionSource create() {
        return new MutableInteractionSource();
    }

    /// Attaches an optional writer-thread guard invoked on {@link #emit(Interaction)}.
    public void writerThreadCheck(@Nullable Runnable check) {
        this.writerThreadCheck = check;
    }

    /// Subscribes {@code listener} synchronously in registration order until closed.
    @Override
    public Subscription subscribe(InteractionListener listener) {
        Objects.requireNonNull(listener, "listener");
        if (listeners == null) {
            listeners = new ArrayList<>(2);
        } else if (dispatchDepth > 0) {
            listeners = new ArrayList<>(listeners);
        }
        listeners.add(listener);
        boolean[] active = {true};
        return () -> {
            if (!active[0]) return;
            active[0] = false;
            removeListener(listener);
        };
    }

    /// Subscribes {@code listener} for the lifetime of {@code scope}.
    @Override
    public void subscribe(EffectScope scope, InteractionListener listener) {
        Objects.requireNonNull(scope, "scope");
        var sub = subscribe(listener);
        scope.onDispose(sub::unsubscribe);
    }

    /// Removes the exact listener registration using copy-on-write during active dispatch.
    private void removeListener(InteractionListener listener) {
        if (listeners == null) return;
        int idx = indexOfIdentity(listeners, listener);
        if (idx < 0) return;
        if (dispatchDepth > 0) {
            listeners = new ArrayList<>(listeners);
        }
        listeners.remove(idx);
    }

    /// Updates active state, refreshes lazy boolean signals, and notifies listeners synchronously.
    public void emit(Interaction interaction) {
        Objects.requireNonNull(interaction, "interaction");
        if (writerThreadCheck != null) {
            writerThreadCheck.run();
        }
        updateState(interaction);
        @Nullable ArrayList<InteractionListener> snapshot = listeners;
        if (snapshot == null || snapshot.isEmpty()) return;
        dispatchDepth++;
        try {
            for (int i = 0; i < snapshot.size(); i++) {
                snapshot.get(i).onInteraction(interaction);
            }
        } finally {
            dispatchDepth--;
        }
    }

    /// Emits synthetic cancel, exit, and unfocus events for all currently open interactions.
    public void reset() {
        if (activePresses != null && !activePresses.isEmpty()) {
            var presses = List.copyOf(activePresses);
            for (int i = 0; i < presses.size(); i++) {
                emit(new PressInteraction.Cancel(presses.get(i)));
            }
        }
        if (activeDrags != null && !activeDrags.isEmpty()) {
            var drags = List.copyOf(activeDrags);
            for (int i = 0; i < drags.size(); i++) {
                emit(new DragInteraction.Cancel(drags.get(i)));
            }
        }
        if (activeHovers != null && !activeHovers.isEmpty()) {
            var hovers = List.copyOf(activeHovers);
            for (int i = 0; i < hovers.size(); i++) {
                emit(new HoverInteraction.Exit(hovers.get(i)));
            }
        }
        if (activeFocuses != null && !activeFocuses.isEmpty()) {
            var focuses = List.copyOf(activeFocuses);
            for (int i = 0; i < focuses.size(); i++) {
                emit(new FocusInteraction.Unfocus(focuses.get(i)));
            }
        }
    }

    /// Records the interaction in its identity-matched active list and updates any allocated signals.
    private void updateState(Interaction interaction) {
        switch (interaction) {
            case PressInteraction.Press press -> {
                if (activePresses == null) activePresses = new ArrayList<>(2);
                activePresses.add(press);
                syncSignal(pressedSignal, true);
            }
            case PressInteraction.Release release -> {
                if (removeIdentity(activePresses, release.press())) {
                    syncSignal(pressedSignal, peekPressed());
                }
            }
            case PressInteraction.Cancel cancel -> {
                if (removeIdentity(activePresses, cancel.press())) {
                    syncSignal(pressedSignal, peekPressed());
                }
            }
            case HoverInteraction.Enter enter -> {
                if (activeHovers == null) activeHovers = new ArrayList<>(2);
                activeHovers.add(enter);
                syncSignal(hoveredSignal, true);
            }
            case HoverInteraction.Exit exit -> {
                if (removeIdentity(activeHovers, exit.enter())) {
                    syncSignal(hoveredSignal, peekHovered());
                }
            }
            case FocusInteraction.Focus focus -> {
                if (activeFocuses == null) activeFocuses = new ArrayList<>(2);
                activeFocuses.add(focus);
                syncSignal(focusedSignal, true);
                if (focus.focusVisible()) syncSignal(focusVisibleSignal, true);
            }
            case FocusInteraction.Unfocus unfocus -> {
                if (removeIdentity(activeFocuses, unfocus.focus())) {
                    syncSignal(focusedSignal, peekFocused());
                    syncSignal(focusVisibleSignal, peekFocusVisible());
                }
            }
            case DragInteraction.Start start -> {
                if (activeDrags == null) activeDrags = new ArrayList<>(2);
                activeDrags.add(start);
                syncSignal(draggedSignal, true);
            }
            case DragInteraction.Stop stop -> {
                if (removeIdentity(activeDrags, stop.start())) {
                    syncSignal(draggedSignal, peekDragged());
                }
            }
            case DragInteraction.Cancel cancel -> {
                if (removeIdentity(activeDrags, cancel.start())) {
                    syncSignal(draggedSignal, peekDragged());
                }
            }
        }
    }

    /// Lazily allocates and returns the pressed signal.
    @Override
    public ReadableBooleanSignal isPressed() {
        if (pressedSignal == null) pressedSignal = Signal.ofBoolean(peekPressed());
        return pressedSignal;
    }

    /// Lazily allocates and returns the hovered signal.
    @Override
    public ReadableBooleanSignal isHovered() {
        if (hoveredSignal == null) hoveredSignal = Signal.ofBoolean(peekHovered());
        return hoveredSignal;
    }

    /// Lazily allocates and returns the focused signal.
    @Override
    public ReadableBooleanSignal isFocused() {
        if (focusedSignal == null) focusedSignal = Signal.ofBoolean(peekFocused());
        return focusedSignal;
    }

    /// Lazily allocates and returns the focus-visible signal.
    @Override
    public ReadableBooleanSignal isFocusVisible() {
        if (focusVisibleSignal == null) focusVisibleSignal = Signal.ofBoolean(peekFocusVisible());
        return focusVisibleSignal;
    }

    /// Lazily allocates and returns the dragged signal.
    @Override
    public ReadableBooleanSignal isDragged() {
        if (draggedSignal == null) draggedSignal = Signal.ofBoolean(peekDragged());
        return draggedSignal;
    }

    /// Returns whether any press is open without subscribing.
    @Override
    public boolean peekPressed() {
        return activePresses != null && !activePresses.isEmpty();
    }

    /// Returns whether any hover is open without subscribing.
    @Override
    public boolean peekHovered() {
        return activeHovers != null && !activeHovers.isEmpty();
    }

    /// Returns whether any focus is open without subscribing.
    @Override
    public boolean peekFocused() {
        return activeFocuses != null && !activeFocuses.isEmpty();
    }

    /// Returns whether any drag is open without subscribing.
    @Override
    public boolean peekDragged() {
        return activeDrags != null && !activeDrags.isEmpty();
    }

    /// Returns whether any open focus carries {@code focusVisible == true}.
    private boolean peekFocusVisible() {
        if (activeFocuses == null) return false;
        for (int i = 0; i < activeFocuses.size(); i++) {
            if (activeFocuses.get(i).focusVisible()) return true;
        }
        return false;
    }

    /// Returns whether any open press matches {@code part}.
    @Override
    public boolean peekPressed(@Nullable PartId part) {
        return containsPart(activePresses, part);
    }

    /// Returns whether any open hover matches {@code part}.
    @Override
    public boolean peekHovered(@Nullable PartId part) {
        return containsPart(activeHovers, part);
    }

    /// Returns whether any element in {@code list} targets {@code part} by reference equality.
    private static boolean containsPart(@Nullable List<? extends Interaction> list, @Nullable PartId part) {
        if (list == null) return false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).partId() == part) return true;
        }
        return false;
    }

    /// Finds an element by reference identity.
    private static <T> int indexOfIdentity(List<T> list, T target) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i) == target) return i;
        }
        return -1;
    }

    /// Removes the first occurrence matching {@code target} by identity.
    private static <T> boolean removeIdentity(@Nullable List<T> list, T target) {
        if (list == null) return false;
        int idx = indexOfIdentity(list, target);
        if (idx < 0) return false;
        list.remove(idx);
        return true;
    }

    /// Writes {@code value} only when the lazy signal exists and changed.
    private static void syncSignal(@Nullable BooleanSignal signal, boolean value) {
        if (signal != null && signal.peek() != value) {
            signal.set(value);
        }
    }
}
