package org.glavo.oruto.widgets.collection;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerCaptureMode;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.widgets.OverlayBars;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Routes pointer and keyboard interactions (scrollbars, resize dividers, reorder drags, touch taps, inline edits)
/// for {@link VirtualTableWidget}.
@NotNullByDefault
final class VirtualTableInteraction {
    /// Utility class.
    private VirtualTableInteraction() {}

    /// Handles presses in viewport coordinates, prioritizing scrollbars, resize grips, header drag, and inline edit.
    static <T> void pointerEvent(VirtualTableWidget<T> table, RoutedEventContext<PointerEvent> cx,
                                 TableColumnLayout<T> columnLayout, TableSelectionModel<T> rowModel,
                                 TableHeaderSection<T> headerSection, TableInlineEditor<T> inlineEditor,
                                 OverlayBars scrollBars) {
        var e = cx.event();
        if (e.action() == PointerAction.SCROLL) return;
        int id = e.pointerId();
        inlineEditor.releaseEditorPressIfMatching(id, e.action());
        if (e.action() == PointerAction.CANCEL) {
            rowModel.releaseBody(id, table);
            if (scrollBars.isDragging(id)) {
                scrollBars.reset();
                table.repaintInteraction();
            }
            headerSection.cancelIfPointer(id, table::repaintInteraction);
            return;
        }
        if (e.button() > 1 && (e.action() == PointerAction.DOWN || e.action() == PointerAction.UP)) return;
        if (cx.target().isOverlay() && !rowModel.containsPress(id)) return;
        if (e.action() == PointerAction.UP && id == rowModel.touchBodyPointer()) {
            Object rowKey = Objects.requireNonNull(rowModel.touchBodyRowKey());
            int column = rowModel.touchBodyCol();
            var down = Objects.requireNonNull(rowModel.touchBodyDown());
            table.runtime().inputDispatcher().releasePointerCapture(id);
            rowModel.releaseBody(id, table);
            if (!org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(table)
                    && Math.hypot(e.x() - down.x(), e.y() - down.y()) <= 8
                    && bodyClick(table, rowKey, column, down, columnLayout, rowModel, inlineEditor)) {
                cx.preventDefault();
            }
            return;
        }
        if (org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(table)) return;
        var frame = Objects.requireNonNull(table.runtime().lastHitTestSnapshot());
        var bounds = Objects.requireNonNull(frame.entry(table, null)).worldBounds();
        float logicalX = cx.logicalX(), vx = logicalX - bounds.x(), vy = cx.logicalY() - bounds.y();
        if (scrollBars.tryHandlePointer(cx)) {
            return;
        }
        float height = table.headerHeight();
        float viewportWidth = table.viewportWidth();
        double scrollX = table.scrollX();
        headerSection.updateHoverCursor(e, vx, vy, height, viewportWidth, scrollX);
        switch (e.action()) {
            case DOWN -> {
                if (inlineEditor.handleDown(id, cx.target())) return;
                if (inlineEditor.editingCell() != null) {
                    if (inlineEditor.commitsOnBlur()) table.commitEdit();
                    else table.cancelEdit();
                }
                int i = columnLayout.columnAtViewportX(vx, viewportWidth, scrollX);
                if (i < 0 || i >= columnLayout.columns().size()) return;
                if (vy < height) {
                    headerSection.handleDown(i, e, logicalX, vx, viewportWidth, scrollX, cx,
                            () -> table.autoFitColumn(columnLayout.column(i).id()));
                    return;
                }
                int row = table.rowIndexAtCoord(vy - height + table.scrollY());
                if (row < 0 || row >= rowModel.order().size()) return;
                Object rowKey = rowModel.order().get(row);
                if (e.kind() == PointerKind.TOUCH) {
                    if (rowModel.touchBodyPointer() >= 0) return;
                    for (@Nullable Widget w = cx.target(); w != table && w != null; w = w.parent()) {
                        if (w instanceof ScrollableViewport) return;
                    }
                    rowModel.beginTouchBody(id, rowKey, i, e);
                } else if (bodyClick(table, rowKey, i, e, columnLayout, rowModel, inlineEditor)) {
                    cx.preventDefault();
                    return;
                }
                rowModel.addPress(id);
                table.runtime().inputDispatcher().setPointerCapture(id, table, null, PointerCaptureMode.INTERRUPTIBLE);
            }
            case MOVE -> headerSection.handleMove(id, logicalX, vx, viewportWidth, scrollX, table::onColumnLayoutChangedInternal);
            case UP -> {
                if (headerSection.isDraggingPointer(id) || rowModel.containsPress(id)) {
                    table.runtime().inputDispatcher().releasePointerCapture(id);
                }
                headerSection.handleUp(e, vx, vy, height, viewportWidth, scrollX, table::onColumnLayoutChangedInternal);
                rowModel.releaseBody(id, table);
            }
            default -> {}
        }
    }

    /// Selects a body cell and opens an editable cell on a second nearby press.
    private static <T> boolean bodyClick(VirtualTableWidget<T> table, Object rowKey, int column, PointerEvent event,
                                         TableColumnLayout<T> columnLayout, TableSelectionModel<T> rowModel,
                                         TableInlineEditor<T> inlineEditor) {
        boolean twice = inlineEditor.recordDoubleClick(rowKey, column, event);
        rowModel.choose(table, rowKey, event.modifiersMask());
        table.runtime().focusManager().requestFocus(new FocusTarget(table), false);
        if (!twice || !columnLayout.column(column).editable()) return false;
        return table.startEditing(rowKey, columnLayout.column(column).id());
    }

    /// Handles keyboard navigation, Escape header-reorder cancel, and F2 inline edit entry.
    static <T> void keyEvent(VirtualTableWidget<T> table, RoutedEventContext<KeyEvent> cx,
                             TableColumnLayout<T> columnLayout, TableSelectionModel<T> rowModel,
                             TableHeaderSection<T> headerSection, TableInlineEditor<T> inlineEditor) {
        var e = cx.event();
        if (e.action() == KeyAction.UP || org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(table)) return;
        if (e.physicalKey() == PhysicalKey.ESCAPE && headerSection.isReordering()) {
            headerSection.cancelReorder();
            cx.preventDefault();
            return;
        }
        var order = rowModel.order();
        if (order.isEmpty()) return;
        if (e.physicalKey() == PhysicalKey.F2 && inlineEditor.editingCell() == null) {
            var editable = columnLayout.editableColumnsInOrder();
            if (!editable.isEmpty()) {
                @Nullable Object active = rowModel.selection().activeKey();
                Object rowKey = active != null && order.contains(active) ? active : order.getFirst();
                table.startEditing(rowKey, columnLayout.column(editable.getFirst()).id());
                cx.preventDefault();
            }
            return;
        }
        if (rowModel.handleNavigationKey(table, e, table.bodyHeight(), table.pageRowHeight(), table::scrollRowIntoViewInternal)) {
            cx.preventDefault();
        }
    }
}
