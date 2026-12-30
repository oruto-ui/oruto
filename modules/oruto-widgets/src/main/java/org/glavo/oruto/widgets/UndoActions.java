package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.undo.UndoGroup;
import org.glavo.oruto.core.undo.UndoStack;
import org.jetbrains.annotations.NotNullByDefault;

/// Factories producing live {@link UIAction} instances wired to {@link UndoStack} or {@link UndoGroup}.
@NotNullByDefault
public final class UndoActions {
    /// Utility factory only.
    private UndoActions() {}

    /// Creates a live Undo {@link UIAction} bound to {@code stack} with `Primary+Z`.
    public static UIAction undoAction(EffectScope scope, UndoStack stack) {
        return undoAction(scope, stack, text -> text.isEmpty() ? "Undo" : "Undo " + text);
    }

    /// Creates a live Undo {@link UIAction} bound to {@code stack} using a custom label formatter.
    public static UIAction undoAction(EffectScope scope, UndoStack stack, Function<String, String> formatter) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(stack, "stack");
        Objects.requireNonNull(formatter, "formatter");
        var action = UIAction.of("edit.undo", formatter.apply(stack.undoTextSignal().peek()), stack::undo)
                .accelerator(KeyboardAccelerator.primary(PhysicalKey.Z))
                .enabled(stack.canUndoSignal().peek());
        scope.effect(() -> {
            action.enabled().set(stack.canUndoSignal().get());
            action.label().set(formatter.apply(stack.undoTextSignal().get()));
        });
        return action;
    }

    /// Creates a live Redo {@link UIAction} bound to {@code stack} with `Primary+Shift+Z`.
    public static UIAction redoAction(EffectScope scope, UndoStack stack) {
        return redoAction(scope, stack, text -> text.isEmpty() ? "Redo" : "Redo " + text);
    }

    /// Creates a live Redo {@link UIAction} bound to {@code stack} using a custom label formatter.
    public static UIAction redoAction(EffectScope scope, UndoStack stack, Function<String, String> formatter) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(stack, "stack");
        Objects.requireNonNull(formatter, "formatter");
        var action = UIAction.of("edit.redo", formatter.apply(stack.redoTextSignal().peek()), stack::redo)
                .accelerator(KeyboardAccelerator.primaryShift(PhysicalKey.Z))
                .enabled(stack.canRedoSignal().peek());
        scope.effect(() -> {
            action.enabled().set(stack.canRedoSignal().get());
            action.label().set(formatter.apply(stack.redoTextSignal().get()));
        });
        return action;
    }

    /// Creates a live Undo {@link UIAction} bound to {@code group} with `Primary+Z`.
    public static UIAction undoAction(EffectScope scope, UndoGroup group) {
        return undoAction(scope, group, text -> text.isEmpty() ? "Undo" : "Undo " + text);
    }

    /// Creates a live Undo {@link UIAction} bound to {@code group} using a custom label formatter.
    public static UIAction undoAction(EffectScope scope, UndoGroup group, Function<String, String> formatter) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(formatter, "formatter");
        var action = UIAction.of("edit.undo", formatter.apply(group.undoTextSignal().peek()), group::undo)
                .accelerator(KeyboardAccelerator.primary(PhysicalKey.Z))
                .enabled(group.canUndoSignal().peek());
        scope.effect(() -> {
            action.enabled().set(group.canUndoSignal().get());
            action.label().set(formatter.apply(group.undoTextSignal().get()));
        });
        return action;
    }

    /// Creates a live Redo {@link UIAction} bound to {@code group} with `Primary+Shift+Z`.
    public static UIAction redoAction(EffectScope scope, UndoGroup group) {
        return redoAction(scope, group, text -> text.isEmpty() ? "Redo" : "Redo " + text);
    }

    /// Creates a live Redo {@link UIAction} bound to {@code group} using a custom label formatter.
    public static UIAction redoAction(EffectScope scope, UndoGroup group, Function<String, String> formatter) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(formatter, "formatter");
        var action = UIAction.of("edit.redo", formatter.apply(group.redoTextSignal().peek()), group::redo)
                .accelerator(KeyboardAccelerator.primaryShift(PhysicalKey.Z))
                .enabled(group.canRedoSignal().peek());
        scope.effect(() -> {
            action.enabled().set(group.canRedoSignal().get());
            action.label().set(formatter.apply(group.redoTextSignal().get()));
        });
        return action;
    }
}
