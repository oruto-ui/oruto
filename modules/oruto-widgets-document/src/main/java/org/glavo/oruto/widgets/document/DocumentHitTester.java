package org.glavo.oruto.widgets.document;

import java.util.Arrays;
import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.text.CaretAffinity;
import org.glavo.oruto.text.TextPosition;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Maps between viewport coordinates and laid-out content in continuous and paginated views.
@NotNullByDefault
final class DocumentHitTester {
    /// Half-width around table interior vertical gridlines for resize hit testing.
    private static final float RESIZE_HIT_RADIUS = 5f;
    /// Current viewport geometry and document state.
    private final RichDocumentEditorWidget editor;
    /// Laid-out blocks in the continuous document column.
    private final DocumentLayoutCache layoutCache;

    /// Uses the live viewport so scroll and zoom changes take effect immediately.
    DocumentHitTester(RichDocumentEditorWidget editor, DocumentLayoutCache layoutCache) {
        this.editor = editor;
        this.layoutCache = layoutCache;
    }

    /// Hit result locating a table cell under a pointer.
    @NotNullByDefault
    record TableCellHit(int @Unmodifiable [] tablePath, int row, int col) {}

    /// Active column divider resize session state.
    @NotNullByDefault
    static final class ColumnResizeState {
        /// Owning table path.
        final int @Unmodifiable [] tablePath;
        /// Column index left of the dragged border.
        final int leftCol;
        /// Pointer X where the drag began.
        final float startX;
        /// Total table width in logical px.
        final float tableWidth;
        /// Column weights captured before dragging started.
        final @Unmodifiable List<Float> initialWeights;
        /// Latest live column weights.
        @Unmodifiable List<Float> liveWeights;

        /// Starts a resize session.
        ColumnResizeState(int[] tablePath, int leftCol, float startX, float tableWidth, List<Float> initialWeights) {
            this.tablePath = tablePath;
            this.leftCol = leftCol;
            this.startX = startX;
            this.tableWidth = tableWidth;
            this.initialWeights = List.copyOf(initialWeights);
            this.liveWeights = List.copyOf(initialWeights);
        }
    }

    /// Returns the local insertion rectangle for the specified position, or an empty rectangle when hidden.
    Rect caretRect(int[] path, int offset) {
        @Nullable var paginatedDoc = editor.paginatedLayout();
        if (paginatedDoc != null) {
            return computePaginatedCaretRect(path, offset, paginatedDoc);
        }
        @Nullable var located = layoutCache.locate(path);
        if (located == null) return Rect.EMPTY;
        double scrollY = editor.scrollTranslationY();
        if (located.block() instanceof LaidOutBlock.LaidOutText text) {
            int max = text.layout().lines().getLast().endUTF16();
            var metrics = text.layout().caretFor(new TextPosition(Math.clamp(offset, 0, max), CaretAffinity.DOWNSTREAM));
            float x = editor.columnOriginX() + located.originX() + text.contentX() + metrics.start().x();
            float y = (float) (editor.paddingBlock() + located.originY() + text.contentY() + metrics.start().y() - scrollY);
            float h = Math.max(12f, metrics.end().y() - metrics.start().y());
            return new Rect(x, y, 1.8f, h);
        }
        if (located.block() instanceof LaidOutBlock.LaidOutCode code) {
            int max = code.layout().lines().getLast().endUTF16();
            var metrics = code.layout().caretFor(new TextPosition(Math.clamp(offset, 0, max), CaretAffinity.DOWNSTREAM));
            float x = editor.columnOriginX() + located.originX() + code.contentX() + metrics.start().x();
            float y = (float) (editor.paddingBlock() + located.originY() + code.contentY() + metrics.start().y() - scrollY);
            float h = Math.max(12f, metrics.end().y() - metrics.start().y());
            return new Rect(x, y, 1.8f, h);
        }
        return Rect.EMPTY;
    }

    /// Maps editor-local pointer coordinates to the closest {@link DocumentPosition}.
    @Nullable DocumentPosition hitTestDocument(float lx, float ly) {
        @Nullable var paginatedDoc = editor.paginatedLayout();
        if (paginatedDoc != null) {
            return hitTestPaginated(lx, ly, paginatedDoc);
        }
        var rootBlocks = layoutCache.rootBlocks();
        if (rootBlocks.isEmpty()) return null;
        double docY = Math.max(0d, ly - editor.paddingBlock() + editor.scrollTranslationY());
        int rootIdx = Math.clamp(layoutCache.extentIndex().indexAt(docY), 0, rootBlocks.size() - 1);
        float blockTopY = (float) layoutCache.extentIndex().top(rootIdx);
        return hitTestBlock(rootBlocks.get(rootIdx), lx - editor.columnOriginX(), (float) docY - blockTopY);
    }

