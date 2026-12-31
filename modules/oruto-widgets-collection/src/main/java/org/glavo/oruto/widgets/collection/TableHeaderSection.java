package org.glavo.oruto.widgets.collection;

import java.time.Duration;
import java.util.*;
import java.util.function.Supplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.*;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemePalette;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Manages header slot creation, multi-column sort state and priority badges, resize divider
/// and drag-reorder interactions, pinned boundary shadows, and hover cursor hints.
@NotNullByDefault
final class TableHeaderSection<T> {
    /// Drag activation distance for column header reordering in logical units.
    private static final float HEADER_DRAG_THRESHOLD_DP = 5f;
    /// Half-width of the resize handle hit zone along a column's trailing edge.
    private static final float RESIZE_GRIP_DP = 5f;
    /// Soft drop shadow width drawn beside pinned column boundaries when center content scrolls under them.
    private static final float PIN_SHADOW_WIDTH = 6f;

    /// Owning table widget.
    private final VirtualTableWidget<T> table;
    /// Shared column layout state.
    private final TableColumnLayout<T> layout;
    /// Active multi-column sort specifications (empty means unsorted).
    private final Signal<@Unmodifiable List<SortSpec>> sorts = Signal.of(List.of());
    /// Font chain backing {@link #sortBadgeCache}.
    private @Nullable FontFallbackChain sortBadgeChain;
    /// Cached shaped multi-sort priority badges keyed by one-based rank.
    private final Map<Integer, TextLayoutResult> sortBadgeCache = new HashMap<>();
    /// Consecutive presses on a column divider for double-click auto-fit.
    private final ClickSequenceTracker gripClicks = new ClickSequenceTracker(Duration.ofMillis(400), 4f, 12f);

    /// Pointer tracking a header divider or drag-reorder gesture.
    private int pointer = -1;
    /// Original column index currently being pressed in the header.
    private int pressed = -1;
    /// Whether this header press started in a resize grip.
    private boolean sizing;
    /// Whether this header press has crossed the drag-reorder threshold.
    private boolean reordering;
    /// Target insertion index within the dragged column's pin zone.
    private int reorderTargetIndex = -1;
    /// Current drag ghost X coordinate in table-local coordinates.
    private float reorderPointerX;
    /// Pointer X coordinate at header press.
    private float startX;
    /// Column width captured at resize grab.
    private float startWidth;
    /// Dynamic hover cursor shape when resting on resize handles.
    private CursorShape hoverCursor = CursorShape.DEFAULT;

    /// Creates header chrome and interaction state for {@code table}.
    TableHeaderSection(VirtualTableWidget<T> table, TableColumnLayout<T> layout) {
        this.table = table;
        this.layout = layout;
    }

    /// Returns the reactive sort specification signal.
    Signal<@Unmodifiable List<SortSpec>> sortsSignal() { return sorts; }
    /// Returns the active multi-column sort specifications in priority order.
    @Unmodifiable List<SortSpec> sortSpecs() { return sorts.peek(); }
    /// Returns the primary sort specification, or {@link SortDirection#NONE} when unsorted.
    SortSpec sortSpec() {
        var list = sorts.peek();
        return list.isEmpty() ? new SortSpec(layout.column(0).id(), SortDirection.NONE) : list.getFirst();
    }
    /// Returns the current resize hover cursor shape.
    CursorShape hoverCursor() { return hoverCursor; }
    /// Whether a column header drag-reorder is currently active.
    boolean isReordering() { return reordering; }
    /// Whether {@code pointerId} is currently captured by a header gesture.
    boolean isDraggingPointer(int pointerId) { return pressed >= 0 && pointer == pointerId; }
    /// Whether any header press is currently active.
    boolean hasPressed() { return pressed >= 0; }

    /// Replaces the active sort with a single specification or clears sorting.
    void sortBy(SortSpec spec) {
        Objects.requireNonNull(spec);
        sortBy(spec.direction() == SortDirection.NONE ? List.of() : List.of(spec));
    }

    /// Replaces the active multi-column sort list, deduplicating IDs and dropping {@code NONE}.
    void sortBy(List<SortSpec> specs) {
        Objects.requireNonNull(specs);
        var seen = new HashSet<String>();
        var next = new ArrayList<SortSpec>(specs.size());
        for (var spec : specs) {
            Objects.requireNonNull(spec);
            if (spec.direction() == SortDirection.NONE) continue;
            if (layout.column(layout.index(spec.columnId())).comparator() == null) {
                throw new IllegalArgumentException("Unsortable column: " + spec.columnId());
            }
            if (seen.add(spec.columnId())) next.add(spec);
        }
        sorts.set(List.copyOf(next));
    }

