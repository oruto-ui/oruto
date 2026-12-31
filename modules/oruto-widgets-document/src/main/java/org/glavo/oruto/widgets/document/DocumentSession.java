package org.glavo.oruto.widgets.document;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.undo.UndoCommand;
import org.glavo.oruto.core.undo.UndoStack;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Stateful reactive editing session owning a {@link RichDocument}, {@link DocumentSelection}, and {@link UndoStack}.
@NotNullByDefault
public final class DocumentSession {
    /// Default bounded history size for undo/redo commands.
    public static final int DEFAULT_UNDO_LIMIT = 1024;

    /// Reversible snapshot command supporting consecutive typing/deletion coalescing.
    @NotNullByDefault
    private final class SnapshotCommand implements UndoCommand {
        /// Human-readable description shown in undo/redo UI.
        private final String label;
        /// Coalescing category (`-1` disables merging).
        private final int mergeId;
        /// Document state prior to the edit.
        private final RichDocument beforeDoc;
        /// Selection state prior to the edit.
        private final DocumentSelection beforeSel;
        /// Document state after the edit (mutable during coalescing).
        private RichDocument afterDoc;
        /// Selection state after the edit (mutable during coalescing).
        private DocumentSelection afterSel;
        /// Dirty block IDs modified by this command.
        private @Unmodifiable Set<DocumentNodeId> dirtyIds;

        /// Creates a snapshot command capturing before/after document and selection pairs.
        SnapshotCommand(String label, int mergeId, RichDocument beforeDoc, DocumentSelection beforeSel,
                        RichDocument afterDoc, DocumentSelection afterSel, @Unmodifiable Set<DocumentNodeId> dirtyIds) {
            this.label = label;
            this.mergeId = mergeId;
            this.beforeDoc = beforeDoc;
            this.beforeSel = beforeSel;
            this.afterDoc = afterDoc;
            this.afterSel = afterSel;
            this.dirtyIds = dirtyIds;
        }

        @Override public String label() { return label; }
        @Override public int mergeId() { return mergeId; }

        @Override public void redo() {
            commitState(afterDoc, afterSel, dirtyIds);
        }

        @Override public void undo() {
            commitState(beforeDoc, beforeSel, dirtyIds);
        }

        @Override public boolean mergeWith(UndoCommand next) {
            if (!(next instanceof SnapshotCommand other)) return false;
            // Only coalesce edits whose caret continues seamlessly from the previous end position.
            if (!afterSel.focus().sameBlock(other.beforeSel.focus())
                    || !afterSel.equals(other.beforeSel)) {
                return false;
            }
            this.afterDoc = other.afterDoc;
            this.afterSel = other.afterSel;
            var combined = new java.util.LinkedHashSet<>(this.dirtyIds);
            combined.addAll(other.dirtyIds);
            this.dirtyIds = Set.copyOf(combined);
            return true;
        }
    }

    /// Backing reactive document signal.
    private final Signal<RichDocument> document;
    /// Backing reactive selection signal.
    private final Signal<DocumentSelection> selection;
    /// Reactive effective inline marks at caret/selection start.
    private final ReadableSignal<TextMarkStyle> activeMarks;
    /// Reactive paragraph style of the active block.
    private final ReadableSignal<ParagraphStyle> activeParagraphStyle;
    /// Reactive active leaf block containing the caret.
    private final ReadableSignal<DocumentBlock> activeBlock;
    /// Reversible history stack bound to this session.
    private final UndoStack undoStack;
    /// Optional listener notified with dirty block IDs after each document change.
    private @Nullable java.util.function.Consumer<Set<DocumentNodeId>> dirtyListener;

    /// Creates a new session over {@code initialDocument} with a fresh bounded {@link UndoStack}.
    public DocumentSession(RichDocument initialDocument) {
        this(initialDocument, createDefaultUndoStack());
    }

    /// Creates a new session over {@code initialDocument} bound to caller-owned {@code undoStack}.
    public DocumentSession(RichDocument initialDocument, UndoStack undoStack) {
        Objects.requireNonNull(initialDocument, "initialDocument");
        Objects.requireNonNull(undoStack, "undoStack");
        this.document = Signal.of(initialDocument);
        this.selection = Signal.of(DocumentSelection.START.clampTo(initialDocument));
        this.undoStack = undoStack;
        this.activeBlock = Signal.computed(() -> {
            var doc = document.get();
            var sel = selection.get().clampTo(doc);
            return doc.blockAt(sel.focus().blockPath());
        });
        this.activeMarks = Signal.computed(() -> {
            var doc = document.get();
            var sel = selection.get().clampTo(doc);
            return sel.storedMarks() != null ? sel.storedMarks() : doc.markAt(sel.start(doc));
        });
        this.activeParagraphStyle = Signal.computed(() -> switch (activeBlock.get()) {
            case DocumentBlock.TextContainerBlock tc -> tc.style();
            case DocumentBlock.CodeBlock code -> code.style();
            case DocumentBlock.BlockquoteBlock quote -> quote.style();
            default -> ParagraphStyle.DEFAULT;
        });
    }

    /// Builds a default undo stack limited to {@link #DEFAULT_UNDO_LIMIT} entries.
    private static UndoStack createDefaultUndoStack() {
        var stack = new UndoStack();
        stack.setUndoLimit(DEFAULT_UNDO_LIMIT);
        return stack;
    }

    /// Registers a listener invoked whenever document blocks change (receives dirty block IDs).
    void setDirtyListener(@Nullable java.util.function.Consumer<Set<DocumentNodeId>> listener) {
        this.dirtyListener = listener;
    }

    /// Reactive immutable document signal.
    public ReadableSignal<RichDocument> document() { return document; }

    /// Reactive immutable selection signal.
    public ReadableSignal<DocumentSelection> selection() { return selection; }

