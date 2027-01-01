package org.glavo.oruto.core.undo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Bounded, reactive Undo/Redo history stack supporting command merging, nested macros, and clean-state tracking.
@NotNullByDefault
public final class UndoStack {
    /// Composite command collecting nested macro entries for atomic undo/redo.
    @NotNullByDefault
    private static final class MacroCommand implements UndoCommand {
        /// Display name of the macro.
        private final String label;
        /// Child commands in execution order.
        private final List<UndoCommand> commands = new ArrayList<>();

        /// Starts a new empty macro frame.
        MacroCommand(String label) {
            this.label = label;
        }

        @Override public String label() { return label; }

        @Override public void redo() {
            for (int i = 0; i < commands.size(); i++) {
                commands.get(i).redo();
            }
        }

        @Override public void undo() {
            for (int i = commands.size() - 1; i >= 0; i--) {
                commands.get(i).undo();
            }
        }
    }

    /// Stored command history in execution order.
    private final List<UndoCommand> commands = new ArrayList<>();
    /// Open macro frames from outermost to innermost.
    private final Deque<MacroCommand> openMacros = new ArrayDeque<>();
    /// Index of the next redo command (`0..commands.size()`).
    private int index;
    /// Saved clean checkpoint index, or `-1` if unreachable.
    private int cleanIndex;
    /// Maximum retained entries (`0` means unlimited).
    private int undoLimit;

    /// Reactive signal indicating whether {@link #undo()} can step backward.
    private final BooleanSignal canUndo = Signal.ofBoolean(false);
    /// Reactive signal indicating whether {@link #redo()} can step forward.
    private final BooleanSignal canRedo = Signal.ofBoolean(false);
    /// Reactive signal indicating whether the stack is at the saved clean checkpoint.
    private final BooleanSignal clean = Signal.ofBoolean(true);
    /// Reactive label of the next command to undo, or empty string.
    private final Signal<String> undoText = Signal.of("");
    /// Reactive label of the next command to redo, or empty string.
    private final Signal<String> redoText = Signal.of("");
    /// Reactive current pointer index.
    private final IntSignal indexSignal = Signal.ofInt(0);
    /// Reactive total entry count.
    private final IntSignal countSignal = Signal.ofInt(0);

    /// Creates an empty unlimited undo stack starting clean at index 0.
    public UndoStack() {}

    /// Configures maximum retained entries (`0` = unlimited); evicts oldest entries immediately if needed.
    public void setUndoLimit(int limit) {
        if (limit < 0) throw new IllegalArgumentException("undoLimit must be >= 0: " + limit);
        this.undoLimit = limit;
        if (limit > 0) {
            if (enforceLimit()) {
                syncSignals();
            }
        }
    }

    /// Returns the maximum retained entries (`0` = unlimited).
    public int undoLimit() { return undoLimit; }

    /// Executes {@code command.redo()} and pushes {@code command} onto the stack (or active macro).
    /// If {@code command.redo()} throws, stack state remains unmodified.
    public void push(UndoCommand command) {
        Objects.requireNonNull(command, "command");
        command.redo();
        recordApplied(command);
    }

    /// Records a command whose effect has already been applied (for example, during interactive dragging).
    public void pushApplied(UndoCommand command) {
        Objects.requireNonNull(command, "command");
        recordApplied(command);
    }

    /// Inserts an already-applied command, handling open macros, redo truncation, merging, and history limits.
    private void recordApplied(UndoCommand command) {
        if (!openMacros.isEmpty()) {
            openMacros.peekLast().commands.add(command);
            return;
        }
        // Discard any redo tail above current index.
        if (index < commands.size()) {
            commands.subList(index, commands.size()).clear();
            if (cleanIndex > index) {
                cleanIndex = -1;
            }
        }
        // Never merge across a saved clean checkpoint.
        if (index > 0 && cleanIndex != index && command.mergeId() >= 0) {
            var top = commands.get(index - 1);
            if (top.mergeId() == command.mergeId() && top.mergeWith(command)) {
                if (top.isObsolete()) {
                    commands.remove(index - 1);
                    index--;
                }
                syncSignals();
                return;
            }
        }
        commands.add(command);
        index++;
        enforceLimit();
        syncSignals();
    }

    /// Evicts oldest entries when a positive {@link #undoLimit} is exceeded; returns {@code true} if any were removed.
    private boolean enforceLimit() {
        if (undoLimit <= 0 || commands.size() <= undoLimit) return false;
        int excess = commands.size() - undoLimit;
        commands.subList(0, excess).clear();
        index = Math.max(0, index - excess);
        if (cleanIndex >= 0) {
            cleanIndex -= excess;
            if (cleanIndex < 0) cleanIndex = -1;
        }
        return true;
    }

