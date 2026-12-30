package org.glavo.oruto.core.undo;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Reversible command stored in an {@link UndoStack}.
@NotNullByDefault
public interface UndoCommand {
    /// Human-readable description shown in Undo/Redo menus and tooltips (for example, `"Move Layer"`).
    String label();

    /// Applies or reapplies the change.
    void redo();

    /// Reverts the change.
    void undo();

    /// Non-negative identifier enabling consecutive command merging; negative disables merging.
    default int mergeId() {
        return -1;
    }

    /// Attempts to absorb {@code next} when both share a non-negative {@link #mergeId()}.
    /// Returns {@code true} when {@code this} has absorbed {@code next} and {@code next} may be discarded.
    default boolean mergeWith(UndoCommand next) {
        return false;
    }

    /// Reports whether merging has reduced this command to a no-op that may be popped from the stack.
    default boolean isObsolete() {
        return false;
    }

    /// Creates a simple non-merging command from redo and undo lambdas.
    static UndoCommand of(String label, Runnable redoAction, Runnable undoAction) {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(redoAction, "redoAction");
        Objects.requireNonNull(undoAction, "undoAction");
        return new UndoCommand() {
            @Override public String label() { return label; }
            @Override public void redo() { redoAction.run(); }
            @Override public void undo() { undoAction.run(); }
        };
    }
}
