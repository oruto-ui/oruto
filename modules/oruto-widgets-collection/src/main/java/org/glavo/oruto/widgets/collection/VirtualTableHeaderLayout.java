package org.glavo.oruto.widgets.collection;

import java.util.List;
import java.util.Map;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.font.FontManager;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.FontSlant;
import org.glavo.oruto.text.FontSynthesis;
import org.glavo.oruto.theme.ThemePalette;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Places and paints multi-level grouped header tiers and resolves inherited header fonts for {@link VirtualTableWidget}.
@NotNullByDefault
final class VirtualTableHeaderLayout {
    /// Utility class.
    private VirtualTableHeaderLayout() {}

    /// Lays out and places center, left-pinned, and right-pinned leaf header slots across grouped header tiers.
    static <T> void placeGroupedHeaders(LayoutContext cx, GroupedHeaderLayout<T> groupedHeader,
                                        TableColumnLayout<T> columnLayout, Map<Integer, VirtualTableWidget.Slot> headers,
                                        int first, int limit, float viewportWidth, double visualX, float tierHeight) {
        float rightStart = Math.max(columnLayout.leftWidth, viewportWidth - columnLayout.rightWidth);
        for (int k = first; k < limit; k++) {
            int col = columnLayout.centerCols[k];
            @Nullable var slot = headers.get(col);
            if (slot == null) continue;
            float top = groupedHeader.leafTier(col) * tierHeight;
            float hSpan = groupedHeader.leafRowSpan(col) * tierHeight;
            cx.layout(slot, BoxConstraints.tightFor(columnLayout.widths[col], hSpan), false);
            cx.place(slot, columnLayout.leftWidth + (float) (columnLayout.centerEdges[k] - visualX), top);
        }
        for (int k = 0; k < columnLayout.leftCols.length; k++) {
            int col = columnLayout.leftCols[k];
            @Nullable var slot = headers.get(col);
            if (slot == null) continue;
            float top = groupedHeader.leafTier(col) * tierHeight;
            float hSpan = groupedHeader.leafRowSpan(col) * tierHeight;
            cx.layout(slot, BoxConstraints.tightFor(columnLayout.widths[col], hSpan), false);
            cx.place(slot, (float) columnLayout.leftEdges[k], top);
        }
        for (int k = 0; k < columnLayout.rightCols.length; k++) {
            int col = columnLayout.rightCols[k];
            @Nullable var slot = headers.get(col);
            if (slot == null) continue;
            float top = groupedHeader.leafTier(col) * tierHeight;
            float hSpan = groupedHeader.leafRowSpan(col) * tierHeight;
            cx.layout(slot, BoxConstraints.tightFor(columnLayout.widths[col], hSpan), false);
            cx.place(slot, rightStart + (float) columnLayout.rightEdges[k], top);
        }
    }

    /// Paints background and border cells for multi-level grouped header banners.
    static <T> void paintGroupedOverlay(Canvas canvas, GroupedHeaderLayout<T> groupedHeader,
                                        TableColumnLayout<T> columnLayout, float viewportWidth,
                                        double visualX, float tierHeight, ThemePalette palette) {
        var bg = Brush.solid(palette.surfaceSubtle());
        var border = Brush.solid(palette.borderSubtle());
        for (var group : groupedHeader.groups()) {
            @Nullable Rect gr = groupedHeader.computeGroupBounds(group, columnLayout, viewportWidth, visualX, tierHeight);
            if (gr == null) continue;
            canvas.fillRect(gr, bg);
            canvas.strokeRoundedRect(RoundedRect.of(gr.inset(0.5f, 0.5f), CornerRadii.ZERO), 1f, border);
        }
    }

    /// Resolves the inherited font chain without throwing on fontless headless platforms.
    static @Nullable FontFallbackChain resolveFontChain(Environment env) {
        if (env.containsLocal(TextWidget.FONTS)) return env.get(TextWidget.FONTS);
        @Nullable FontManager fm = env.get(Environment.FONT_MANAGER);
        if (fm != null) {
            return fm.resolveChain(List.of("system-ui"), 600f, FontSlant.NORMAL,
                    FontSynthesis.ALL, env.get(Environment.LOCALE));
        }
        return null;
    }
}