    /// Reverts the command immediately before {@link #index()}.
    public boolean undo() {
        if (!openMacros.isEmpty() || index <= 0) return false;
        var cmd = commands.get(index - 1);
        cmd.undo();
        index--;
        syncSignals();
        return true;
    }

    /// Reapplies the command at {@link #index()}.
    public boolean redo() {
        if (!openMacros.isEmpty() || index >= commands.size()) return false;
        var cmd = commands.get(index);
        cmd.redo();
        index++;
        syncSignals();
        return true;
    }

    /// Steps incrementally to {@code targetIndex} (`0..count()`). Forbidden while a macro is open.
    public void setIndex(int targetIndex) {
        if (!openMacros.isEmpty()) throw new IllegalStateException("Cannot call setIndex while a macro is open");
        if (targetIndex < 0 || targetIndex > commands.size()) {
            throw new IndexOutOfBoundsException("targetIndex=" + targetIndex + ", count=" + commands.size());
        }
        while (index > targetIndex) {
            var cmd = commands.get(index - 1);
            cmd.undo();
            index--;
        }
        while (index < targetIndex) {
            var cmd = commands.get(index);
            cmd.redo();
            index++;
        }
        syncSignals();
    }

    /// Opens an atomic macro frame returned as a try-with-resources scope.
    public UndoMacroScope macro(String label) {
        beginMacro(label);
        return new UndoMacroScope() {
            private boolean closed;
            @Override public void close() {
                if (closed) return;
                closed = true;
                endMacro();
            }
        };
    }

    /// Begins a nested macro frame grouping subsequent commands into a single history entry.
    public void beginMacro(String label) {
        Objects.requireNonNull(label, "label");
        openMacros.addLast(new MacroCommand(label));
    }

    /// Ends the innermost macro frame, committing non-empty outermost macros as one atomic command.
    public void endMacro() {
        if (openMacros.isEmpty()) throw new IllegalStateException("No open macro to end");
        var macro = openMacros.removeLast();
        if (macro.commands.isEmpty()) return;
        recordApplied(macro);
    }

    /// Marks the current index as the saved clean checkpoint.
    public void setClean() {
        cleanIndex = index;
        syncSignals();
    }

    /// Marks the clean checkpoint unreachable until {@link #setClean()} or {@link #clear()} is called.
    public void resetClean() {
        cleanIndex = -1;
        syncSignals();
    }

    /// Clears all history entries and resets the stack to clean at index 0.
    public void clear() {
        if (!openMacros.isEmpty()) throw new IllegalStateException("Cannot clear while a macro is open");
        commands.clear();
        index = 0;
        cleanIndex = 0;
        syncSignals();
    }

    /// Returns whether {@link #undo()} can step backward.
    public boolean canUndo() { return index > 0 && openMacros.isEmpty(); }

    /// Returns whether {@link #redo()} can step forward.
    public boolean canRedo() { return index < commands.size() && openMacros.isEmpty(); }

    /// Returns whether the stack is currently at its saved clean checkpoint.
    public boolean isClean() { return cleanIndex == index; }

    /// Returns the current history pointer (`0..count()`).
    public int index() { return index; }

    /// Returns the total number of entries in this stack.
    public int count() { return commands.size(); }

    /// Returns the command at {@code i}, or {@code null} if out of range.
    public @Nullable UndoCommand command(int i) {
        return i >= 0 && i < commands.size() ? commands.get(i) : null;
    }

    /// Reactive signal indicating whether undo is currently available.
    public ReadableBooleanSignal canUndoSignal() { return canUndo; }

    /// Reactive signal indicating whether redo is currently available.
    public ReadableBooleanSignal canRedoSignal() { return canRedo; }

    /// Reactive signal indicating whether the stack is at the saved clean checkpoint.
    public ReadableBooleanSignal cleanSignal() { return clean; }

    /// Reactive label of the next command to undo, or {@code ""}.
    public ReadableSignal<String> undoTextSignal() { return undoText; }

    /// Reactive label of the next command to redo, or {@code ""}.
    public ReadableSignal<String> redoTextSignal() { return redoText; }

    /// Reactive current pointer index.
    public ReadableIntSignal indexSignal() { return indexSignal; }

    /// Reactive entry count.
    public ReadableIntSignal countSignal() { return countSignal; }

    /// Updates all reactive signals atomically inside a single batch.
    private void syncSignals() {
        boolean undoAvail = index > 0;
        boolean redoAvail = index < commands.size();
        String uText = undoAvail ? commands.get(index - 1).label() : "";
        String rText = redoAvail ? commands.get(index).label() : "";
        boolean isClean = cleanIndex == index;
        int idx = index;
        int cnt = commands.size();
        Signal.batch(() -> {
            canUndo.set(undoAvail);
            canRedo.set(redoAvail);
            clean.set(isClean);
            undoText.set(uText);
            redoText.set(rText);
            indexSignal.set(idx);
            countSignal.set(cnt);
        });
    }
}
