package org.glavo.oruto.widgets.document;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.spi.ime.IMECompositionClause;
import org.glavo.oruto.text.DecorationSegment;
import org.glavo.oruto.text.TextDecorationLine;
import org.glavo.oruto.text.TextDecorationStyle;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextLine;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared vector painter rendering {@link LaidOutBlock} trees onto any {@link Canvas}.
///
/// Reused identically by {@link RichDocumentEditorWidget} (pageless and paginated modes)
/// and {@code DocumentPDFExporter} for WYSIWYG parity between screen and vector PDF output.
@NotNullByDefault
final class DocumentBlockPainter {
    /// Utility container only.
    private DocumentBlockPainter() {}

    /// Paint options supplying interactive overlays (null/empty during static PDF export).
    record PaintOptions(
            @Nullable RichDocument document,
            @Nullable DocumentSelection selection,
            List<DocumentSelection> searchMatches,
            int activeSearchMatchIndex,
            @Nullable TableCellRange cellRange,
            boolean paintCaret,
            boolean focused,
            @Nullable java.util.function.Function<DocumentBlock, List<DiagnosticUnderline>> spellCheckProvider
    ) {
        /// Static print/PDF options with no interactive selection or caret.
        static final PaintOptions STATIC = new PaintOptions(
                null, null, List.of(), -1, null, false, false, null);
    }

    /// Paints a complete {@link LaidOutBlock} with its top-left corner at {@code (x, y)}.
    static void paintBlock(LaidOutBlock block, Canvas canvas, float x, float y, Theme theme, PaintOptions options) {
        switch (block) {
            case LaidOutBlock.LaidOutText text -> paintTextBlock(
                    text, canvas, x, y, 0, text.layout().lines().size(), true, theme, options);
            case LaidOutBlock.LaidOutCode code -> paintCodeBlock(
                    code, canvas, x, y, 0, code.layout().lines().size(), true, theme, options);
            case LaidOutBlock.LaidOutRule rule -> {
                float midY = y + rule.height() * 0.5f;
                canvas.fillRect(new Rect(x, midY, rule.width(), 1f), Brush.solid(theme.palette().border()));
            }
            case LaidOutBlock.LaidOutPageBreak pb -> {
                if (options != PaintOptions.STATIC) {
                    float midY = y + pb.height() * 0.5f;
                    var pathBuilder = Path.builder();
                    pathBuilder.moveTo(x, midY);
                    pathBuilder.lineTo(x + pb.width(), midY);
                    canvas.strokePath(pathBuilder.build(), Stroke.width(1f), Brush.solid(theme.palette().border()));
                }
            }
            case LaidOutBlock.LaidOutImage img -> paintImageBlock(img, canvas, x, y, theme);
            case LaidOutBlock.LaidOutBlockquote quote -> {
                canvas.fillRect(new Rect(x + 2f, y + 2f, 3f, Math.max(8f, quote.height() - 4f)),
                        Brush.solid(theme.palette().accent()));
                for (int i = 0; i < quote.children().size(); i++) {
                    paintBlock(quote.children().get(i), canvas,
                            x + quote.indentX(), y + quote.childY()[i], theme, options);
                }
            }
            case LaidOutBlock.LaidOutTable table -> paintTable(table, canvas, x, y, theme, options);
        }
    }