    /// Reactive effective inline marks at caret (honors {@link DocumentSelection#storedMarks()}).
    public ReadableSignal<TextMarkStyle> activeMarks() { return activeMarks; }

    /// Reactive paragraph style of the active block.
    public ReadableSignal<ParagraphStyle> activeParagraphStyle() { return activeParagraphStyle; }

    /// Reactive active leaf block containing the caret.
    public ReadableSignal<DocumentBlock> activeBlock() { return activeBlock; }

    /// Returns the undo stack owning this session's reversible history.
    public UndoStack undoStack() { return undoStack; }

    /// Returns {@code true} when uncommitted edits exist relative to the last {@link #markSaved()} checkpoint.
    public boolean isDirty() { return !undoStack.isClean(); }

    /// Records the current document state as clean (for example, after saving).
    public void markSaved() { undoStack.setClean(); }

    /// Replaces the entire document and clears history to a fresh clean state.
    public void replaceDocument(RichDocument nextDocument) {
        Objects.requireNonNull(nextDocument, "nextDocument");
        undoStack.clear();
        commitState(nextDocument, DocumentSelection.START.clampTo(nextDocument), Set.of());
    }

    /// Updates only the selection without pushing an undo entry.
    public void setSelection(DocumentSelection nextSelection) {
        var doc = document.peek();
        selection.set(Objects.requireNonNull(nextSelection, "nextSelection").clampTo(doc));
    }

    /// Runs a transaction built by {@code edit}, recording reversible history whenever the document changed.
    public DocumentMutationResult apply(Function<DocumentTransaction, DocumentTransaction> edit) {
        Objects.requireNonNull(edit, "edit");
        var beforeDoc = document.peek();
        var beforeSel = selection.peek().clampTo(beforeDoc);
        var tx = new DocumentTransaction(beforeDoc, beforeSel);
        edit.apply(tx);
        var result = tx.build();
        if (tx.hasDocumentChanges()) {
            var cmd = new SnapshotCommand(result.label(), result.mergeId(),
                    beforeDoc, beforeSel, result.document(), result.selection(), result.dirtyBlockIds());
            undoStack.push(cmd);
        } else if (!result.selection().equals(beforeSel)) {
            selection.set(result.selection());
        }
        return result;
    }

    /// Applies {@code nextDoc}/{@code nextSel} atomically inside one signal batch and notifies dirty listeners.
    private void commitState(RichDocument nextDoc, DocumentSelection nextSel, @Unmodifiable Set<DocumentNodeId> dirtyIds) {
        Signal.batch(() -> {
            document.set(nextDoc);
            selection.set(nextSel.clampTo(nextDoc));
        });
        if (dirtyListener != null) {
            dirtyListener.accept(dirtyIds);
        }
    }

    /// Inserts plain text at the caret (replacing selection).
    public DocumentMutationResult insertText(String text) {
        return apply(tx -> tx.insertText(text));
    }

    /// Inserts a soft line break.
    public DocumentMutationResult insertSoftBreak() {
        return apply(DocumentTransaction::insertSoftBreak);
    }

    /// Splits the block at the caret.
    public DocumentMutationResult splitBlock() {
        return apply(DocumentTransaction::splitBlock);
    }

    /// Deletes the active selection.
    public DocumentMutationResult deleteSelection() {
        return apply(DocumentTransaction::deleteSelection);
    }

    /// Deletes backward using {@code granularity}.
    public DocumentMutationResult deleteBackward(EditGranularity granularity) {
        return apply(tx -> tx.deleteBackward(granularity));
    }

    /// Deletes forward using {@code granularity}.
    public DocumentMutationResult deleteForward(EditGranularity granularity) {
        return apply(tx -> tx.deleteForward(granularity));
    }

    /// Toggles bold mark on the selection or pending typing marks.
    public DocumentMutationResult toggleBold() { return apply(DocumentTransaction::toggleBold); }

    /// Toggles italic mark on the selection or pending typing marks.
    public DocumentMutationResult toggleItalic() { return apply(DocumentTransaction::toggleItalic); }

    /// Toggles underline mark on the selection or pending typing marks.
    public DocumentMutationResult toggleUnderline() { return apply(DocumentTransaction::toggleUnderline); }

    /// Toggles strikethrough mark on the selection or pending typing marks.
    public DocumentMutationResult toggleStrikethrough() { return apply(DocumentTransaction::toggleStrikethrough); }

    /// Toggles inline code mark on the selection or pending typing marks.
    public DocumentMutationResult toggleCode() { return apply(DocumentTransaction::toggleCode); }

    /// Toggles superscript mark.
    public DocumentMutationResult toggleSuperscript() { return apply(DocumentTransaction::toggleSuperscript); }

    /// Toggles subscript mark.
    public DocumentMutationResult toggleSubscript() { return apply(DocumentTransaction::toggleSubscript); }

    /// Updates paragraph style on selected blocks.
    public DocumentMutationResult updateParagraphStyle(UnaryOperator<ParagraphStyle> updater) {
        return apply(tx -> tx.updateParagraphStyle(updater));
    }

    /// Inserts a table with {@code rows} and {@code cols}.
    public DocumentMutationResult insertTable(int rows, int cols) {
        return apply(tx -> tx.insertTable(rows, cols));
    }

    /// Selects the entire document from first leaf start to last leaf end.
    public void selectAll() {
        var doc = document.peek();
        var paths = doc.linearEditablePaths();
        if (paths.isEmpty()) return;
        var first = new DocumentPosition(paths.getFirst(), 0);
        var lastPath = paths.getLast();
        var last = new DocumentPosition(lastPath, doc.blockInlineLength(lastPath));
        selection.set(DocumentSelection.range(first, last));
    }
}
