package org.glavo.oruto.widgets.collection;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Manages inline cell editing sessions, automatic {@link VirtualTable.OrderLock} acquisition,
/// editor slot mounting, blur/commit/cancel semantics, Tab traversal, and double-click detection.
@NotNullByDefault
final class TableInlineEditor<T> {
    /// Stable cell identity independent of row recycling.
    @NotNullByDefault
    private record BodyClickKey(Object rowKey, int column) {}

    /// Temporarily parents an inline editor widget so it can be re-attached across row rebuilds.
    @NotNullByDefault
    private static final class EditorSlot extends Component {
        /// Active inline editor widget.
        private final Widget child;

        /// Borrows a detached editor widget for this slot mount.
        EditorSlot(Widget child) {
            this.child = child;
        }

        /// Returns the borrowed editor widget.
        @Override protected Widget build(BuildContext cx) {
            return child;
        }
    }

    /// Owning table widget.
    private final VirtualTableWidget<T> table;
    /// Shared column layout state.
    private final TableColumnLayout<T> layout;
    /// Active inline cell edit coordinate, or {@code null} when not editing.
    private final Signal<@Nullable CellCoord> editing = Signal.of(null);
    /// Consecutive presses on the same logical body cell.
    private final ClickSequenceTracker cellClicks = new ClickSequenceTracker(Duration.ofMillis(400), 4f, 12f);

    /// Whether clicking outside the active editor commits instead of cancelling.
    private boolean commitOnBlur = true;
    /// Visual order lock held while a cell is actively editing.
    private @Nullable VirtualTableWidget<T>.OrderLock editOrderLock;
    /// Context for the currently active cell editor.
    private @Nullable CellEditContext<T> activeEditContext;
    /// Editor widget currently mounted inside the active cell slot.
    private @Nullable Widget activeEditorWidget;
    /// Slot currently hosting the active cell editor.
    private @Nullable VirtualTableWidget.Slot activeEditorSlot;
    /// Whether focus should be moved into the newly mounted editor after commit.
    private boolean focusEditorPending;
    /// Pointer that started within an inline editor.
    private int editorPressPointer = -1;

    /// Creates an inline cell editor coordinator for {@code table}.
    TableInlineEditor(VirtualTableWidget<T> table, TableColumnLayout<T> layout) {
        this.table = table;
        this.layout = layout;
    }

    /// Returns the currently edited cell coordinate, or {@code null} when inactive.
    @Nullable CellCoord editingCell() { return editing.peek(); }
    /// Returns the reactive signal reporting the active edit coordinate.
    ReadableSignal<@Nullable CellCoord> editingCellSignal() { return editing; }
    /// Sets whether clicking outside the active editor commits instead of cancelling.
    void commitOnBlur(boolean enabled) { commitOnBlur = enabled; }
    /// Returns whether clicking outside the active editor commits.
    boolean commitsOnBlur() { return commitOnBlur; }
    /// Returns whether {@code pointerId} pressed inside the active inline editor.
    boolean isEditorPointer(int pointerId) { return editorPressPointer == pointerId; }
    /// Clears editor click tracking after starting an edit or cancelling.
    void resetCellClicks() { cellClicks.reset(); }
    /// Tracks consecutive presses on the same logical cell.
    boolean recordDoubleClick(Object rowKey, int column, PointerEvent event) {
        return cellClicks.record(new BodyClickKey(rowKey, column), event) == 2;
    }
    /// Clears the editor press pointer on UP or CANCEL.
    void releaseEditorPressIfMatching(int pointerId, PointerAction action) {
        if (pointerId == editorPressPointer && (action == PointerAction.CANCEL || action == PointerAction.UP)) {
            editorPressPointer = -1;
        }
    }
    /// Marks a pointer down inside the active editor so scrolling yields to it.
    boolean handleDown(int pointerId, Widget target) {
        if (pointerId == editorPressPointer) editorPressPointer = -1;
        if (editing.peek() != null && isInsideActiveEditor(target)) {
            editorPressPointer = pointerId;
            return true;
        }
        return false;
    }