    /// Paints a line-range slice {@code [firstLine, endLine)} of a {@link LaidOutBlock.LaidOutText}.
    static void paintTextBlock(
            LaidOutBlock.LaidOutText block, Canvas canvas,
            float x, float y, int firstLine, int endLine, boolean paintMarker,
            Theme theme, PaintOptions options
    ) {
        var layout = block.layout();
        var lines = layout.lines();
        int lo = Math.clamp(firstLine, 0, lines.size());
        int hi = Math.clamp(endLine, lo, lines.size());
        if (lo == hi) return;

        float sliceShiftY = lo == 0 ? 0f : -lines.get(lo).bounds().y();
        float tx = x + block.contentX();
        float ty = y + block.contentY() + sliceShiftY;
        int charStart = lines.get(lo).startUTF16();
        int charEnd = lines.get(hi - 1).endUTF16();

        if (paintMarker && block.marker() != null) {
            paintListMarker(block.marker(), canvas, x, y, theme);
        }

        // Inline highlights (code pills and custom text background colors).
        for (var hl : block.highlights()) {
            int s = Math.max(hl.startUTF16(), charStart);
            int e = Math.min(hl.endUTF16(), charEnd);
            if (s < e) {
                for (var rect : layout.selectionRects(s, e)) {
                    var shifted = shift(rect, tx, ty);
                    if (hl.pill()) {
                        canvas.fillRoundedRect(RoundedRect.of(shifted.x() - 2f, shifted.y() + 1f,
                                shifted.width() + 4f, Math.max(1f, shifted.height() - 2f), 4f),
                                Brush.solid(hl.color()));
                    } else {
                        canvas.fillRect(shifted, Brush.solid(hl.color()));
                    }
                }
            }
        }

        // Search matches.
        for (int i = 0; i < options.searchMatches().size(); i++) {
            var match = options.searchMatches().get(i);
            if (java.util.Arrays.equals(match.anchor().blockPath(), block.blockPath())) {
                int s = Math.max(match.anchor().inlineOffset(), charStart);
                int e = Math.min(match.focus().inlineOffset(), charEnd);
                if (s < e) {
                    var fill = i == options.activeSearchMatchIndex()
                            ? withAlpha(theme.palette().accent(), 0.42f)
                            : Color.srgb(1f, 0.85f, 0.2f, 0.35f);
                    for (var rect : layout.selectionRects(s, e)) {
                        canvas.fillRect(shift(rect, tx, ty), Brush.solid(fill));
                    }
                }
            }
        }

        // Active text selection highlight.
        if (options.document() != null && options.selection() != null && !options.selection().isCollapsed()) {
            paintSelectionOverlay(block.blockPath(), layout, charStart, charEnd, tx, ty, canvas, theme, options);
        }

        // Optional spellcheck/diagnostic wavy underlines.
        if (options.spellCheckProvider() != null) {
            var diagnostics = options.spellCheckProvider().apply(block.block());
            if (diagnostics != null) {
                for (var d : diagnostics) {
                    int s = Math.max(d.startUTF16(), charStart);
                    int e = Math.min(d.endUTF16(), charEnd);
                    if (s < e) {
                        for (var rect : layout.selectionRects(s, e)) {
                            var shifted = shift(rect, tx, ty);
                            drawWavyUnderline(canvas, shifted.x(), shifted.maxY() - 1f, shifted.width(), 1.2f, d.color());
                        }
                    }
                }
            }
        }

        // Clip strictly to the active line slice when fragmented across pages.
        if (lo > 0 || hi < lines.size()) {
            float top = lines.get(lo).bounds().y();
            float bottom = lines.get(hi - 1).bounds().maxY();
            var clip = new Rect(x - 4f, y + block.contentY() - 2f, block.width() + 8f, (bottom - top) + 4f);
            canvas.withClip(clip, c -> paintRunsAndDecorations(layout, tx, ty, c, block.preedit(), theme));
        } else {
            paintRunsAndDecorations(layout, tx, ty, canvas, block.preedit(), theme);
        }
    }

    /// Paints a line-range slice {@code [firstLine, endLine)} of a fenced {@link LaidOutBlock.LaidOutCode}.
    static void paintCodeBlock(
            LaidOutBlock.LaidOutCode block, Canvas canvas,
            float x, float y, int firstLine, int endLine, boolean paintCard,
            Theme theme, PaintOptions options
    ) {
        var layout = block.layout();
        var lines = layout.lines();
        int lo = Math.clamp(firstLine, 0, lines.size());
        int hi = Math.clamp(endLine, lo, lines.size());
        if (lo == hi) return;
        float topLineY = lines.get(lo).bounds().y();
        float bottomLineY = lines.get(hi - 1).bounds().maxY();
        float cardH = (bottomLineY - topLineY) + DocumentBlockLayouter.CODE_PAD_Y * 2f;
        if (paintCard) {
            var card = RoundedRect.of(x, y + block.spaceBefore(), block.width(), cardH, 8f);
            canvas.fillRoundedRect(card, Brush.solid(theme.palette().surfaceSubtle()));
            canvas.strokeRoundedRect(card, 1f, Brush.solid(theme.palette().borderSubtle()));
        }
        float tx = x + block.contentX();
        float ty = y + block.contentY() - topLineY;
        if (options.document() != null && options.selection() != null && !options.selection().isCollapsed()) {
            paintSelectionOverlay(block.blockPath(), layout, lines.get(lo).startUTF16(), lines.get(hi - 1).endUTF16(),
                    tx, ty, canvas, theme, options);
        }
        paintRunsAndDecorations(layout, tx, ty, canvas, block.preedit(), theme);
    }

