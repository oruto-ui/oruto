package org.glavo.oruto.core.widgets;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Non-virtualized rich document table implementing HTML/CSS {@code table-layout: auto} and {@code fixed}.
///
/// Supports {@code columnSpan}, {@code rowSpan}, collapsed single-hairline borders (zero double-thick
/// interior lines), header and zebra row fills, per-cell alignment, RTL column mirroring, and exact
/// single-pass measurement via {@link LayoutContext#intrinsic} prior to calling {@link LayoutContext#layout}
/// strictly once per cell widget.
@NotNullByDefault
public final class FlowTableWidget extends ContainerWidget implements UnderlayPainter {
    /// Placed cell entry linking immutable metadata to its materialized widget.
    @NotNullByDefault
    private record Entry(
            int row,
            int col,
            int colSpan,
            int rowSpan,
            FlowTableCell cell,
            FlowTableRow rowMeta,
            Widget widget
    ) {}

    /// Cached render geometry produced by the most recent {@link #measure}.
    @NotNullByDefault
    private record PaintGrid(
            int rowCount,
            int colCount,
            float[] colX,
            float[] colW,
            float[] rowY,
            float[] rowH,
            Rect[] cellRects,
            boolean reverse
    ) {}

    /// Column-width allocation strategy.
    private TableLayoutMode layoutMode = TableLayoutMode.AUTO;
    /// Whether available finite width expands columns past {@code maxContent}.
    private boolean stretchToWidth = true;
    /// Collapsed border stroke width in logical units.
    private float borderWidth = 1f;
    /// Border stroke color.
    private Color borderColor = Color.srgb(0.82f, 0.84f, 0.88f);
    /// Optional fill brush applied to header rows/cells.
    private @Nullable Brush headerBackground;
    /// Optional alternating fill brush applied to odd body rows.
    private @Nullable Brush stripeBackground;
    /// Default horizontal cell padding in logical units.
    private float cellPaddingInline = 10f;
    /// Default vertical cell padding in logical units.
    private float cellPaddingBlock = 6f;
    /// Optional explicit weights used in {@link TableLayoutMode#FIXED}.
    private @Unmodifiable List<Float> columnWeights = List.of();
    /// Immutable row definitions.
    private @Unmodifiable List<FlowTableRow> tableRows = List.of();
    /// Flattened placed cell entries synchronized with {@link #children()}.
    private List<Entry> entries = List.of();
    /// Resolved row and column counts.
    private int rowCount;
    private int colCount;
    /// Geometry cached for {@link #paintUnderlay}.
    private @Nullable PaintGrid paintGrid;

    /// Creates an empty document table.
    public FlowTableWidget() {}

    /// Creates an empty document table.
    public static FlowTableWidget create() {
        return new FlowTableWidget();
    }

    /// Creates a document table populated with {@code rows}.
    public static FlowTableWidget of(FlowTableRow... rows) {
        return new FlowTableWidget().rows(rows);
    }

    /// Creates a document table populated with {@code rows}.
    public static FlowTableWidget of(List<FlowTableRow> rows) {
        return new FlowTableWidget().rows(rows);
    }