    /// Cycles ordering for a sortable column; {@code additive} preserves other sort columns.
    void cycle(int colIdx, boolean additive) {
        var column = layout.column(colIdx);
        if (column.comparator() == null) return;
        var currentList = sorts.peek();
        if (!additive) {
            @Nullable SortDirection current = null;
            if (currentList.size() == 1 && currentList.getFirst().columnId().equals(column.id())) {
                current = currentList.getFirst().direction();
            }
            var next = switch (current == null ? SortDirection.NONE : current) {
                case NONE -> SortDirection.ASCENDING;
                case ASCENDING -> SortDirection.DESCENDING;
                case DESCENDING -> SortDirection.NONE;
            };
            sortBy(new SortSpec(column.id(), next));
            return;
        }
        var nextList = new ArrayList<SortSpec>(currentList);
        int found = -1;
        for (int s = 0; s < nextList.size(); s++) {
            if (nextList.get(s).columnId().equals(column.id())) {
                found = s;
                break;
            }
        }
        if (found < 0) nextList.add(new SortSpec(column.id(), SortDirection.ASCENDING));
        else if (nextList.get(found).direction() == SortDirection.ASCENDING) {
            nextList.set(found, new SortSpec(column.id(), SortDirection.DESCENDING));
        } else nextList.remove(found);
        sortBy(nextList);
    }