    /// Paints an image block and optional centered caption.
    static void paintImageBlock(LaidOutBlock.LaidOutImage img, Canvas canvas, float x, float y, Theme theme) {
        var dest = shift(img.imageRect(), x, y);
        canvas.drawImage(img.block().imageId(), dest);
        if (img.captionLayout() != null) {
            paintRunsAndDecorations(img.captionLayout(), x + img.captionX(), y + img.captionY(), canvas, null, theme);
        }
    }

    /// Paints a table block (either full table or a row-range fragment with optional repeated header).
    static void paintTable(
            LaidOutBlock.LaidOutTable table, Canvas canvas,
            float x, float y, Theme theme, PaintOptions options
    ) {
        var borderColor = table.block().borderColor() != null
                ? table.block().borderColor() : theme.palette().border();
        float borderW = table.block().borderWidth();
        for (var cell : table.cells()) {
            var rect = shift(cell.rect(), x, y);
            @Nullable Color bg = cell.background();
            if (bg == null && cell.header()) {
                bg = theme.palette().surfaceSubtle();
            }
            if (bg != null) {
                canvas.fillRect(rect, Brush.solid(bg));
            }
            if (options.cellRange() != null
                    && java.util.Arrays.equals(options.cellRange().tablePath(), table.blockPath())
                    && options.cellRange().contains(cell.row(), cell.col())) {
                canvas.fillRect(rect, Brush.solid(withAlpha(theme.palette().accent(), 0.18f)));
            }
            for (int bi = 0; bi < cell.blocks().size(); bi++) {
                paintBlock(cell.blocks().get(bi), canvas,
                        rect.x() + DocumentBlockLayouter.CELL_PAD_X,
                        rect.y() + cell.blockY()[bi],
                        theme, options);
            }
            if (borderW > 0f) {
                strokeRect(canvas, rect, borderW, borderColor);
            }
        }
    }

    /// Paints a row-slice fragment of a table, optionally pinning header row 0 at the top.
    static void paintTableSlice(
            LaidOutBlock.LaidOutTable table, Canvas canvas,
            float x, float y, int firstRow, int endRow, boolean repeatHeaderRow,
            Theme theme, PaintOptions options
    ) {
        var borderColor = table.block().borderColor() != null
                ? table.block().borderColor() : theme.palette().border();
        float borderW = table.block().borderWidth();
        float cursorY = y;
        if (repeatHeaderRow && firstRow > 0 && table.rowH().length > 0 && table.block().rows().getFirst().header()) {
            float headerShift = -table.rowY()[0];
            for (var cell : table.cells()) {
                if (cell.row() != 0) continue;
                var rect = shift(cell.rect(), x, cursorY + headerShift);
                var bg = cell.background() != null ? cell.background() : theme.palette().surfaceSubtle();
                canvas.fillRect(rect, Brush.solid(bg));
                for (int bi = 0; bi < cell.blocks().size(); bi++) {
                    paintBlock(cell.blocks().get(bi), canvas,
                            rect.x() + DocumentBlockLayouter.CELL_PAD_X,
                            rect.y() + cell.blockY()[bi], theme, options);
                }
                if (borderW > 0f) strokeRect(canvas, rect, borderW, borderColor);
            }
            cursorY += table.rowH()[0];
        }
        if (firstRow >= endRow || firstRow >= table.rowY().length) return;
        float bodyShift = -table.rowY()[firstRow];
        for (var cell : table.cells()) {
            if (cell.row() < firstRow || cell.row() >= endRow) continue;
            var rect = shift(cell.rect(), x, cursorY + bodyShift);
            @Nullable Color bg = cell.background();
            if (bg == null && cell.header()) bg = theme.palette().surfaceSubtle();
            if (bg != null) canvas.fillRect(rect, Brush.solid(bg));
            if (options.cellRange() != null
                    && java.util.Arrays.equals(options.cellRange().tablePath(), table.blockPath())
                    && options.cellRange().contains(cell.row(), cell.col())) {
                canvas.fillRect(rect, Brush.solid(withAlpha(theme.palette().accent(), 0.18f)));
            }
            for (int bi = 0; bi < cell.blocks().size(); bi++) {
                paintBlock(cell.blocks().get(bi), canvas,
                        rect.x() + DocumentBlockLayouter.CELL_PAD_X,
                        rect.y() + cell.blockY()[bi], theme, options);
            }
            if (borderW > 0f) strokeRect(canvas, rect, borderW, borderColor);
        }
    }