    /// Selects {@link TableLayoutMode#AUTO} or {@link TableLayoutMode#FIXED}.
    public FlowTableWidget layoutMode(TableLayoutMode mode) {
        checkMutation();
        layoutMode = Objects.requireNonNull(mode, "mode");
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Controls whether the table stretches to fill finite available width.
    public FlowTableWidget stretchToWidth(boolean enabled) {
        checkMutation();
        stretchToWidth = enabled;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the collapsed hairline border width ({@code 0} disables borders).
    public FlowTableWidget borderWidth(float width) {
        checkMutation();
        borderWidth = AdaptiveLayout.extent(width);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the collapsed border color.
    public FlowTableWidget borderColor(Color color) {
        checkMutation();
        borderColor = Objects.requireNonNull(color, "color");
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets an optional default background brush for header rows and header cells.
    public FlowTableWidget headerBackground(@Nullable Brush brush) {
        checkMutation();
        headerBackground = brush;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets an optional alternating background brush for odd body rows.
    public FlowTableWidget stripeBackground(@Nullable Brush brush) {
        checkMutation();
        stripeBackground = brush;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets default inline and block padding inherited by cells without explicit overrides.
    public FlowTableWidget cellPadding(float inline, float block) {
        checkMutation();
        cellPaddingInline = AdaptiveLayout.extent(inline);
        cellPaddingBlock = AdaptiveLayout.extent(block);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets optional relative column weights for {@link TableLayoutMode#FIXED}.
    public FlowTableWidget columnWeights(float... weights) {
        checkMutation();
        var list = new ArrayList<Float>(weights.length);
        for (float w : weights) {
            list.add(AdaptiveLayout.positive(w));
        }
        columnWeights = List.copyOf(list);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets optional relative column weights for {@link TableLayoutMode#FIXED}.
    public FlowTableWidget columnWeights(List<Float> weights) {
        checkMutation();
        var list = new ArrayList<Float>(weights.size());
        for (float w : weights) {
            list.add(AdaptiveLayout.positive(w));
        }
        columnWeights = List.copyOf(list);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Replaces all rows and materializes their cell widgets.
    public FlowTableWidget rows(FlowTableRow... rows) {
        return rows(List.of(rows));
    }

    /// Replaces all rows from a list snapshot and materializes their cell widgets.
    public FlowTableWidget rows(List<FlowTableRow> rows) {
        checkMutation();
        tableRows = List.copyOf(Objects.requireNonNull(rows, "rows"));
        rebuildEntries();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Resolves occupancy grid and attaches materialized cell widgets.
    private void rebuildEntries() {
        var placed = new ArrayList<Entry>();
        var widgets = new ArrayList<Widget>();
        var occupied = new ArrayList<BitSet>();
        int maxCol = 0;
        int maxRow = tableRows.size();
        for (int r = 0; r < tableRows.size(); r++) {
            var rowMeta = tableRows.get(r);
            int c = 0;
            for (var cell : rowMeta.cells()) {
                while (!isFree(occupied, r, c, cell.columnSpan(), cell.rowSpan())) {
                    c++;
                }
                markOccupied(occupied, r, c, cell.columnSpan(), cell.rowSpan());
                Widget w = cell.content().materialize();
                placed.add(new Entry(r, c, cell.columnSpan(), cell.rowSpan(), cell, rowMeta, w));
                widgets.add(w);
                maxCol = Math.max(maxCol, c + cell.columnSpan());
                maxRow = Math.max(maxRow, r + cell.rowSpan());
                c += cell.columnSpan();
            }
        }
        entries = List.copyOf(placed);
        rowCount = maxRow;
        colCount = maxCol;
        paintGrid = null;
        super.children(widgets);
    }

    private static boolean isFree(List<BitSet> occupied, int row, int col, int colSpan, int rowSpan) {
        for (int r = row; r < row + rowSpan; r++) {
            if (r < occupied.size()) {
                var set = occupied.get(r);
                int hit = set.nextSetBit(col);
                if (hit >= 0 && hit < col + colSpan) {
                    return false;
                }
            }
        }
        return true;
    }

    private static void markOccupied(List<BitSet> occupied, int row, int col, int colSpan, int rowSpan) {
        while (occupied.size() < row + rowSpan) {
            occupied.add(new BitSet());
        }
        for (int r = row; r < row + rowSpan; r++) {
            occupied.get(r).set(col, col + colSpan);
        }
    }

    private float inlinePad(FlowTableCell cell) {
        return Float.isNaN(cell.paddingInline()) ? cellPaddingInline : cell.paddingInline();
    }

    private float blockPad(FlowTableCell cell) {
        return Float.isNaN(cell.paddingBlock()) ? cellPaddingBlock : cell.paddingBlock();
    }

    /// Distributes spanning deficit across {@code [start, start + span)} proportionally to current values.
    private static void distributeDeficit(float[] values, int start, int span, float needed, float interiorBorders) {
        float sum = interiorBorders;
        for (int i = start; i < start + span; i++) {
            sum += values[i];
        }
        float deficit = needed - sum;
        if (deficit <= 0f) return;
        float weightSum = 0f;
        for (int i = start; i < start + span; i++) {
            weightSum += values[i];
        }
        for (int i = start; i < start + span; i++) {
            float fraction = weightSum > 0f ? values[i] / weightSum : 1f / span;
            values[i] += deficit * fraction;
        }
    }

    /// Resolves final column widths under {@link TableLayoutMode#AUTO} or {@link TableLayoutMode#FIXED}.
    private float[] solveColumns(float[] minCol, float[] maxCol, float availableMax) {
        float[] widths = new float[colCount];
        if (colCount == 0) return widths;
        float borderAllowance = borderWidth * (colCount + 1);
        float avail = Float.isFinite(availableMax) ? Math.max(0f, availableMax - borderAllowance) : Float.POSITIVE_INFINITY;

        if (layoutMode == TableLayoutMode.FIXED && Float.isFinite(avail)) {
            float weightSum = 0f;
            for (int c = 0; c < colCount; c++) {
                float w = c < columnWeights.size() ? columnWeights.get(c) : 1f;
                widths[c] = w;
                weightSum += w;
            }
            for (int c = 0; c < colCount; c++) {
                widths[c] = avail * (widths[c] / weightSum);
            }
            return widths;
        }

        float minSum = 0f;
        float maxSum = 0f;
        for (int c = 0; c < colCount; c++) {
            minSum += minCol[c];
            maxSum += maxCol[c];
        }

        if (!Float.isFinite(avail)) {
            System.arraycopy(maxCol, 0, widths, 0, colCount);
            return widths;
        }
        if (avail >= maxSum) {
            System.arraycopy(maxCol, 0, widths, 0, colCount);
            if (stretchToWidth && avail > maxSum) {
                float extra = avail - maxSum;
                for (int c = 0; c < colCount; c++) {
                    float share = maxSum > 0f ? maxCol[c] / maxSum : 1f / colCount;
                    widths[c] += extra * share;
                }
            }
        } else {
            // Protect compact columns that fit within an equal share and distribute remaining width to wide prose columns.
            boolean[] locked = new boolean[colCount];
            float remaining = avail;
            int unlocked = colCount;
            while (unlocked > 0) {
                float fairShare = remaining / unlocked;
                boolean lockedAny = false;
                for (int c = 0; c < colCount; c++) {
                    if (!locked[c] && maxCol[c] <= fairShare) {
                        widths[c] = maxCol[c];
                        remaining -= maxCol[c];
                        locked[c] = true;
                        unlocked--;
                        lockedAny = true;
                    }
                }
                if (!lockedAny) {
                    float share = Math.max(0f, remaining / unlocked);
                    for (int c = 0; c < colCount; c++) {
                        if (!locked[c]) {
                            widths[c] = share;
                        }
                    }
                    break;
                }
            }
        }
        return widths;
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        if (entries.isEmpty() || colCount == 0 || rowCount == 0) {
            paintGrid = null;
            return LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
        }

        float[] minCol = new float[colCount];
        float[] maxCol = new float[colCount];

        if (layoutMode == TableLayoutMode.AUTO || !Float.isFinite(constraints.maxWidth())) {
            // Query each cell widget strictly once (LayoutEngine allows one intrinsic probe per node per pass).
            for (var e : entries) {
                if (e.colSpan != 1) continue;
                float pad = inlinePad(e.cell) * 2f;
                float maxW = cx.intrinsic(e.widget, IntrinsicKind.MAX_INLINE, Float.POSITIVE_INFINITY) + pad;
                maxCol[e.col] = Math.max(maxCol[e.col], maxW);
                minCol[e.col] = Math.max(minCol[e.col], maxW);
            }
            // Spanning entries distribute any shortfall proportionally across spanned columns.
            for (var e : entries) {
                if (e.colSpan <= 1) continue;
                float pad = inlinePad(e.cell) * 2f;
                float interior = borderWidth * (e.colSpan - 1);
                float maxW = cx.intrinsic(e.widget, IntrinsicKind.MAX_INLINE, Float.POSITIVE_INFINITY) + pad;
                distributeDeficit(maxCol, e.col, e.colSpan, maxW, interior);
                distributeDeficit(minCol, e.col, e.colSpan, maxW, interior);
            }
        }

        float[] colW = solveColumns(minCol, maxCol, constraints.maxWidth());
        float[] colX = new float[colCount];
        float xCursor = borderWidth;
        for (int c = 0; c < colCount; c++) {
            colX[c] = xCursor;
            xCursor += colW[c] + borderWidth;
        }
        float tableWidth = xCursor;

        // Strictly single cx.layout(...) call per cell widget.
        float[] rowH = new float[rowCount];
        for (var e : entries) {
            float cellOuterW = borderWidth * (e.colSpan - 1);
            for (int c = e.col; c < e.col + e.colSpan; c++) {
                cellOuterW += colW[c];
            }
            float padI = inlinePad(e.cell);
            float padB = blockPad(e.cell);
            float innerW = Math.max(0f, cellOuterW - 2f * padI);
            var metrics = cx.layout(e.widget, new BoxConstraints(0f, innerW, 0f, Float.POSITIVE_INFINITY));
            if (e.rowSpan == 1) {
                rowH[e.row] = Math.max(rowH[e.row], metrics.height() + 2f * padB);
            }
        }
        // Distribute spanning row deficits after single-row heights are settled.
        for (var e : entries) {
            if (e.rowSpan <= 1) continue;
            float padB = blockPad(e.cell);
            float needed = cx.metrics(e.widget).height() + 2f * padB;
            distributeDeficit(rowH, e.row, e.rowSpan, needed, borderWidth * (e.rowSpan - 1));
        }

        float[] rowY = new float[rowCount];
        float yCursor = borderWidth;
        for (int r = 0; r < rowCount; r++) {
            rowY[r] = yCursor;
            yCursor += rowH[r] + borderWidth;
        }
        float tableHeight = yCursor;

        Size size = constraints.constrain(new Size(tableWidth, tableHeight));
        boolean reverse = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        var cellRects = new Rect[entries.size()];

        for (int i = 0; i < entries.size(); i++) {
            var e = entries.get(i);
            float outerW = borderWidth * (e.colSpan - 1);
            for (int c = e.col; c < e.col + e.colSpan; c++) {
                outerW += colW[c];
            }
            float outerH = borderWidth * (e.rowSpan - 1);
            for (int r = e.row; r < e.row + e.rowSpan; r++) {
                outerH += rowH[r];
            }
            float x = colX[e.col];
            if (reverse) {
                x = tableWidth - x - outerW;
            }
            float y = rowY[e.row];
            var rect = new Rect(x, y, outerW, outerH);
            cellRects[i] = rect;

            float padI = inlinePad(e.cell);
            float padB = blockPad(e.cell);
            var metrics = cx.metrics(e.widget);
            float freeX = Math.max(0f, outerW - 2f * padI - metrics.width());
            float freeY = Math.max(0f, outerH - 2f * padB - metrics.height());
            float alignX = reverse ? 1f - e.cell.alignment().x : e.cell.alignment().x;
            float px = x + padI + freeX * alignX;
            float py = y + padB + freeY * e.cell.alignment().y;
            cx.place(e.widget, px, py);
        }

        paintGrid = new PaintGrid(rowCount, colCount, colX, colW, rowY, rowH, cellRects, reverse);
        return LayoutMetrics.of(size.width(), size.height());
    }

    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        if (entries.isEmpty() || colCount == 0 || rowCount == 0) {
            return 0f;
        }
        if (kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE) {
            float[] cols = new float[colCount];
            for (var e : entries) {
                if (e.colSpan != 1) continue;
                float val = cx.intrinsic(e.widget) + inlinePad(e.cell) * 2f;
                cols[e.col] = Math.max(cols[e.col], val);
            }
            for (var e : entries) {
                if (e.colSpan <= 1) continue;
                float val = cx.intrinsic(e.widget) + inlinePad(e.cell) * 2f;
                distributeDeficit(cols, e.col, e.colSpan, val, borderWidth * (e.colSpan - 1));
            }
            float sum = borderWidth * (colCount + 1);
            for (float w : cols) sum += w;
            return sum;
        }
        float[] rows = new float[rowCount];
        for (var e : entries) {
            if (e.rowSpan != 1) continue;
            float val = cx.intrinsic(e.widget) + blockPad(e.cell) * 2f;
            rows[e.row] = Math.max(rows[e.row], val);
        }
        for (var e : entries) {
            if (e.rowSpan <= 1) continue;
            float val = cx.intrinsic(e.widget) + blockPad(e.cell) * 2f;
            distributeDeficit(rows, e.row, e.rowSpan, val, borderWidth * (e.rowSpan - 1));
        }
        float sum = borderWidth * (rowCount + 1);
        for (float h : rows) sum += h;
        return sum;
    }

    /// Paints header/zebra/cell backgrounds and collapsed single-hairline borders with zero double-thick lines.
    @Override
    public void paintUnderlay(Canvas canvas, Rect bounds) {
        var grid = paintGrid;
        if (grid == null || entries.isEmpty()) return;

        // Track body row index for alternating zebra striping.
        int[] bodyRowIndex = new int[grid.rowCount];
        int bodyCounter = 0;
        for (int r = 0; r < tableRows.size(); r++) {
            if (tableRows.get(r).header()) {
                bodyRowIndex[r] = -1;
            } else {
                bodyRowIndex[r] = bodyCounter++;
            }
        }

        // 1. Paint cell backgrounds (cell > row > header/stripe).
        for (int i = 0; i < entries.size(); i++) {
            var e = entries.get(i);
            @Nullable Brush bg = e.cell.background();
            if (bg == null) bg = e.rowMeta.background();
            if (bg == null) {
                if (e.cell.header() || e.rowMeta.header()) {
                    bg = headerBackground;
                } else if (bodyRowIndex[e.row] >= 0 && (bodyRowIndex[e.row] & 1) == 1) {
                    bg = stripeBackground;
                }
            }
            if (bg != null) {
                canvas.fillRect(grid.cellRects[i], bg);
            }
        }

        // 2. Paint collapsed hairline borders using outer-edge merging so spanned interiors stay clean.
        if (!(borderWidth > 0f)) return;
        float bw = borderWidth;
        var strokeBrush = Brush.solid(borderColor);
        boolean[][] hEdges = new boolean[grid.rowCount + 1][grid.colCount];
        boolean[][] vEdges = new boolean[grid.rowCount][grid.colCount + 1];

        for (var e : entries) {
            for (int c = e.col; c < e.col + e.colSpan; c++) {
                hEdges[e.row][c] = true;
                hEdges[e.row + e.rowSpan][c] = true;
            }
            for (int r = e.row; r < e.row + e.rowSpan; r++) {
                vEdges[r][e.col] = true;
                vEdges[r][e.col + e.colSpan] = true;
            }
        }

        float totalW = grid.colX[grid.colCount - 1] + grid.colW[grid.colCount - 1] + bw;
        for (int r = 0; r <= grid.rowCount; r++) {
            float y = r == grid.rowCount
                    ? grid.rowY[grid.rowCount - 1] + grid.rowH[grid.rowCount - 1]
                    : grid.rowY[r] - bw;
            int c = 0;
            while (c < grid.colCount) {
                if (!hEdges[r][c]) {
                    c++;
                    continue;
                }
                int start = c;
                while (c < grid.colCount && hEdges[r][c]) c++;
                float x1 = grid.colX[start] - bw;
                float x2 = grid.colX[c - 1] + grid.colW[c - 1] + bw;
                if (grid.reverse) {
                    float rx1 = totalW - x2;
                    float rx2 = totalW - x1;
                    canvas.fillRect(new Rect(rx1, y, rx2 - rx1, bw), strokeBrush);
                } else {
                    canvas.fillRect(new Rect(x1, y, x2 - x1, bw), strokeBrush);
                }
            }
        }
        for (int c = 0; c <= grid.colCount; c++) {
            float x = c == grid.colCount
                    ? grid.colX[grid.colCount - 1] + grid.colW[grid.colCount - 1]
                    : grid.colX[c] - bw;
            if (grid.reverse) {
                x = totalW - x - bw;
            }
            int r = 0;
            while (r < grid.rowCount) {
                if (!vEdges[r][c]) {
                    r++;
                    continue;
                }
                int start = r;
                while (r < grid.rowCount && vEdges[r][c]) r++;
                float y1 = grid.rowY[start] - bw;
                float y2 = grid.rowY[r - 1] + grid.rowH[r - 1] + bw;
                canvas.fillRect(new Rect(x, y1, bw, y2 - y1), strokeBrush);
            }
        }
    }
}
