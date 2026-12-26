package org.glavo.oruto.widgets.editor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-writer piece table with persistent snapshots and transient composition.
@NotNullByDefault
@SuppressWarnings("exports")
public final class PieceTableDocument {
    /// Committed text and selection on either side of one atomic change.
    @NotNullByDefault
    private record Edit(Piece before, Piece after, int anchor, int caret, int nextAnchor, int nextCaret) {}

    /// Maximum number of retained undo entries to bound memory usage.
    private static final int MAX_UNDO_ENTRIES = 1024;
    /// Latest committed revision.
    private DocumentSnapshot current;
    /// Applied changes, newest first.
    private final ArrayDeque<Edit> undo = new ArrayDeque<>();
    /// Reverted changes, next first.
    private final ArrayDeque<Edit> redo = new ArrayDeque<>();
    /// Live view invalidations.
    private final List<Runnable> listeners = new ArrayList<>();
    /// Uncommitted text excluded from snapshots and history.
    private String composition = "";
    /// Half-open replacement range in committed text.
    private int start, end;

    /// Creates an empty document.
    public PieceTableDocument() { this(""); }

    /// Retains the original buffer at revision zero.
    public PieceTableDocument(String initial) { current = new DocumentSnapshot(Piece.of(initial), 0); }

    /// Safe to hand to background readers.
    public DocumentSnapshot snapshot() { return current; }

    /// Registers a synchronous invalidation callback and returns its unsubscribe operation.
    public Runnable onChange(Runnable listener) {
        listeners.add(Objects.requireNonNull(listener));
        return () -> listeners.remove(listener);
    }

    /// Allows views to unsubscribe during delivery.
    private void changed() {
        for (var listener : List.copyOf(listeners)) listener.run();
    }

    /// Inserts one undoable chunk.
    public DocumentSnapshot insert(int offset, String text) { return replace(offset, offset, text); }

    /// Removes an undoable half-open range.
    public DocumentSnapshot delete(int first, int last) { return replace(first, last, ""); }

    /// Records the replaced range as the previous selection.
    public DocumentSnapshot replace(int first, int last, String text) {
        int next = Math.addExact(first, text.length());
        return applyCommittedEdit(first, last, text, first, last, next, next);
    }

    /// Commits a single edit with directional selections. Invalid edits leave history unchanged.
    public DocumentSnapshot applyCommittedEdit(int first, int last, String text, int prevSelStart, int prevSelEnd,
                                                int nextSelStart, int nextSelEnd) {
        int length = current.length();
        Objects.checkFromToIndex(first, last, length);
        checkSelection(prevSelStart, prevSelEnd, length);
        checkSelection(nextSelStart, nextSelEnd, Math.addExact(length - (last - first), text.length()));
        var old = current.root;
        var root = Piece.join(Piece.join(old.slice(0, first), Piece.of(text)), old.slice(last, length));
        undo.push(new Edit(old, root, prevSelStart, prevSelEnd, nextSelStart, nextSelEnd));
        if (undo.size() > MAX_UNDO_ENTRIES) undo.removeLast();
        redo.clear();
        return publish(root);
    }

    /// Replaces the entire content outside undo history, resetting redo and incrementing the revision.
    public DocumentSnapshot resetContent(String text) {
        undo.clear();
        redo.clear();
        return publish(Piece.of(Objects.requireNonNull(text)));
    }

    /// Either endpoint can be the active end.
    private static void checkSelection(int a, int b, int length) {
        Objects.checkFromToIndex(Math.min(a, b), Math.max(a, b), length);
    }

    /// Ends composition and publishes exactly one revision.
    private DocumentSnapshot publish(Piece root) {
        composition = "";
        start = end = 0;
        var result = new DocumentSnapshot(root, Math.incrementExact(current.editRevision()));
        current = result;
        changed();
        return result;
    }

    /// Sets tentative text without touching the committed document.
    public void updatePreedit(int first, int last, String text) {
        Objects.checkFromToIndex(first, last, current.length());
        composition = Objects.requireNonNull(text);
        start = first;
        end = last;
        changed();
    }

    /// Cancels tentative text.
    public void clearPreedit() {
        if (hasPreedit() || start != 0 || end != 0) updatePreedit(0, 0, "");
    }

    /// Whether tentative text is visible.
    public boolean hasPreedit() { return !composition.isEmpty(); }

    /// Current tentative replacement.
    public String preeditText() { return composition; }

    /// Start of the composition in committed coordinates.
    public int preeditStart() { return start; }

    /// End of the composition in committed coordinates.
    public int preeditEnd() { return end; }

    /// Restores the previous text and selection, or returns null at the history boundary.
    public @Nullable EditResult undo() {
        if (undo.isEmpty()) return null;
        var edit = undo.pop();
        redo.push(edit);
        return new EditResult(publish(edit.before), edit.anchor, edit.caret);
    }

    /// Reapplies the next reverted change, or returns null after a divergent edit.
    public @Nullable EditResult redo() {
        if (redo.isEmpty()) return null;
        var edit = redo.pop();
        undo.push(edit);
        return new EditResult(publish(edit.after), edit.nextAnchor, edit.nextCaret);
    }
}