    /// Whether {@code (rowKey, colIdx)} is currently being edited.
    boolean isEditingCell(Object rowKey, int colIdx) {
        @Nullable CellCoord edit = editing.peek();
        return edit != null && edit.rowKey().equals(rowKey) && edit.columnId().equals(layout.column(colIdx).id());
    }

    /// Cancels editing if the hidden column matches the active edit.
    void cancelIfEditing(String columnId) {
        @Nullable CellCoord edit = editing.peek();
        if (edit != null && edit.columnId().equals(columnId)) finishEdit(false, Map.of());
    }

    /// Opens an inline editor for {@code (rowKey, columnId)}, acquiring an automatic order lock.
    boolean startEditing(Object rowKey, String columnId, Map<Object, Integer> rowPositions,
                         Map<Object, T> data, Consumer<Integer> scrollIntoView,
                         Consumer<Object> invalidateRow) {
        cellClicks.reset();
        if (org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(table)) return false;
        @Nullable Integer colIdx = layout.findIndex(columnId);
        if (colIdx == null || !layout.isVisibleAt(colIdx) || layout.column(colIdx).editor() == null) return false;
        int rowIdx = rowPositions.getOrDefault(rowKey, -1);
        if (rowIdx < 0 || !data.containsKey(rowKey)) return false;
        var coord = new CellCoord(rowKey, columnId);
        if (coord.equals(editing.peek())) return true;
        if (editing.peek() != null) finishEdit(true, Map.of());
        editOrderLock = table.freezeVisualOrder();
        scrollIntoView.accept(rowIdx);
        var context = new CellEditContext<>(data.get(rowKey), rowKey, rowIdx, columnId,
                table::commitEdit, table::cancelEdit);
        activeEditContext = context;
        activeEditorWidget = Objects.requireNonNull(layout.column(colIdx).editor()).createEditor(context);
        focusEditorPending = true;
        editing.set(coord);
        invalidateRow.accept(rowKey);
        table.markDirty(DirtyDomain.LAYOUT);
        return true;
    }

    /// Builds a slot hosting the active inline editor widget and schedules initial focus.
    @Nullable VirtualTableWidget.Slot createEditorSlot(boolean isPinned) {
        if (activeEditorWidget == null) return null;
        var editorBox = BoxWidget.create().child(new EditorSlot(activeEditorWidget))
                .style(s -> s.paddingInline(4).bind(StyleKey.BACKGROUND, () ->
                        Brush.solid(Theme.from(table.environment()).palette().surface())));
        var slot = new VirtualTableWidget.Slot(SemanticRole.CELL, editorBox, true, isPinned);
        activeEditorSlot = slot;
        if (focusEditorPending) {
            focusEditorPending = false;
            Widget editor = activeEditorWidget;
            table.runtime().scheduleAfterCommit(() -> {
                if (table.isMounted() && editor.isMounted()) {
                    table.runtime().focusManager().focusInitial(editor, FocusOrigin.PROGRAMMATIC);
                }
            });
        }
        return slot;
    }