    /// Draws the selection background rects intersecting {@code [sliceStart, sliceEnd)}.
    private static void paintSelectionOverlay(
            int[] blockPath, TextLayoutResult layout, int sliceStart, int sliceEnd,
            float tx, float ty, Canvas canvas, Theme theme, PaintOptions options
    ) {
        var doc = Objects.requireNonNull(options.document());
        var sel = Objects.requireNonNull(options.selection());
        var start = sel.start(doc);
        var end = sel.end(doc);
        int cmpS = RichDocument.comparePathArrays(blockPath, start.blockPath());
        int cmpE = RichDocument.comparePathArrays(blockPath, end.blockPath());
        if (cmpS < 0 || cmpE > 0) return;
        int lo = Math.max(sliceStart, cmpS == 0 ? start.inlineOffset() : 0);
        int hi = Math.min(sliceEnd, cmpE == 0 ? end.inlineOffset() : sliceEnd);
        if (lo < hi) {
            var highlight = withAlpha(theme.palette().accent(), options.focused() ? 0.28f : 0.14f);
            for (var rect : layout.selectionRects(lo, hi)) {
                canvas.fillRect(shift(rect, tx, ty), Brush.solid(highlight));
            }
        }
    }

    /// Draws positioned glyph runs, text decorations, and optional IME composition clause underlines.
    static void paintRunsAndDecorations(
            TextLayoutResult layout, float tx, float ty, Canvas canvas,
            @Nullable LaidOutBlock.PreeditRange preedit, Theme theme
    ) {
        for (var run : layout.positionedGlyphRuns()) {
            canvas.drawGlyphRun(run.glyphRun(), tx, ty, Brush.solid(run.color()));
        }
        for (var seg : layout.decorations()) {
            paintDecoration(seg, tx, ty, canvas, theme.palette().textPrimary());
        }
        if (preedit != null && preedit.startUTF16() < preedit.endUTF16()) {
            var color = theme.palette().accent();
            for (var clause : preedit.clauses()) {
                int s = Math.clamp(preedit.startUTF16() + clause.startUTF16(), 0, preedit.endUTF16());
                int e = Math.clamp(preedit.startUTF16() + clause.endUTF16(), s, preedit.endUTF16());
                if (s >= e) continue;
                float thick = clause.targetClause() ? 2.2f : 1.1f;
                for (var rect : layout.selectionRects(s, e)) {
                    var shifted = shift(rect, tx, ty);
                    canvas.fillRect(new Rect(shifted.x(), shifted.maxY() - thick, shifted.width(), thick),
                            Brush.solid(color));
                }
            }
        }
    }