    /// Computes the viewport-local caret rectangle across fragmented paginated sheets.
    private Rect computePaginatedCaretRect(int[] path, int offset, PaginatedDocument paged) {
        var setup = paged.setup();
        float zoom = editor.controller().zoom().peek();
        float gap = RichDocumentEditorWidget.PAGE_GAP * zoom;
        float pageW = setup.pageWidthPx() * zoom;
        float pageH = setup.pageHeightPx() * zoom;
        float stride = pageH + gap;
        float pageX = Math.max(gap, (editor.viewportSize().width() - pageW) * 0.5f);
        double scrollY = editor.scrollTranslationY();

        for (int p = 0; p < paged.pageCount(); p++) {
            float pageY = (float) (gap + p * stride - scrollY);
            for (var frag : paged.pages().get(p).bodyFragments()) {
                @Nullable var local = caretInFragment(frag, path, offset);
                if (local != null) {
                    return new Rect(
                            pageX + local.x() * zoom,
                            pageY + local.y() * zoom,
                            Math.max(1.5f, local.width() * zoom),
                            Math.max(10f, local.height() * zoom));
                }
            }
        }
        return Rect.EMPTY;
    }

    /// Finds a caret rect in page-local coordinates inside {@code frag} when it owns {@code path}/{@code offset}.
    private static @Nullable Rect caretInFragment(PageFragment frag, int[] path, int offset) {
        var r = frag.bounds();
        return switch (frag) {
            case PageFragment.TextFragment tf when Arrays.equals(tf.source().blockPath(), path) -> {
                var layout = tf.source().layout();
                var lines = layout.lines();
                int startChar = lines.get(tf.firstLine()).startUTF16();
                int endChar = lines.get(tf.endLine() - 1).endUTF16();
                boolean lastFrag = tf.endLine() == lines.size();
                if (offset >= startChar && (offset < endChar || (lastFrag && offset <= endChar))) {
                    int clamped = Math.clamp(offset, startChar, endChar);
                    var m = layout.caretFor(new TextPosition(clamped, CaretAffinity.DOWNSTREAM));
                    float shiftY = tf.firstLine() == 0 ? 0f : -lines.get(tf.firstLine()).bounds().y();
                    float x = r.x() + tf.source().contentX() + m.start().x();
                    float y = r.y() + tf.source().contentY() + shiftY + m.start().y();
                    yield new Rect(x, y, 1.8f, Math.max(12f, m.end().y() - m.start().y()));
                }
                yield null;
            }
            case PageFragment.CodeFragment cf when Arrays.equals(cf.source().blockPath(), path) -> {
                var layout = cf.source().layout();
                var lines = layout.lines();
                int startChar = lines.get(cf.firstLine()).startUTF16();
                int endChar = lines.get(cf.endLine() - 1).endUTF16();
                boolean lastFrag = cf.endLine() == lines.size();
                if (offset >= startChar && (offset < endChar || (lastFrag && offset <= endChar))) {
                    var m = layout.caretFor(new TextPosition(Math.clamp(offset, startChar, endChar), CaretAffinity.DOWNSTREAM));
                    float topY = lines.get(cf.firstLine()).bounds().y();
                    yield new Rect(r.x() + cf.source().contentX() + m.start().x(),
                            r.y() + cf.source().contentY() - topY + m.start().y(),
                            1.8f, Math.max(12f, m.end().y() - m.start().y()));
                }
                yield null;
            }
            case PageFragment.TableFragment tb -> {
                var table = tb.source();
                float cursorY = r.y();
                if (tb.repeatHeaderRow() && tb.firstRow() > 0 && table.rowH().length > 0) cursorY += table.rowH()[0];
                float bodyShift = tb.firstRow() < table.rowY().length ? -table.rowY()[tb.firstRow()] : 0f;
                for (var cell : table.cells()) {
                    if (cell.row() < tb.firstRow() || cell.row() >= tb.endRow()) continue;
                    for (int bi = 0; bi < cell.blocks().size(); bi++) {
                        var child = cell.blocks().get(bi);
                        if (Arrays.equals(child.blockPath(), path) && child instanceof LaidOutBlock.LaidOutText ct) {
                            int max = ct.layout().lines().getLast().endUTF16();
                            var m = ct.layout().caretFor(new TextPosition(Math.clamp(offset, 0, max), CaretAffinity.DOWNSTREAM));
                            yield new Rect(
                                    r.x() + cell.rect().x() + DocumentBlockLayouter.CELL_PAD_X + ct.contentX() + m.start().x(),
                                    cursorY + bodyShift + cell.rect().y() + cell.blockY()[bi] + ct.contentY() + m.start().y(),
                                    1.8f, Math.max(12f, m.end().y() - m.start().y()));
                        }
                    }
                }
                yield null;
            }
            case PageFragment.BlockquoteFragment qf -> {
                for (var child : qf.children()) {
                    @Nullable var hit = caretInFragment(child, path, offset);
                    if (hit != null) yield hit;
                }
                yield null;
            }
            default -> null;
        };
    }