    /// Builds a header cell slot whose clicks and drags are intercepted centrally by the table.
    VirtualTableWidget.Slot createHeaderSlot(int colIdx) {
        var column = layout.column(colIdx);
        var caption = ActionButtonWidget.of(column.title(), () -> cycle(colIdx, false))
                .controlStyle(ControlStyle.QUIET).variant(ControlVariant.PRIMARY);
        caption.focusable(false);
        caption.touchSlopEnabled(false);
        float rightPad = column.comparator() == null ? 0f : 22f;
        var box = BoxWidget.create().child(rightPad > 0
                ? org.glavo.oruto.core.widgets.RowWidget.create().crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        FlexLayoutData.grow(1).applyTo(caption), BoxWidget.create().size(rightPad, 1))
                : caption)
                .style(s -> s.paddingInline(rightPad > 0 ? 4f : 0f)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(table.environment()).palette().surfaceSubtle())));
        var slot = new VirtualTableWidget.Slot(SemanticRole.COLUMN_HEADER, box, false, layout.pinAt(colIdx) != ColumnPin.NONE);
        slot.semanticName(column.title());
        return slot;
    }

    /// Updates resize cursor when resting on header dividers without an active drag.
    void updateHoverCursor(PointerEvent e, float vx, float vy, float height, float viewportWidth, double x) {
        if (e.action() == PointerAction.MOVE && pressed < 0) {
            CursorShape nextCursor = CursorShape.DEFAULT;
            if (vy >= 0f && vy < height) {
                int hoverCol = layout.columnAtViewportX(vx, viewportWidth, x);
                if (hoverCol >= 0 && layout.column(hoverCol).resizable()) {
                    float right = layout.columnRightViewportX(hoverCol, viewportWidth, x);
                    if (right >= 0f && right - vx >= 0f && right - vx <= RESIZE_GRIP_DP) {
                        nextCursor = CursorShape.RESIZE_EW;
                    }
                }
            }
            hoverCursor = nextCursor;
        } else if (e.action() == PointerAction.LEAVE) {
            hoverCursor = CursorShape.DEFAULT;
        }
    }

    /// Cancels an active header drag or resize gesture matching {@code pointerId}.
    void cancelIfPointer(int pointerId, Runnable repaint) {
        if (pressed >= 0 && pointer == pointerId) {
            pressed = -1;
            reordering = false;
            reorderTargetIndex = -1;
            repaint.run();
        }
    }

    /// Cancels an active reorder drag in response to Escape.
    void cancelReorder() {
        reordering = false;
        pressed = -1;
        reorderTargetIndex = -1;
        table.runtime().inputDispatcher().releasePointerCapture(pointer);
        table.markDirty(DirtyDomain.PAINT);
    }

    /// Handles a pointer press inside the header row, supporting double-click auto-fit, resize, and reorder.
    void handleDown(int colIdx, PointerEvent e, float logicalX, float vx, float viewportWidth, double x,
                    RoutedEventContext<PointerEvent> cx, Runnable autoFit) {
        if (pressed != -1) return;
        float right = layout.columnRightViewportX(colIdx, viewportWidth, x);
        boolean onGrip = layout.column(colIdx).resizable() && right >= 0f && right - vx <= RESIZE_GRIP_DP;
        if (onGrip && gripClicks.record(colIdx, e) == 2) {
            gripClicks.reset();
            autoFit.run();
            cx.preventDefault();
            return;
        }
        if (!onGrip) gripClicks.reset();
        pressed = colIdx;
        pointer = e.pointerId();
        startX = logicalX;
        startWidth = layout.widthAt(colIdx);
        sizing = onGrip;
        reordering = false;
        reorderTargetIndex = -1;
        reorderPointerX = vx;
        cx.preventDefault();
        table.runtime().focusManager().requestFocus(new FocusTarget(table), false);
        table.runtime().inputDispatcher().setPointerCapture(pointer, table, null, PointerCaptureMode.EXCLUSIVE);
    }

    /// Handles pointer movement during an active header resize or reorder drag.
    void handleMove(int pointerId, float logicalX, float vx, float viewportWidth, double x,
                    Runnable onLayoutChanged) {
        if (pressed < 0 || pointerId != pointer) return;
        if (sizing) {
            layout.resizeColumn(layout.column(pressed).id(), startWidth + (logicalX - startX), onLayoutChanged);
        } else if (layout.column(pressed).reorderable()) {
            if (!reordering && Math.abs(logicalX - startX) >= HEADER_DRAG_THRESHOLD_DP) {
                reordering = true;
            }
            if (reordering) {
                reorderPointerX = vx;
                reorderTargetIndex = layout.reorderTargetForX(layout.pinAt(pressed), vx, viewportWidth, x);
                table.markDirty(DirtyDomain.PAINT);
            }
        }
    }

    /// Completes an active header resize, reorder drop, or sort click on pointer release.
    void handleUp(PointerEvent e, float vx, float vy, float height, float viewportWidth, double x,
                  Runnable onLayoutChanged) {
        if (pressed < 0 || e.pointerId() != pointer) return;
        int i = pressed;
        boolean wasSizing = sizing;
        boolean wasReordering = reordering;
        int dropTarget = reorderTargetIndex;
        pressed = -1;
        sizing = false;
        reordering = false;
        reorderTargetIndex = -1;
        if (wasReordering && dropTarget >= 0) {
            int mapped = layout.visibleToZoneIndex(layout.pinAt(i), dropTarget);
            layout.reorderColumn(layout.column(i).id(), mapped, onLayoutChanged);
            table.markDirty(DirtyDomain.PAINT);
        } else if (!wasSizing && vy >= 0f && vy < height && layout.columnAtViewportX(vx, viewportWidth, x) == i) {
            cycle(i, (e.modifiersMask() & KeyEvent.SHIFT) != 0);
        }
    }

    /// Clears transient header interaction state on unmount.
    void resetOnUnmount() {
        gripClicks.reset();
        pressed = -1;
        reordering = false;
        reorderTargetIndex = -1;
        hoverCursor = CursorShape.DEFAULT;
    }

    /// Paints header background fill, dividers, sort indicators, pinned shadows, reorder ghost, and header rule.
    void paintOverlay(Canvas canvas, Rect bounds, float height, int first, int limit, double x,
                      double visualX, double maxScrollX, ThemePalette palette,
                      Supplier<@Nullable FontFallbackChain> fontSupplier) {
        var activeSorts = sorts.peek();
        float rightStart = Math.max(layout.leftWidth, bounds.width() - layout.rightWidth);
        float centerEnd = layout.leftWidth + (float) (layout.centerWidth - visualX);
        if (centerEnd < rightStart) {
            canvas.fillRect(new Rect(Math.max(layout.leftWidth, centerEnd), 0,
                    rightStart - Math.max(layout.leftWidth, centerEnd), height), Brush.solid(palette.surfaceSubtle()));
        }
        for (int k = first; k < limit; k++) {
            int col = layout.centerCols[k];
            float right = layout.leftWidth + (float) (layout.centerEdges[k + 1] - visualX);
            if (right <= layout.leftWidth || right > rightStart + 1f) continue;
            paintHeaderChrome(canvas, col, right, height, activeSorts, palette, fontSupplier);
        }
        for (int k = 0; k < layout.leftCols.length; k++) {
            paintHeaderChrome(canvas, layout.leftCols[k], (float) layout.leftEdges[k + 1], height,
                    activeSorts, palette, fontSupplier);
        }
        for (int k = 0; k < layout.rightCols.length; k++) {
            paintHeaderChrome(canvas, layout.rightCols[k], rightStart + (float) layout.rightEdges[k + 1], height,
                    activeSorts, palette, fontSupplier);
        }
        if (layout.leftCols.length > 0 && x > 0.5d) {
            canvas.fillRect(new Rect(layout.leftWidth - 0.5f, 0, 1f, bounds.height()), Brush.solid(palette.border()));
            var grad = Gradient.linear(layout.leftWidth, 0, layout.leftWidth + PIN_SHADOW_WIDTH, 0,
                    Color.argb8(0x20000000), Color.TRANSPARENT);
            canvas.fillRect(new Rect(layout.leftWidth, 0, PIN_SHADOW_WIDTH, bounds.height()), grad);
        }
        if (layout.rightCols.length > 0 && x < maxScrollX - 0.5d) {
            canvas.fillRect(new Rect(rightStart - 0.5f, 0, 1f, bounds.height()), Brush.solid(palette.border()));
            var grad = Gradient.linear(rightStart - PIN_SHADOW_WIDTH, 0, rightStart, 0,
                    Color.TRANSPARENT, Color.argb8(0x20000000));
            canvas.fillRect(new Rect(rightStart - PIN_SHADOW_WIDTH, 0, PIN_SHADOW_WIDTH, bounds.height()), grad);
        }
        if (reordering && pressed >= 0 && reorderTargetIndex >= 0) {
            float ghostW = Math.min(180f, layout.widthAt(pressed));
            var ghost = RoundedRect.of(reorderPointerX - ghostW * 0.5f, 1f, ghostW, height - 2f, 4f);
            canvas.fillRoundedRect(ghost, Brush.solid(palette.selectionFill()));
            canvas.strokeRoundedRect(ghost, 1f, Brush.solid(palette.accent()));
            int[] zoneCols = layout.zoneColumns(layout.pinAt(pressed));
            int fromVis = -1;
            for (int k = 0; k < zoneCols.length; k++) {
                if (zoneCols[k] == pressed) {
                    fromVis = k;
                    break;
                }
            }
            int insertIdx = reorderTargetIndex + (fromVis >= 0 && reorderTargetIndex > fromVis ? 1 : 0);
            float barX = layout.reorderInsertionViewportX(layout.pinAt(pressed), insertIdx, bounds.width(), x);
            canvas.fillRect(new Rect(barX - 1f, 0f, 2f, bounds.height()), Brush.solid(palette.accent()));
        }
        canvas.fillRect(new Rect(0, height - 1, bounds.width(), 1), Brush.solid(palette.borderSubtle()));
    }

    /// Draws the resize divider, sort chevron, and optional multi-sort priority badge for one header cell.
    private void paintHeaderChrome(Canvas canvas, int col, float right, float height,
                                   @Unmodifiable List<SortSpec> activeSorts, ThemePalette palette,
                                   Supplier<@Nullable FontFallbackChain> fontSupplier) {
        var column = layout.column(col);
        if (column.resizable()) {
            canvas.fillRect(new Rect(right - 2, height * .2f, 1, height * .6f), Brush.solid(palette.border()));
        }
        int sortRank = -1;
        @Nullable SortDirection dir = null;
        for (int s = 0; s < activeSorts.size(); s++) {
            if (activeSorts.get(s).columnId().equals(column.id())) {
                sortRank = s;
                dir = activeSorts.get(s).direction();
                break;
            }
        }
        if (dir == null || dir == SortDirection.NONE) return;
        float side = Math.min(12, Math.min(height, layout.widthAt(col) - 5));
        if (side <= 0) return;
        var icon = dir == SortDirection.ASCENDING ? StandardIcon.CHEVRON_UP : StandardIcon.CHEVRON_DOWN;
        float iconX = right - 5 - side;
        VectorIcons.paint(canvas, icon, new Rect(iconX, (height - side) / 2, side, side), palette.accent(), 1.5f);
        if (activeSorts.size() > 1) {
            @Nullable FontFallbackChain chain = fontSupplier.get();
            if (chain != null) {
                if (!chain.equals(sortBadgeChain)) {
                    sortBadgeChain = chain;
                    sortBadgeCache.clear();
                }
                int rank = sortRank + 1;
                var num = sortBadgeCache.computeIfAbsent(rank, r -> {
                    var style = TextStyle.builder(chain, 9.5f).build();
                    var limits = new TextLayoutConstraints(20f, WritingMode.HORIZONTAL_TB,
                            TextDirection.AUTO, TextAlign.START, 1L, 1);
                    return table.runtime().textLayoutEngine().layout(TextParagraph.of(Integer.toString(r), style), limits);
                });
                float nx = iconX - num.extent().width() - 1f;
                float ny = (height - num.extent().height()) * 0.5f;
                var brush = Brush.solid(palette.accent());
                for (var span : num.positionedGlyphRuns()) {
                    canvas.drawGlyphRun(span.glyphRun(), nx, ny, brush);
                }
            }
        }
    }
}
