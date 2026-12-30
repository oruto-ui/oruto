package org.glavo.oruto.widgets.collection;

import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutGeometry;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.text.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Manages column definitions, widths, pin zones, visibility, display order,
/// three-zone prefix geometry, placement, and auto-fit measurement for {@link VirtualTableWidget}.
@NotNullByDefault
final class TableColumnLayout<T> {
    /// Immutable source column definitions.
    private final @Unmodifiable List<TableColumn<T>> columns;
    /// Column identifiers mapped to original indices in {@link #columns}.
    private final Map<String, Integer> positions = new HashMap<>();
    /// Runtime column widths indexed by original column position.
    final float[] widths;
    /// Runtime column pin zones indexed by original column position.
    private final ColumnPin[] pins;
    /// Runtime column visibility flags indexed by original column position.
    private final boolean[] visible;
    /// Mutable relative display order of all column indices.
    private final List<Integer> displayOrder;
    /// Visible columns pinned to the left edge.
    int[] leftCols = new int[0];
    /// Prefix edges for {@link #leftCols}.
    double[] leftEdges = {0d};
    /// Total width of {@link #leftCols}.
    float leftWidth;
    /// Visible columns scrolling horizontally in the center zone.
    int[] centerCols = new int[0];
    /// Prefix edges for {@link #centerCols}.
    double[] centerEdges = {0d};
    /// Total width of {@link #centerCols}.
    float centerWidth;
    /// Visible columns pinned to the right edge.
    int[] rightCols = new int[0];
    /// Prefix edges for {@link #rightCols}.
    double[] rightEdges = {0d};
    /// Total width of {@link #rightCols}.
    float rightWidth;
    /// Optional listener notified when column display order changes.
    private @Nullable Consumer<@Unmodifiable List<String>> orderChangeListener;
    /// Optional listener notified when a column width changes.
    private @Nullable BiConsumer<String, Float> widthChangeListener;

