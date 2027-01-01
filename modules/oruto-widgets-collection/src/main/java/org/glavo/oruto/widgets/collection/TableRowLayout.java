package org.glavo.oruto.widgets.collection;

import java.util.Map;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared zoned-column layout and opaque color blending helpers extracted from {@link VirtualTableWidget}.
@NotNullByDefault
final class TableRowLayout {
    /// Utility holder only.
    private TableRowLayout() {}

    /// Alpha-composites {@code overlay} over {@code base} so pinned selected cells stay strictly opaque.
    static Color blendOpaque(Color base, Color overlay) {
        if (overlay.alpha() <= 0f) return base;
        if (overlay.alpha() >= 1f) return overlay;
        var b = base.toLinearSRGB();
        var o = overlay.toLinearSRGB();
        float a = o.alpha(), inv = 1f - a;
        return Color.linearSRGB(o.c0() * a + b.c0() * inv, o.c1() * a + b.c1() * inv,
                o.c2() * a + b.c2() * inv, 1f).toSRGB();
    }

    /// Lays out and places center, left-pinned, and right-pinned variable-height row cells, returning max row height.
    static <T> float placeVariableRow(
            LayoutContext cx,
            TableColumnLayout<T> columnLayout,
            Map<Integer, VirtualTableWidget.Slot> cells,
            int first,
            int limit,
            float viewportWidth,
            double visualX,
            float minH,
            float maxH
    ) {
        float rightStart = Math.max(columnLayout.leftWidth, viewportWidth - columnLayout.rightWidth);
        float rowH = minH;
        rowH = Math.max(rowH, placeZone(cx, columnLayout, cells, columnLayout.centerCols, columnLayout.centerEdges,
                first, limit, columnLayout.leftWidth, visualX, minH, maxH));
        rowH = Math.max(rowH, placeZone(cx, columnLayout, cells, columnLayout.leftCols, columnLayout.leftEdges,
                0, columnLayout.leftCols.length, 0f, 0d, minH, maxH));
        rowH = Math.max(rowH, placeZone(cx, columnLayout, cells, columnLayout.rightCols, columnLayout.rightEdges,
                0, columnLayout.rightCols.length, rightStart, 0d, minH, maxH));
        return Math.clamp(rowH, minH, maxH);
    }

    /// Lays out one horizontal column zone returning its tallest measured slot height.
    private static <T> float placeZone(
            LayoutContext cx,
            TableColumnLayout<T> columnLayout,
            Map<Integer, VirtualTableWidget.Slot> cells,
            int[] cols,
            double[] edges,
            int start,
            int end,
            float zoneOriginX,
            double scrollOffsetX,
            float minH,
            float maxH
    ) {
        float tallest = minH;
        for (int k = start; k < end; k++) {
            int col = cols[k];
            @Nullable var slot = cells.get(col);
            if (slot == null) continue;
            float colW = columnLayout.widths[col];
            var m = cx.layout(slot, new BoxConstraints(colW, colW, minH, maxH), false);
            tallest = Math.max(tallest, m.height());
            cx.place(slot, zoneOriginX + (float) (edges[k] - scrollOffsetX), 0f);
        }
        return tallest;
    }
}
