package org.glavo.oruto.core.undo;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.focus.FocusedValueKey;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Multiplexer routing global Undo/Redo commands and reactive state to the currently active document {@link UndoStack}.
@NotNullByDefault
public final class UndoGroup {
    /// Focused-value key exposing a pane or document's {@link UndoStack} for zero-glue global Undo switching.
    public static final FocusedValueKey<UndoStack> FOCUSED_STACK = FocusedValueKey.of("undoStack");

    /// Registered stacks belonging to this group.
    private final List<UndoStack> stacks = new ArrayList<>();
    /// Currently active stack, or {@code null} when no document is active.
    private final Signal<@Nullable UndoStack> activeStack = Signal.of(null);
    /// Internal scope re-bound whenever {@link #activeStack} changes.
    private @Nullable EffectScope activeSubscription;
    /// Derived availability for undo.
    private final BooleanSignal canUndo = Signal.ofBoolean(false);
    /// Derived availability for redo.
    private final BooleanSignal canRedo = Signal.ofBoolean(false);
    /// Derived clean state.
    private final BooleanSignal clean = Signal.ofBoolean(true);
    /// Derived undo command label.
    private final Signal<String> undoText = Signal.of("");
    /// Derived redo command label.
    private final Signal<String> redoText = Signal.of("");

    /// Creates an empty undo group with no active stack.
    public UndoGroup() {}

    /// Registers {@code stack} with this group if not already present.
    public void addStack(UndoStack stack) {
        Objects.requireNonNull(stack, "stack");
        if (!stacks.contains(stack)) {
            stacks.add(stack);
        }
    }

    /// Removes {@code stack} from this group, clearing active selection if it was active.
    public void removeStack(UndoStack stack) {
        Objects.requireNonNull(stack, "stack");
        stacks.remove(stack);
        if (activeStack.peek() == stack) {
            setActiveStack(null);
        }
    }

    /// Returns an immutable snapshot of all registered stacks.
    public @Unmodifiable List<UndoStack> stacks() {
        return List.copyOf(stacks);
    }

    /// Switches the active stack and rebinds all multiplexed signals.
    public void setActiveStack(@Nullable UndoStack stack) {
        if (stack != null && !stacks.contains(stack)) {
            stacks.add(stack);
        }
        if (activeSubscription != null) {
            activeSubscription.close();
            activeSubscription = null;
        }
        activeStack.set(stack);
        if (stack == null) {
            Signal.batch(() -> {
                canUndo.set(false);
                canRedo.set(false);
                clean.set(true);
                undoText.set("");
                redoText.set("");
            });
            return;
        }
        var scope = new EffectScope();
        activeSubscription = scope;
        scope.effect(() -> {
            boolean u = stack.canUndoSignal().get();
            boolean r = stack.canRedoSignal().get();
            boolean c = stack.cleanSignal().get();
            String ut = stack.undoTextSignal().get();
            String rt = stack.redoTextSignal().get();
            Signal.batch(() -> {
                canUndo.set(u);
                canRedo.set(r);
                clean.set(c);
                undoText.set(ut);
                redoText.set(rt);
            });
        });
    }

    /// Binds {@link #activeStackSignal()} to an external source (such as `focusManager.focusedValueSignal(UndoGroup.FOCUSED_STACK)`).
    public void bindActiveStack(EffectScope scope, ReadableSignal<@Nullable UndoStack> source) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(source, "source");
        scope.effect(() -> setActiveStack(source.get()));
    }

    /// Returns the reactive active stack signal.
    public ReadableSignal<@Nullable UndoStack> activeStackSignal() { return activeStack; }

    /// Returns the reactive multiplexed undo availability signal.
    public ReadableBooleanSignal canUndoSignal() { return canUndo; }

    /// Returns the reactive multiplexed redo availability signal.
    public ReadableBooleanSignal canRedoSignal() { return canRedo; }

    /// Returns the reactive multiplexed clean-state signal.
    public ReadableBooleanSignal cleanSignal() { return clean; }

    /// Returns the reactive multiplexed undo label signal.
    public ReadableSignal<String> undoTextSignal() { return undoText; }

    /// Returns the reactive multiplexed redo label signal.
    public ReadableSignal<String> redoTextSignal() { return redoText; }

    /// Performs undo on the active stack, returning {@code false} when inactive or unavailable.
    public boolean undo() {
        var stack = activeStack.peek();
        return stack != null && stack.undo();
    }

    /// Performs redo on the active stack, returning {@code false} when inactive or unavailable.
    public boolean redo() {
        var stack = activeStack.peek();
        return stack != null && stack.redo();
    }
}