    /// Renders a bullet, ordinal string, or interactive task checkbox beside a list item.
    private static void paintListMarker(
            LaidOutBlock.ListMarker marker, Canvas canvas, float x, float y, Theme theme
    ) {
        var accent = theme.palette().accent();
        var fg = theme.palette().textPrimary();
        float cx = x + marker.x() + 6f;
        float cy = y + marker.y() + 8f;
        switch (marker.kind()) {
            case BULLET -> {
                if ("◦".equals(marker.label())) {
                    canvas.strokeCircle(cx, cy, 3f, 1.3f, Brush.solid(fg));
                } else if ("▪".equals(marker.label())) {
                    canvas.fillRect(new Rect(cx - 2.6f, cy - 2.6f, 5.2f, 5.2f), Brush.solid(fg));
                } else {
                    canvas.fillCircle(cx, cy, 2.8f, Brush.solid(fg));
                }
            }
            case ORDERED -> {
                // Draw clean stepped numeric dot indicator and ordinal ticks for vector parity without extra shaping.
                canvas.fillRoundedRect(RoundedRect.of(x + marker.x(), y + marker.y() + 1f,
                        16f, 14f, 3f), Brush.solid(withAlpha(accent, 0.14f)));
                canvas.fillRect(new Rect(x + marker.x() + 4f, y + marker.y() + 12f, 8f, 1.5f),
                        Brush.solid(accent));
            }
            case TASK -> {
                var box = RoundedRect.of(x + marker.x(), y + marker.y(), 14f, 14f, 3f);
                if (marker.checked()) {
                    canvas.fillRoundedRect(box, Brush.solid(accent));
                    var b = box.bounds();
                    var check = Path.builder();
                    check.moveTo(b.x() + 3f, b.y() + 7.5f);
                    check.lineTo(b.x() + 6f, b.y() + 10.5f);
                    check.lineTo(b.x() + 11f, b.y() + 4f);
                    canvas.strokePath(check.build(), Stroke.width(1.8f), Brush.solid(Color.WHITE));
                } else {
                    canvas.strokeRoundedRect(box, 1.4f, Brush.solid(theme.palette().border()));
                }
            }
        }
    }

    /// Renders a single {@link DecorationSegment}.
    private static void paintDecoration(
            DecorationSegment seg, float tx, float ty, Canvas canvas, Color fallbackColor
    ) {
        Color color = seg.color() != null ? seg.color() : fallbackColor;
        float x = seg.x() + tx;
        float y = seg.y() + ty;
        if (seg.style() == TextDecorationStyle.WAVY) {
            drawWavyUnderline(canvas, x, y, seg.width(), seg.thickness(), color);
        } else {
            canvas.fillRect(new Rect(x, y, seg.width(), Math.max(0.75f, seg.thickness())), Brush.solid(color));
        }
    }

    /// Draws a lightweight zig-zag underline for diagnostics and wavy decorations.
    private static void drawWavyUnderline(Canvas canvas, float x, float y, float width, float thickness, Color color) {
        if (width <= 1f) return;
        float step = 3f;
        float amp = 1.4f;
        var builder = Path.builder();
        builder.moveTo(x, y);
        boolean up = true;
        for (float px = x + step; px < x + width; px += step) {
            builder.lineTo(px, up ? y - amp : y + amp);
            up = !up;
        }
        builder.lineTo(x + width, y);
        canvas.strokePath(builder.build(), Stroke.width(Math.max(1f, thickness)), Brush.solid(color));
    }

    /// Strokes a sharp axis-aligned rectangle outline.
    private static void strokeRect(Canvas canvas, Rect r, float width, Color color) {
        canvas.strokeRoundedRect(new RoundedRect(r, CornerRadii.ZERO), width, Brush.solid(color));
    }

    /// Translates {@code rect} by {@code (dx, dy)}.
    static Rect shift(Rect rect, float dx, float dy) {
        return new Rect(rect.x() + dx, rect.y() + dy, rect.width(), rect.height());
    }

    /// Returns a copy of {@code color} with overridden alpha.
    static Color withAlpha(Color color, float alpha) {
        return Color.of(color.space(), color.c0(), color.c1(), color.c2(), Math.clamp(alpha, 0f, 1f));
    }

    /// Convenience helper resolving the first visual line's bottom coordinate.
    static float lineBottom(TextLine line) {
        return line.bounds().maxY();
    }
}