    /// Completes or discards an active inline edit cleanly and returns focus to the table.
    void finishEdit(boolean commit, Map<Object, ? extends Widget> rows) {
        @Nullable CellCoord current = editing.peek();
        if (current == null) return;
        @Nullable CellEditContext<T> ctx = activeEditContext;
        @Nullable VirtualTableWidget<T>.OrderLock lock = editOrderLock;
        activeEditContext = null;
        activeEditorWidget = null;
        activeEditorSlot = null;
        editOrderLock = null;
        focusEditorPending = false;
        editing.set(null);
        if (ctx != null) {
            if (commit) ctx.runCommitHook();
            else ctx.clearCommitHook();
        }
        @Nullable Widget row = rows.get(current.rowKey());
        if (row != null) row.markDirty(DirtyDomain.LAYOUT);
        table.markDirty(DirtyDomain.LAYOUT);
        if (lock != null) lock.close();
        if (table.isMounted()) {
            var phase = table.runtime().currentPhase();
            if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH
                    || phase == CommitPhase.POST_COMMIT_EFFECTS) {
                table.runtime().focusManager().requestFocus(new FocusTarget(table), false);
            } else {
                table.runtime().scheduleAfterCommit(() -> {
                    if (table.isMounted()) table.runtime().focusManager().requestFocus(new FocusTarget(table), false);
                });
            }
        }
    }

    /// Advances editing to the next or previous visible editable cell, wrapping across rows.
    void stepEditCell(int delta, List<Object> order, Map<Object, Integer> rowPositions,
                      Consumer<Object> selectSingle, Runnable commit,
                      java.util.function.BiConsumer<Object, String> start) {
        @Nullable CellCoord current = editing.peek();
        if (current == null || order.isEmpty()) return;
        var editable = layout.editableColumnsInOrder();
        if (editable.isEmpty()) return;
        int colIdx = layout.index(current.columnId());
        int ec = editable.indexOf(colIdx);
        int ri = rowPositions.getOrDefault(current.rowKey(), -1);
        if (ec < 0 || ri < 0) return;
        int nextEc = ec + delta;
        int nextRi = ri;
        if (nextEc >= editable.size()) {
            nextEc = 0;
            nextRi = Math.min(order.size() - 1, ri + 1);
            if (nextRi == ri) { commit.run(); return; }
        } else if (nextEc < 0) {
            nextEc = editable.size() - 1;
            nextRi = Math.max(0, ri - 1);
            if (nextRi == ri) { commit.run(); return; }
        }
        Object nextRowKey = order.get(nextRi);
        String nextColId = layout.column(editable.get(nextEc)).id();
        commit.run();
        selectSingle.accept(nextRowKey);
        start.accept(nextRowKey, nextColId);
    }

    /// Intercepts Escape, Enter, and Tab/Shift+Tab bubbling out of an active inline cell editor.
    void handleEditingKeyEvent(RoutedEventContext<KeyEvent> cx, Runnable cancel, Runnable commit,
                               Consumer<Integer> step) {
        if (editing.peek() == null || cx.isDefaultPrevented()) return;
        var e = cx.event();
        if (e.action() != KeyAction.DOWN) return;
        switch (e.physicalKey()) {
            case ESCAPE -> { cancel.run(); cx.preventDefault(); cx.stopPropagation(); }
            case ENTER -> { commit.run(); cx.preventDefault(); cx.stopPropagation(); }
            case TAB -> { step.accept((e.modifiersMask() & KeyEvent.SHIFT) != 0 ? -1 : 1); cx.preventDefault(); cx.stopPropagation(); }
            default -> {}
        }
    }

    /// Returns whether {@code target} lies inside the currently active inline editor slot.
    private boolean isInsideActiveEditor(Widget target) {
        @Nullable VirtualTableWidget.Slot editorSlot = activeEditorSlot;
        if (editorSlot == null) return false;
        for (@Nullable Widget w = target; w != null; w = w.parent()) {
            if (w == editorSlot) return true;
        }
        return false;
    }

    /// Releases locks and transient edit state safely on table unmount.
    void onUnmount() {
        editorPressPointer = -1;
        cellClicks.reset();
        @Nullable VirtualTableWidget<T>.OrderLock lock = editOrderLock;
        editOrderLock = null;
        if (activeEditContext != null) {
            activeEditContext.clearCommitHook();
            activeEditContext = null;
        }
        activeEditorWidget = null;
        activeEditorSlot = null;
        focusEditorPending = false;
        if (lock != null) lock.close();
        if (!table.runtime().isClosed() && editing.peek() != null) {
            table.runtime().scheduleAfterCommit(() -> {
                if (!table.isMounted()) editing.set(null);
            });
        }
    }
}