    /// Maps editor-local pointer coordinates onto the closest {@link DocumentPosition} across paginated sheets.
    @Nullable DocumentPosition hitTestPaginated(float lx, float ly, PaginatedDocument paged) {
        var setup = paged.setup();
        float zoom = editor.controller().zoom().peek();
        float gap = RichDocumentEditorWidget.PAGE_GAP * zoom;
        float pageW = setup.pageWidthPx() * zoom;
        float pageH = setup.pageHeightPx() * zoom;
        float stride = pageH + gap;
        float pageX = Math.max(gap, (editor.viewportSize().width() - pageW) * 0.5f);
        double docY = Math.max(0d, ly + editor.scrollTranslationY() - gap);
        int pageIdx = Math.clamp((int) Math.floor(docY / stride), 0, paged.pageCount() - 1);
        float px = (lx - pageX) / zoom;
        float py = (float) ((docY - pageIdx * stride) / zoom);

        var body = paged.pages().get(pageIdx).bodyFragments();
        @Nullable PageFragment best = null;
        float bestDist = Float.POSITIVE_INFINITY;
        for (var frag : body) {
            if (frag instanceof PageFragment.ImageFragment || frag instanceof PageFragment.RuleFragment) continue;
            var r = frag.bounds();
            float dist = py < r.y() ? r.y() - py : py > r.maxY() ? py - r.maxY() : 0f;
            if (dist < bestDist) {
                bestDist = dist;
                best = frag;
            }
        }
        return best == null ? null : hitTestFragment(best, px, py);
    }

    /// Hit-tests one {@link PageFragment} using page-local coordinates.
    private static @Nullable DocumentPosition hitTestFragment(PageFragment frag, float px, float py) {
        var r = frag.bounds();
        return switch (frag) {
            case PageFragment.TextFragment tf -> {
                var layout = tf.source().layout();
                float shiftY = tf.firstLine() == 0 ? 0f : -layout.lines().get(tf.firstLine()).bounds().y();
                float relY = py - (r.y() + tf.source().contentY() + shiftY);
                float minY = layout.lines().get(tf.firstLine()).bounds().y();
                float maxY = layout.lines().get(tf.endLine() - 1).bounds().maxY() - 0.5f;
                var hit = layout.hitTest(px - (r.x() + tf.source().contentX()), Math.clamp(relY, minY, maxY));
                yield new DocumentPosition(tf.source().blockPath(), hit.utf16Offset());
            }
            case PageFragment.CodeFragment cf -> {
                var layout = cf.source().layout();
                float topY = layout.lines().get(cf.firstLine()).bounds().y();
                float relY = py - (r.y() + cf.source().contentY() - topY);
                var hit = layout.hitTest(px - (r.x() + cf.source().contentX()), relY);
                yield new DocumentPosition(cf.source().blockPath(), hit.utf16Offset());
            }
            case PageFragment.TableFragment tb -> {
                var table = tb.source();
                float cursorY = r.y();
                if (tb.repeatHeaderRow() && tb.firstRow() > 0 && table.rowH().length > 0) cursorY += table.rowH()[0];
                float bodyShift = tb.firstRow() < table.rowY().length ? -table.rowY()[tb.firstRow()] : 0f;
                for (var cell : table.cells()) {
                    if (cell.row() < tb.firstRow() || cell.row() >= tb.endRow()) continue;
                    var rect = DocumentBlockPainter.shift(cell.rect(), r.x(), cursorY + bodyShift);
                    if (rect.contains(px, py) && !cell.blocks().isEmpty()) {
                        yield hitTestBlock(cell.blocks().getFirst(),
                                px - rect.x() - DocumentBlockLayouter.CELL_PAD_X,
                                py - rect.y() - cell.blockY()[0]);
                    }
                }
                yield null;
            }
            case PageFragment.BlockquoteFragment qf -> {
                for (var child : qf.children()) {
                    @Nullable var hit = hitTestFragment(child, px, py);
                    if (hit != null) yield hit;
                }
                yield null;
            }
            default -> null;
        };
    }