    /// Validates unique column IDs and initializes runtime column partitions.
    TableColumnLayout(List<TableColumn<T>> columns) {
        this.columns = List.copyOf(columns);
        int count = this.columns.size();
        widths = new float[count];
        pins = new ColumnPin[count];
        visible = new boolean[count];
        displayOrder = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            var column = this.columns.get(i);
            if (positions.put(column.id(), i) != null) throw new IllegalArgumentException("Duplicate column");
            widths[i] = column.width();
            pins[i] = column.pin();
            visible[i] = column.visible();
            displayOrder.add(i);
        }
        rebuildZones();
    }

    /// Returns the immutable source column list.
    @Unmodifiable List<TableColumn<T>> columns() { return columns; }
    /// Returns the column definition at original index {@code i}.
    TableColumn<T> column(int i) { return columns.get(i); }
    /// Finds the original index of {@code id} or throws if unknown.
    int index(String id) {
        @Nullable Integer i = positions.get(id);
        if (i == null) throw new IllegalArgumentException("Unknown column: " + id);
        return i;
    }
    /// Looks up the original index of {@code id}, returning {@code null} if unknown.
    @Nullable Integer findIndex(String id) { return positions.get(id); }
    /// Returns the current width of column index {@code i}.
    float widthAt(int i) { return widths[i]; }
    /// Returns the current pin zone of column index {@code i}.
    ColumnPin pinAt(int i) { return pins[i]; }
    /// Returns whether column index {@code i} is currently visible.
    boolean isVisibleAt(int i) { return visible[i]; }
    /// Returns the current width in logical pixels.
    float columnWidth(String id) { return widths[index(id)]; }
    /// Returns whether the specified column is currently visible.
    boolean isColumnVisible(String id) { return visible[index(id)]; }
    /// Returns the current horizontal pin zone for the specified column.
    ColumnPin columnPin(String id) { return pins[index(id)]; }

    /// Registers a listener notified when column display order changes.
    void onOrderChange(@Nullable Consumer<@Unmodifiable List<String>> listener) { orderChangeListener = listener; }
    /// Registers a listener notified when any column width changes.
    void onWidthChange(@Nullable BiConsumer<String, Float> listener) { widthChangeListener = listener; }

    /// Resizes a mutable column within configured limits.
    void resizeColumn(String id, float width, Runnable onChanged) {
        if (!Float.isFinite(width)) throw new IllegalArgumentException("Nonfinite width");
        int i = index(id);
        var column = columns.get(i);
        if (!column.resizable()) return;
        float clamped = Math.clamp(width, column.minWidth(), column.maxWidth());
        if (widths[i] == clamped) return;
        widths[i] = clamped;
        rebuildZones();
        onChanged.run();
        if (widthChangeListener != null) widthChangeListener.accept(id, clamped);
    }

    /// Shows or hides a column at runtime.
    void setColumnVisible(String id, boolean nextVisible, Runnable onHide, Runnable onChanged) {
        int i = index(id);
        if (visible[i] == nextVisible) return;
        if (!nextVisible) onHide.run();
        visible[i] = nextVisible;
        rebuildZones();
        onChanged.run();
    }

    /// Returns the immutable set of currently hidden column identifiers.
    @Unmodifiable Set<String> hiddenColumns() {
        var hidden = new LinkedHashSet<String>();
        for (int i = 0; i < columns.size(); i++) {
            if (!visible[i]) hidden.add(columns.get(i).id());
        }
        return Set.copyOf(hidden);
    }

    /// Changes a column's horizontal pin zone at runtime.
    void pinColumn(String id, ColumnPin pin, Runnable onChanged) {
        Objects.requireNonNull(pin);
        int i = index(id);
        if (pins[i] == pin) return;
        pins[i] = pin;
        rebuildZones();
        onChanged.run();
    }

    /// Moves a column to {@code targetIndexInZone} (clamped) within its current pin zone.
    void reorderColumn(String columnId, int targetIndexInZone, Runnable onChanged) {
        int col = index(columnId);
        ColumnPin zone = pins[col];
        var zoneIndices = new ArrayList<Integer>();
        for (int idx : displayOrder) {
            if (pins[idx] == zone) zoneIndices.add(idx);
        }
        int from = zoneIndices.indexOf(col);
        if (from < 0) return;
        int to = Math.clamp(targetIndexInZone, 0, zoneIndices.size() - 1);
        if (from == to) return;
        zoneIndices.remove(from);
        zoneIndices.add(to, col);
        int cursor = 0;
        for (int i = 0; i < displayOrder.size(); i++) {
            if (pins[displayOrder.get(i)] == zone) {
                displayOrder.set(i, zoneIndices.get(cursor++));
            }
        }
        rebuildZones();
        onChanged.run();
        if (orderChangeListener != null) orderChangeListener.accept(columnOrder());
    }

    /// Returns all column identifiers grouped by pin zone in current display order.
    @Unmodifiable List<String> columnOrder() {
        var result = new ArrayList<String>(columns.size());
        for (ColumnPin zone : new ColumnPin[]{ColumnPin.LEFT, ColumnPin.NONE, ColumnPin.RIGHT}) {
            for (int idx : displayOrder) {
                if (pins[idx] == zone) result.add(columns.get(idx).id());
            }
        }
        return List.copyOf(result);
    }

    /// Measures header text and realized visible cells in {@code id} and resizes within bounds.
    void autoFitColumn(String id, Collection<Map<Integer, VirtualTableWidget.Slot>> realizedRows,
                       @Nullable FontFallbackChain chain, Supplier<TextLayoutEngine> engineSupplier,
                       Runnable onChanged) {
        int col = index(id);
        var column = columns.get(col);
        if (!column.resizable()) return;
        float needed = measureHeaderWidth(column, chain, engineSupplier) + 28f;
        for (var rowCells : realizedRows) {
            @Nullable VirtualTableWidget.Slot slot = rowCells.get(col);
            if (slot == null) continue;
            float cellW = measureSubtreeWidth(slot) + 24f;
            if (cellW > needed) needed = cellW;
        }
        resizeColumn(id, Math.clamp(needed, column.minWidth(), column.maxWidth()), onChanged);
    }

    /// Estimates header label width using the active font chain when available.
    private static <T> float measureHeaderWidth(TableColumn<T> column, @Nullable FontFallbackChain chain,
                                                Supplier<TextLayoutEngine> engineSupplier) {
        float extra = column.comparator() == null ? 0f : 22f;
        if (chain == null) return column.title().length() * 8f + extra;
        var style = TextStyle.builder(chain, 12.5f).build();
        var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB,
                TextDirection.AUTO, TextAlign.START, 1L, 1);
        return engineSupplier.get().layout(TextParagraph.of(column.title(), style), limits).extent().width() + extra;
    }

    /// Computes preferred single-line content width inside a realized cell slot without relayout.
    private static float measureSubtreeWidth(Widget widget) {
        if (widget instanceof TextWidget text && text.lastLayoutResult() != null) {
            return text.lastLayoutResult().extent().width();
        }
        float maxChild = 0f;
        var children = widget.children();
        for (int i = 0; i < children.size(); i++) {
            float w = measureSubtreeWidth(children.get(i));
            if (w > maxChild) maxChild = w;
        }
        if (maxChild > 0f) return maxChild;
        @Nullable LayoutGeometry g = widget.layoutGeometry();
        return g == null ? 0f : g.snappedLogicalBounds().width();
    }

    /// Rebuilds the three horizontal partition arrays and prefix sums after any column layout change.
    private void rebuildZones() {
        var left = new ArrayList<Integer>();
        var center = new ArrayList<Integer>();
        var right = new ArrayList<Integer>();
        for (int idx : displayOrder) {
            if (!visible[idx]) continue;
            switch (pins[idx]) {
                case LEFT -> left.add(idx);
                case NONE -> center.add(idx);
                case RIGHT -> right.add(idx);
            }
        }
        leftCols = toArray(left);
        leftEdges = buildEdges(leftCols);
        leftWidth = (float) leftEdges[leftCols.length];
        centerCols = toArray(center);
        centerEdges = buildEdges(centerCols);
        centerWidth = (float) centerEdges[centerCols.length];
        rightCols = toArray(right);
        rightEdges = buildEdges(rightCols);
        rightWidth = (float) rightEdges[rightCols.length];
    }

    /// Converts an integer list into a primitive array.
    private static int[] toArray(List<Integer> list) {
        var out = new int[list.size()];
        for (int i = 0; i < list.size(); i++) out[i] = list.get(i);
        return out;
    }

    /// Builds prefix-sum column boundaries for a single zone.
    private double[] buildEdges(int[] cols) {
        var result = new double[cols.length + 1];
        for (int i = 0; i < cols.length; i++) result[i + 1] = result[i] + widths[cols[i]];
        return result;
    }

    /// Binary search inside a sorted zone edge array.
    static int at(double[] edges, double px) {
        int i = Arrays.binarySearch(edges, px);
        return i < 0 ? -i - 2 : i;
    }

    /// First intersecting index inside {@link #centerCols} for horizontal offset {@code x}.
    int visibleCenterStart(double x) {
        return centerCols.length == 0 ? 0 : at(centerEdges, x);
    }

    /// Exclusive upper bound inside {@link #centerCols} for the visible center viewport.
    int visibleCenterLimit(double x, float centerViewportWidth, int first) {
        return centerViewportWidth <= 0 || centerCols.length == 0 ? first
                : Math.min(centerCols.length, at(centerEdges, Math.nextDown(x + centerViewportWidth)) + 1);
    }

    /// Returns the viewport-local left edge of original leaf column {@code colIdx}.
    float leafViewportLeft(int colIdx, float viewportWidth, double scrollX) {
        for (int k = 0; k < leftCols.length; k++) {
            if (leftCols[k] == colIdx) return (float) leftEdges[k];
        }
        float rightStart = Math.max(leftWidth, viewportWidth - rightWidth);
        for (int k = 0; k < rightCols.length; k++) {
            if (rightCols[k] == colIdx) return rightStart + (float) rightEdges[k];
        }
        for (int k = 0; k < centerCols.length; k++) {
            if (centerCols[k] == colIdx) return leftWidth + (float) (centerEdges[k] - scrollX);
        }
        return Float.NaN;
    }

    /// Places visible slots for both header and data rows using identical three-zone coordinates.
    void placeZonedColumns(LayoutContext cx, Map<Integer, VirtualTableWidget.Slot> slots,
                           int first, int limit, float viewportWidth, float height, double visualX) {
        float rightStart = Math.max(leftWidth, viewportWidth - rightWidth);
        for (int k = first; k < limit; k++) {
            int col = centerCols[k];
            @Nullable var slot = slots.get(col);
            if (slot == null) continue;
            cx.layout(slot, BoxConstraints.tightFor(widths[col], height), false);
            cx.place(slot, leftWidth + (float) (centerEdges[k] - visualX), 0);
        }
        for (int k = 0; k < leftCols.length; k++) {
            int col = leftCols[k];
            @Nullable var slot = slots.get(col);
            if (slot == null) continue;
            cx.layout(slot, BoxConstraints.tightFor(widths[col], height), false);
            cx.place(slot, (float) leftEdges[k], 0);
        }
        for (int k = 0; k < rightCols.length; k++) {
            int col = rightCols[k];
            @Nullable var slot = slots.get(col);
            if (slot == null) continue;
            cx.layout(slot, BoxConstraints.tightFor(widths[col], height), false);
            cx.place(slot, rightStart + (float) rightEdges[k], 0);
        }
    }

    /// Resolves the visible column index at table-local viewport X, prioritizing pinned zones.
    int columnAtViewportX(float vx, float viewportWidth, double x) {
        if (leftCols.length > 0 && vx >= 0f && vx < leftWidth) {
            int k = at(leftEdges, vx);
            return k >= 0 && k < leftCols.length ? leftCols[k] : -1;
        }
        float rightStart = Math.max(leftWidth, viewportWidth - rightWidth);
        if (rightCols.length > 0 && vx >= rightStart && vx < rightStart + rightWidth) {
            int k = at(rightEdges, vx - rightStart);
            return k >= 0 && k < rightCols.length ? rightCols[k] : -1;
        }
        if (centerCols.length > 0 && vx >= leftWidth && vx < rightStart) {
            double px = x + (vx - leftWidth);
            if (px >= 0d && px < centerWidth) {
                int k = at(centerEdges, px);
                return k >= 0 && k < centerCols.length ? centerCols[k] : -1;
            }
        }
        return -1;
    }

    /// Returns the rendered trailing edge X coordinate in viewport space for a visible column.
    float columnRightViewportX(int col, float viewportWidth, double x) {
        switch (pins[col]) {
            case LEFT -> {
                for (int k = 0; k < leftCols.length; k++) {
                    if (leftCols[k] == col) return (float) leftEdges[k + 1];
                }
            }
            case RIGHT -> {
                float rightStart = Math.max(leftWidth, viewportWidth - rightWidth);
                for (int k = 0; k < rightCols.length; k++) {
                    if (rightCols[k] == col) return rightStart + (float) rightEdges[k + 1];
                }
            }
            case NONE -> {
                for (int k = 0; k < centerCols.length; k++) {
                    if (centerCols[k] == col) return leftWidth + (float) (centerEdges[k + 1] - x);
                }
            }
        }
        return -1f;
    }

    /// Returns the zone-relative insertion boundary X for the dragged column header indicator.
    float reorderInsertionViewportX(ColumnPin zone, int targetIndex, float viewportWidth, double x) {
        return switch (zone) {
            case LEFT -> (float) leftEdges[Math.clamp(targetIndex, 0, leftCols.length)];
            case RIGHT -> Math.max(leftWidth, viewportWidth - rightWidth)
                    + (float) rightEdges[Math.clamp(targetIndex, 0, rightCols.length)];
            case NONE -> leftWidth + (float) (centerEdges[Math.clamp(targetIndex, 0, centerCols.length)] - x);
        };
    }

    /// Computes the target slot index within the dragged column's pin zone from pointer X.
    int reorderTargetForX(ColumnPin zone, float vx, float viewportWidth, double x) {
        return switch (zone) {
            case LEFT -> nearestBoundary(leftEdges, vx);
            case RIGHT -> nearestBoundary(rightEdges, vx - Math.max(leftWidth, viewportWidth - rightWidth));
            case NONE -> nearestBoundary(centerEdges, x + (vx - leftWidth));
        };
    }

    /// Returns the column slot index whose midpoint is closest to {@code pos}.
    private static int nearestBoundary(double[] edges, double pos) {
        int count = edges.length - 1;
        if (count <= 0) return 0;
        for (int i = 0; i < count; i++) {
            if (pos < (edges[i] + edges[i + 1]) * 0.5d) return i;
        }
        return count - 1;
    }

    /// Maps a visible column slot index within {@code zone} to its position among all columns in that zone.
    int visibleToZoneIndex(ColumnPin zone, int visibleIndex) {
        int[] visibleCols = zoneColumns(zone);
        if (visibleCols.length == 0) return 0;
        int targetCol = visibleCols[Math.clamp(visibleIndex, 0, visibleCols.length - 1)];
        int zonePos = 0;
        for (int idx : displayOrder) {
            if (pins[idx] != zone) continue;
            if (idx == targetCol) return zonePos;
            zonePos++;
        }
        return zonePos;
    }

    /// Returns the visible column array belonging to {@code zone}.
    int[] zoneColumns(ColumnPin zone) {
        return switch (zone) {
            case LEFT -> leftCols;
            case NONE -> centerCols;
            case RIGHT -> rightCols;
        };
    }

    /// Returns visible editable columns in visual reading order ({@code LEFT}, {@code NONE}, {@code RIGHT}).
    List<Integer> editableColumnsInOrder() {
        var out = new ArrayList<Integer>();
        for (int idx : leftCols) if (columns.get(idx).editor() != null) out.add(idx);
        for (int idx : centerCols) if (columns.get(idx).editor() != null) out.add(idx);
        for (int idx : rightCols) if (columns.get(idx).editor() != null) out.add(idx);
        return out;
    }

    /// Computes the horizontal scroll offset required to keep an unpinned column visible.
    double scrollXIntoView(int colIdx, double x, float centerViewportWidth) {
        if (pins[colIdx] != ColumnPin.NONE || centerViewportWidth <= 0) return x;
        for (int k = 0; k < centerCols.length; k++) {
            if (centerCols[k] == colIdx) {
                double left = centerEdges[k];
                double right = centerEdges[k + 1];
                if (left < x) return left;
                if (right > x + centerViewportWidth) return right - centerViewportWidth;
                break;
            }
        }
        return x;
    }
}
