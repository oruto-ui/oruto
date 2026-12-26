package org.glavo.oruto.widgets.collection;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Editing context passed to {@link TableCellEditor#createEditor(CellEditContext)} when a cell enters edit mode.
@SuppressWarnings("exports")
@NotNullByDefault
public final class CellEditContext<T> {
    /// Live value snapshot of the row when editing began.
    private final T rowValue;
    /// Stable business key identifying the row.
    private final Object rowKey;
    /// Visual row index when editing began.
    private final int rowIndex;
    /// Identifier of the edited column.
    private final String columnId;
    /// Commits the active edit and closes the editor.
    private final Runnable commitAction;
    /// Cancels the active edit and closes the editor without flushing drafts.
    private final Runnable cancelAction;
    /// Optional editor-registered flush hook invoked by {@link VirtualTable#commitEdit()}.
    private @Nullable Runnable commitHook;

    /// Constructs a cell edit context bound to the owning table's commit and cancel actions.
    CellEditContext(T rowValue, Object rowKey, int rowIndex, String columnId,
                    Runnable commitAction, Runnable cancelAction) {
        this.rowValue = Objects.requireNonNull(rowValue, "rowValue");
        this.rowKey = Objects.requireNonNull(rowKey, "rowKey");
        this.rowIndex = rowIndex;
        this.columnId = Objects.requireNonNull(columnId, "columnId");
        this.commitAction = Objects.requireNonNull(commitAction, "commitAction");
        this.cancelAction = Objects.requireNonNull(cancelAction, "cancelAction");
    }

    /// Returns the row value snapshot at the time editing began.
    public T rowValue() {
        return rowValue;
    }

    /// Returns the stable business key of the edited row.
    public Object rowKey() {
        return rowKey;
    }

    /// Returns the zero-based visual row index at the time editing began.
    public int rowIndex() {
        return rowIndex;
    }

    /// Returns the identifier of the edited column.
    public String columnId() {
        return columnId;
    }

    /// Registers a callback invoked when the edit is committed via Enter, Tab, blur, or {@link VirtualTable#commitEdit()}.
    public void onCommit(Runnable hook) {
        commitHook = Objects.requireNonNull(hook, "hook");
    }

    /// Flushes any registered draft commit hook and exits edit mode.
    public void commit() {
        commitAction.run();
    }

    /// Discards the draft without invoking {@link #onCommit(Runnable)} and exits edit mode.
    public void cancel() {
        cancelAction.run();
    }

    /// Runs and clears the registered commit hook, if any.
    void runCommitHook() {
        @Nullable Runnable hook = commitHook;
        commitHook = null;
        if (hook != null) hook.run();
    }

    /// Clears any registered commit hook without invoking it.
    void clearCommitHook() {
        commitHook = null;
    }
}
