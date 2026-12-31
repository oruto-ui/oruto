package org.glavo.oruto.core.control;

import org.glavo.oruto.core.undo.UndoCommand;
import org.jetbrains.annotations.NotNullByDefault;

/// Coalescing undo command capturing one minimal committed replacement and both selections for {@link TextInput}.
@NotNullByDefault
final class TextInputEditCommand implements UndoCommand {
    /// Owning text input.
    private final TextInput owner;
    /// Merge category (`1` = contiguous typing, `2` = contiguous backspace, `-1` = atomic).
    private final int mergeId;
    /// UTF-16 offset where the replacement starts.
    private int offset;
    /// Text removed from the prior committed document.
    private String removed;
    /// Text inserted into the next committed document.
    private String inserted;
    /// Selection prior to the edit.
    private final int prevStart, prevEnd;
    /// Selection after the edit (updated on coalesce).
    private int nextStart, nextEnd;

    /// Creates a minimal undoable edit command.
    TextInputEditCommand(TextInput owner, int mergeId, int offset, String removed, String inserted,
                         int prevStart, int prevEnd, int nextStart, int nextEnd) {
        this.owner = owner;
        this.mergeId = mergeId;
        this.offset = offset;
        this.removed = removed;
        this.inserted = inserted;
        this.prevStart = prevStart;
        this.prevEnd = prevEnd;
        this.nextStart = nextStart;
        this.nextEnd = nextEnd;
    }

    @Override public String label() { return mergeId == 2 ? "Delete" : "Typing"; }
    @Override public int mergeId() { return mergeId; }

    @Override public void undo() {
        if (owner.isPassword()) return;
        String doc = owner.text();
        if (offset < 0 || offset + inserted.length() > doc.length() || !doc.startsWith(inserted, offset)) {
            return;
        }
        String target = doc.substring(0, offset) + removed + doc.substring(offset + inserted.length());
        owner.applyUndoState(target, prevStart, prevEnd);
    }

    @Override public void redo() {
        if (owner.isPassword()) return;
        String doc = owner.text();
        if (offset < 0 || offset + removed.length() > doc.length() || !doc.startsWith(removed, offset)) {
            return;
        }
        String target = doc.substring(0, offset) + inserted + doc.substring(offset + removed.length());
        owner.applyUndoState(target, nextStart, nextEnd);
    }

    @Override public boolean mergeWith(UndoCommand next) {
        if (!(next instanceof TextInputEditCommand other) || owner != other.owner
                || mergeId < 0 || mergeId != other.mergeId) {
            return false;
        }
        if (mergeId == 1 && other.offset == offset + inserted.length()) {
            inserted += other.inserted;
            nextStart = other.nextStart;
            nextEnd = other.nextEnd;
            return true;
        }
        if (mergeId == 2 && other.offset + other.removed.length() == offset) {
            removed = other.removed + removed;
            offset = other.offset;
            nextStart = other.nextStart;
            nextEnd = other.nextEnd;
            return true;
        }
        return false;
    }
}
