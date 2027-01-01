package org.glavo.oruto.widgets.editor;

import java.util.Objects;
import org.glavo.oruto.core.undo.UndoCommand;
import org.glavo.oruto.core.undo.UndoGroup;
import org.glavo.oruto.core.undo.UndoStack;
import org.jetbrains.annotations.NotNullByDefault;

/// Records committed edits and restores directional selections on undo and redo.
@NotNullByDefault
final class EditorCommandHistory {
    /// Default bounded history size matching {@link PieceTableDocument}.
    private static final int DEFAULT_UNDO_LIMIT = 1024;
    /// Active undo stack published on {@link UndoGroup#FOCUSED_STACK}.
    private UndoStack undoStack;
    /// Editor whose document and selection receive the restored snapshots.
    private final TextEditorWidget editor;

    /// Starts with a bounded local undo stack.
    EditorCommandHistory(TextEditorWidget editor) {
        this.editor = editor;
        undoStack = new UndoStack();
        undoStack.setUndoLimit(DEFAULT_UNDO_LIMIT);
    }

    /// Returns the current local or shared stack.
    UndoStack stack() {
        return undoStack;
    }

    /// Routes subsequent commands to the supplied stack.
    void setStack(UndoStack stack) {
        undoStack = Objects.requireNonNull(stack, "stack");
    }

    /// Records one committed edit and selects its resulting range.
    void replace(int start, int end, String value, int nextStart, int nextEnd) {
        var edit = editor.document().applyCommittedEditRecorded(start, end, value,
                editor.anchorOffset(), editor.caretOffset(), nextStart, nextEnd);
        int mergeId = -1;
        if (start == end && value.length() == 1 && value.charAt(0) != '\n' && !Character.isISOControl(value.charAt(0))) {
            mergeId = 1;
        } else if (value.isEmpty() && end > start && end - start <= 2 && nextStart == start && nextEnd == start) {
            mergeId = 2;
        }
        undoStack.pushApplied(new EditorEditCommand(mergeId, edit, start, start + value.length()));
        select(nextStart, nextEnd);
    }

    /// Replays history via {@link #undoStack} while respecting read-only state.
    void replay(boolean redo) {
        if (editor.isReadOnly() || editor.effectivelyDisabled()) return;
        if (redo) undoStack.redo();
        else undoStack.undo();
    }

    /// Restores a directional selection at valid grapheme boundaries.
    private void select(int anchor, int caret) {
        editor.select(editor.boundary(anchor), editor.boundary(caret));
    }

    /// Coalescing undo command backed by persistent {@link Piece} snapshots.
    @NotNullByDefault
    private final class EditorEditCommand implements UndoCommand {
        /// Merge category (`1` = typing, `2` = backspace, `-1` = atomic).
        private final int mergeId;
        /// Snapshot prior to the edit.
        private final Piece before;
        /// Snapshot after the edit (updated on coalesce).
        private Piece after;
        /// Selection prior to the edit.
        private final int prevAnchor, prevCaret;
        /// Selection after the edit (updated on coalesce).
        private int nextAnchor, nextCaret;
        /// Replacement range bounds used to test adjacency when coalescing.
        private int first, endAfter;

        /// Captures the snapshots and replacement range of an already applied edit.
        EditorEditCommand(int mergeId, PieceTableDocument.Edit edit, int first, int endAfter) {
            this.mergeId = mergeId;
            this.before = edit.before();
            this.after = edit.after();
            this.prevAnchor = edit.anchor();
            this.prevCaret = edit.caret();
            this.nextAnchor = edit.nextAnchor();
            this.nextCaret = edit.nextCaret();
            this.first = first;
            this.endAfter = endAfter;
        }

        /// Short action name displayed by history controls.
        @Override public String label() { return mergeId == 2 ? "Delete" : "Typing"; }
        /// Returns the coalescing category for adjacent edits.
        @Override public int mergeId() { return mergeId; }

        /// Restores the state before the first edit in the group.
        @Override public void undo() {
            editor.document().restoreSnapshot(before);
            select(prevAnchor, prevCaret);
        }

        /// Restores the state after the last edit in the group.
        @Override public void redo() {
            editor.document().restoreSnapshot(after);
            select(nextAnchor, nextCaret);
        }

        /// Coalesces adjacent typing or backward deletion commands.
        @Override public boolean mergeWith(UndoCommand next) {
            if (!(next instanceof EditorEditCommand other) || mergeId < 0 || mergeId != other.mergeId) {
                return false;
            }
            if (mergeId == 1 && other.first == endAfter) {
                after = other.after;
                endAfter = other.endAfter;
                nextAnchor = other.nextAnchor;
                nextCaret = other.nextCaret;
                return true;
            }
            if (mergeId == 2 && other.endAfter == first) {
                after = other.after;
                first = other.first;
                nextAnchor = other.nextAnchor;
                nextCaret = other.nextCaret;
                return true;
            }
            return false;
        }
    }
}