    /// Recursively hit-tests a laid-out block tree.
    private static @Nullable DocumentPosition hitTestBlock(LaidOutBlock block, float bx, float by) {
        return switch (block) {
            case LaidOutBlock.LaidOutText text -> {
                var pos = text.layout().hitTest(bx - text.contentX(), by - text.contentY());
                yield new DocumentPosition(text.blockPath(), pos.utf16Offset());
            }
            case LaidOutBlock.LaidOutCode code -> {
                var pos = code.layout().hitTest(bx - code.contentX(), by - code.contentY());
                yield new DocumentPosition(code.blockPath(), pos.utf16Offset());
            }
            case LaidOutBlock.LaidOutBlockquote quote -> {
                int best = 0;
                for (int i = 0; i < quote.children().size(); i++) {
                    if (by >= quote.childY()[i]) best = i;
                }
                yield hitTestBlock(quote.children().get(best), bx - quote.indentX(), by - quote.childY()[best]);
            }
            case LaidOutBlock.LaidOutTable table -> {
                for (var cell : table.cells()) {
                    if (cell.rect().contains(bx, by)) {
                        int best = 0;
                        float localY = by - cell.rect().y();
                        for (int bi = 0; bi < cell.blocks().size(); bi++) {
                            if (localY >= cell.blockY()[bi]) best = bi;
                        }
                        yield hitTestBlock(cell.blocks().get(best),
                                bx - cell.rect().x() - DocumentBlockLayouter.CELL_PAD_X,
                                localY - cell.blockY()[best]);
                    }
                }
                yield null;
            }
            default -> null;
        };
    }

    /// Checks whether {@code (lx, ly)} falls on a table interior column divider line.
    @Nullable ColumnResizeState hitTestTableDivider(float lx, float ly) {
        var rootBlocks = layoutCache.rootBlocks();
        if (rootBlocks.isEmpty()) return null;
        double docY = ly - editor.paddingBlock() + editor.scrollTranslationY();
        int idx = Math.clamp(layoutCache.extentIndex().indexAt(Math.max(0d, docY)), 0, rootBlocks.size() - 1);
        var root = rootBlocks.get(idx);
        if (root instanceof LaidOutBlock.LaidOutTable table) {
            float top = (float) layoutCache.extentIndex().top(idx);
            if (docY >= top && docY <= top + table.height()) {
                float relX = lx - editor.columnOriginX();
                for (int c = 0; c < table.colX().length - 1; c++) {
                    float edge = table.colX()[c] + table.colW()[c];
                    if (Math.abs(relX - edge) <= RESIZE_HIT_RADIUS) {
                        return new ColumnResizeState(table.blockPath(), c, lx, table.width(), table.block().columnWeights());
                    }
                }
            }
        }
        return null;
    }

    /// Finds the table cell enclosing editor-local {@code (lx, ly)}, if any.
    @Nullable TableCellHit findTableCellHit(float lx, float ly) {
        var rootBlocks = layoutCache.rootBlocks();
        if (rootBlocks.isEmpty()) return null;
        double docY = ly - editor.paddingBlock() + editor.scrollTranslationY();
        int idx = Math.clamp(layoutCache.extentIndex().indexAt(Math.max(0d, docY)), 0, rootBlocks.size() - 1);
        var root = rootBlocks.get(idx);
        if (root instanceof LaidOutBlock.LaidOutTable table) {
            float relX = lx - editor.columnOriginX();
            float relY = (float) docY - (float) layoutCache.extentIndex().top(idx);
            for (var cell : table.cells()) {
                if (cell.rect().contains(relX, relY)) {
                    return new TableCellHit(table.blockPath(), cell.row(), cell.col());
                }
            }
        }
        return null;
    }

    /// Returns a task item only when its marker was hit.
    @Nullable LaidOutBlock.LaidOutText hitTaskCheckbox(float lx, float ly) {
        var rootBlocks = layoutCache.rootBlocks();
        if (rootBlocks.isEmpty()) return null;
        double docY = ly - editor.paddingBlock() + editor.scrollTranslationY();
        int idx = Math.clamp(layoutCache.extentIndex().indexAt(Math.max(0d, docY)), 0, rootBlocks.size() - 1);
        if (rootBlocks.get(idx) instanceof LaidOutBlock.LaidOutText text
                && text.marker() != null && text.marker().kind() == DocumentBlock.ListKind.TASK) {
            float bx = lx - editor.columnOriginX();
            float by = (float) docY - (float) layoutCache.extentIndex().top(idx);
            if (text.marker().checkboxRect().outset(3f, 3f).contains(bx, by)) {
                return text;
            }
        }
        return null;
    }

    /// Returns the hyperlink destination at the closest text position.
    @Nullable String linkAt(float lx, float ly) {
        @Nullable var hit = hitTestDocument(lx, ly);
        if (hit == null) return null;
        @Nullable var located = layoutCache.locate(hit.blockPath());
        if (located != null && located.block() instanceof LaidOutBlock.LaidOutText text) {
            for (var link : text.links()) {
                if (hit.inlineOffset() >= link.startUTF16() && hit.inlineOffset() <= link.endUTF16()) {
                    return link.href();
                }
            }
        }
        return null;
    }
}
