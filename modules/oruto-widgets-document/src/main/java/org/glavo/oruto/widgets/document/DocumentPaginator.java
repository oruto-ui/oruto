package org.glavo.oruto.widgets.document;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.text.LineExclusion;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Semantic multi-page fragmentation engine slicing a {@link RichDocument} strictly along line and row boundaries.
///
/// Enforces widow/orphan control, {@code keepLinesTogether}, {@code keepWithNext}, explicit page breaks,
/// multi-column flow ({@code 1..4}), cross-page repeating table headers, float {@link LineExclusion} wrapping,
/// and dynamic Pass-2 header/footer field resolution with a strict anti-infinite-loop termination guarantee.
@NotNullByDefault
public final class DocumentPaginator {
    /// Mutable page bucket accumulating body fragments during Pass 1.
    private static final class PageDraft {
        /// Fragments placed on this page.
        final List<PageFragment> body = new ArrayList<>();
        /// Whether any visible content has been committed to this page.
        boolean hasContent;
    }

    /// Active float obstacle recorded in column-local coordinates.
    private record ActiveFloat(DocumentBlock.ImageBlockAlign align, float topY, float bottomY, float width) {}

    /// Pagination cursor state spanning pages and columns.
    private static final class Cursor {
        /// Active page list.
        final List<PageDraft> pages = new ArrayList<>();
        /// Active page setup.
        final PageSetup setup;
        /// Zero-based current page index.
        int pageIndex;
        /// Zero-based current column index (`0..columnCount-1`).
        int colIndex;
        /// Vertical pen offset inside the current column body rect.
        float y;
        /// Active float obstacles inside the current column.
        final List<ActiveFloat> floats = new ArrayList<>();

        /// Starts at page 0, column 0, top of column.
        Cursor(PageSetup setup) {
            this.setup = setup;
            this.pages.add(new PageDraft());
        }

        /// Returns current page draft.
        PageDraft currentPage() { return pages.get(pageIndex); }

        /// Returns body rect of the current page.
        Rect bodyRect() { return setup.bodyRectPx(pageIndex); }

        /// Returns active column rect.
        Rect colRect() { return setup.columnRectPx(bodyRect(), colIndex); }

        /// Returns remaining vertical space inside the current column.
        float remaining() { return Math.max(0f, bodyRect().height() - y); }

        /// Advances to the next column or next page.
        void advanceColumn() {
            floats.clear();
            if (colIndex + 1 < setup.columnCount()) {
                colIndex++;
                y = 0f;
            } else {
                advancePage();
            }
        }

        /// Advances immediately to column 0 of a new page.
        void advancePage() {
            floats.clear();
            pageIndex++;
            colIndex = 0;
            y = 0f;
            pages.add(new PageDraft());
        }

        /// Converts active float obstacles into {@link LineExclusion}s translated relative to {@code blockTopY}.
        List<LineExclusion> exclusionsAt(float blockTopY, float colWidth, float startIndent, float endIndent) {
            if (floats.isEmpty()) return List.of();
            var list = new ArrayList<LineExclusion>(floats.size());
            float avail = Math.max(24f, colWidth - startIndent - endIndent);
            for (var f : floats) {
                if (f.bottomY() <= blockTopY + 0.5f) continue;
                float relTop = f.topY() - blockTopY;
                float exclW = Math.min(avail * 0.75f, f.width() + 12f);
                float inlineStart = f.align() == DocumentBlock.ImageBlockAlign.FLOAT_START
                        ? 0f : Math.max(0f, avail - exclW);
                list.add(new LineExclusion(inlineStart, relTop, exclW, f.bottomY() - f.topY()));
            }
            return list;
        }
    }

    /// Utility container only.
    private DocumentPaginator() {}

    /// Paginates {@code document} according to {@code setup}, {@code theme}, and {@code env}.
    public static PaginatedDocument paginate(
            RichDocument document, PageSetup setup, Theme theme, Environment env) {
        return paginate(document, setup, theme, env, null, null);
    }

    /// Paginates {@code document}, optionally injecting a transient IME preedit into the active leaf block.
    static PaginatedDocument paginate(
            RichDocument document, PageSetup setup, Theme theme, Environment env,
            @Nullable DocumentBlockLayouter.ActivePreedit preedit) {
        return paginate(document, setup, theme, env, preedit, null);
    }

    /// Paginates {@code document} using an optional shared {@link org.glavo.oruto.text.TextLayoutEngine}.
    static PaginatedDocument paginate(
            RichDocument document, PageSetup setup, Theme theme, Environment env,
            @Nullable DocumentBlockLayouter.ActivePreedit preedit,
            @Nullable org.glavo.oruto.text.TextLayoutEngine engine) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(setup, "setup");
        Objects.requireNonNull(theme, "theme");
        Objects.requireNonNull(env, "env");

        var layouter = engine != null ? new DocumentBlockLayouter(engine) : new DocumentBlockLayouter();
        var cursor = new Cursor(setup);
        var blocks = document.blocks();
        var ordinals = computeOrdinals(blocks);

        for (int i = 0; i < blocks.size(); i++) {
            var block = blocks.get(i);
            int[] path = new int[]{i};
            var colRect = cursor.colRect();

            // Explicit page break block.
            if (block instanceof DocumentBlock.PageBreakBlock) {
                if (cursor.y > 0f || cursor.colIndex > 0 || cursor.currentPage().hasContent) {
                    cursor.advancePage();
                }
                continue;
            }

            // Style-driven pageBreakBefore.
            if (block instanceof DocumentBlock.TextContainerBlock tc && tc.style().pageBreakBefore()
                    && (cursor.y > 0f || cursor.colIndex > 0)) {
                cursor.advancePage();
                colRect = cursor.colRect();
            }

            if (block instanceof DocumentBlock.ImageBlock img) {
                placeImage(img, path, layouter, cursor, theme, env, document.revision(), preedit);
                continue;
            }

            if (block instanceof DocumentBlock.HorizontalRuleBlock rule) {
                float h = 20f;
                if (h > cursor.remaining() && cursor.y > 0f) {
                    cursor.advanceColumn();
                    colRect = cursor.colRect();
                }
                var laid = (LaidOutBlock.LaidOutRule) layouter.layout(
                        rule, path, colRect.width(), theme, env, document.revision(), null,
                        FieldResolver.PAGELESS, null, List.of());
                cursor.currentPage().body.add(new PageFragment.RuleFragment(
                        laid, new Rect(colRect.x(), colRect.y() + cursor.y, colRect.width(), h)));
                cursor.y += h;
                cursor.currentPage().hasContent = true;
                continue;
            }

            if (block instanceof DocumentBlock.TextContainerBlock tc) {
                placeTextBlock(tc, path, ordinals[i], i + 1 < blocks.size() ? blocks.get(i + 1) : null,
                        layouter, cursor, theme, env, document, preedit);
                continue;
            }

            if (block instanceof DocumentBlock.CodeBlock code) {
                placeCodeBlock(code, path, layouter, cursor, theme, env, document, preedit);
                continue;
            }

            if (block instanceof DocumentBlock.BlockquoteBlock quote) {
                var laid = (LaidOutBlock.LaidOutBlockquote) layouter.layout(
                        quote, path, colRect.width(), theme, env, document.revision(), null,
                        FieldResolver.PAGELESS, preedit, List.of());
                if (laid.height() > cursor.remaining() && cursor.y > 0f) {
                    cursor.advanceColumn();
                    colRect = cursor.colRect();
                }
                var children = new ArrayList<PageFragment>(laid.children().size());
                for (int ci = 0; ci < laid.children().size(); ci++) {
                    var child = laid.children().get(ci);
                    var cRect = new Rect(colRect.x() + laid.indentX(),
                            colRect.y() + cursor.y + laid.childY()[ci],
                            child.width(), child.height());
                    children.add(wrapUnfragmented(child, cRect));
                }
                cursor.currentPage().body.add(new PageFragment.BlockquoteFragment(
                        laid, children, new Rect(colRect.x(), colRect.y() + cursor.y, colRect.width(), laid.height())));
                cursor.y += laid.height();
                cursor.currentPage().hasContent = true;
                continue;
            }

            if (block instanceof DocumentBlock.TableBlock table) {
                placeTable(table, path, layouter, cursor, theme, env, document, preedit);
            }
        }

        // Pass 2: resolve headers and footers with final page count.
        int totalPages = cursor.pages.size();
        var pageSize = new Size(setup.pageWidthPx(), setup.pageHeightPx());
        var contentRect = setup.contentRectPx();
        var today = LocalDate.now();
        var finalPages = new ArrayList<DocumentPage>(totalPages);
        for (int p = 0; p < totalPages; p++) {
            boolean suppressHF = setup.differentFirstPage() && p == 0;
            var resolver = new FieldResolver(p + 1, totalPages, document.title(), today);
            var headerFrags = (!suppressHF && setup.header() != null)
                    ? layoutHeaderFooter(setup.header(), contentRect.x(), contentRect.y(), contentRect.width(),
                    layouter, theme, env, document.revision(), resolver)
                    : List.<PageFragment>of();
            var footerFrags = (!suppressHF && setup.footer() != null)
                    ? layoutHeaderFooter(setup.footer(), contentRect.x(),
                    contentRect.maxY() - setup.footer().reservedHeight() + 6f, contentRect.width(),
                    layouter, theme, env, document.revision(), resolver)
                    : List.<PageFragment>of();
            finalPages.add(new DocumentPage(
                    p, totalPages, pageSize, contentRect,
                    headerFrags, cursor.pages.get(p).body, footerFrags));
        }
        return new PaginatedDocument(document.revision(), setup, finalPages);
    }

    /// Places and semantically fragments a {@link DocumentBlock.TextContainerBlock} honoring widows, orphans,
    /// {@code keepLinesTogether}, {@code keepWithNext}, and active float {@link LineExclusion}s.
    private static void placeTextBlock(
            DocumentBlock.TextContainerBlock block, int[] path, @Nullable String ordinal,
            @Nullable DocumentBlock nextBlock,
            DocumentBlockLayouter layouter, Cursor cursor, Theme theme, Environment env,
            RichDocument document, @Nullable DocumentBlockLayouter.ActivePreedit preedit
    ) {
        var style = block.style();
        var colRect = cursor.colRect();
        var exclusions = cursor.exclusionsAt(cursor.y, colRect.width(), style.startIndent(), style.endIndent());
        var laid = (LaidOutBlock.LaidOutText) layouter.layout(
                block, path, colRect.width(), theme, env, document.revision(), ordinal,
                FieldResolver.PAGELESS, preedit, exclusions);

        var lines = laid.layout().lines();
        int totalLines = lines.size();
        if (totalLines == 0) return;

        // keepWithNext: ensure heading/caption stays glued to the opening lines of the following block.
        if (style.keepWithNext() && nextBlock != null && cursor.y > 0f) {
            float nextMinH = estimateNextBlockMinHeight(nextBlock, colRect.width(), layouter, theme, env, document.revision());
            if (laid.height() + nextMinH > cursor.remaining()) {
                cursor.advanceColumn();
                colRect = cursor.colRect();
                exclusions = cursor.exclusionsAt(cursor.y, colRect.width(), style.startIndent(), style.endIndent());
                laid = (LaidOutBlock.LaidOutText) layouter.layout(
                        block, path, colRect.width(), theme, env, document.revision(), ordinal,
                        FieldResolver.PAGELESS, preedit, exclusions);
                lines = laid.layout().lines();
                totalLines = lines.size();
            }
        }

        // keepLinesTogether: push entire block when it fits cleanly on an empty column.
        if (style.keepLinesTogether() && laid.height() > cursor.remaining() && cursor.y > 0f
                && laid.height() <= cursor.bodyRect().height()) {
            cursor.advanceColumn();
            colRect = cursor.colRect();
        }

        int startLine = 0;
        boolean firstFragment = true;
        while (startLine < totalLines) {
            colRect = cursor.colRect();
            float remaining = cursor.remaining();
            float topPad = firstFragment ? style.spaceBefore() : 0f;
            float baseLineTop = lines.get(startLine).bounds().y();
            int fitCount = 0;
            while (startLine + fitCount < totalLines) {
                float bottom = lines.get(startLine + fitCount).bounds().maxY() - baseLineTop;
                float trailing = (startLine + fitCount + 1 == totalLines) ? style.spaceAfter() : 0f;
                if (topPad + bottom + trailing <= remaining + 0.5f) {
                    fitCount++;
                } else {
                    break;
                }
            }

            int linesLeft = totalLines - startLine;
            // Enforce orphans/widows when splitting across columns or pages.
            if (fitCount < linesLeft) {
                int orphans = Math.min(style.orphans(), linesLeft);
                int widows = Math.min(style.widows(), linesLeft);
                if (fitCount < orphans && cursor.y > 0f) {
                    cursor.advanceColumn();
                    continue;
                }
                if (linesLeft - fitCount < widows) {
                    int adjusted = linesLeft - widows;
                    if (adjusted >= orphans) {
                        fitCount = adjusted;
                    } else if (cursor.y > 0f) {
                        cursor.advanceColumn();
                        continue;
                    }
                }
                if (fitCount == 0) {
                    if (cursor.y > 0f) {
                        cursor.advanceColumn();
                        continue;
                    }
                    // Termination guard: force at least one line onto an empty column.
                    fitCount = 1;
                }
            }

            int endLine = startLine + fitCount;
            float sliceH = topPad + (lines.get(endLine - 1).bounds().maxY() - baseLineTop)
                    + (endLine == totalLines ? style.spaceAfter() : 0f);
            var bounds = new Rect(colRect.x(), colRect.y() + cursor.y, colRect.width(), Math.max(1f, sliceH));
            cursor.currentPage().body.add(new PageFragment.TextFragment(
                    laid, startLine, endLine, bounds, topPad - baseLineTop, firstFragment));
            cursor.y += sliceH;
            cursor.currentPage().hasContent = true;
            startLine = endLine;
            firstFragment = false;
            if (startLine < totalLines) {
                cursor.advanceColumn();
            }
        }
    }

    /// Places and line-fragments a fenced code block without slicing mid-line.
    private static void placeCodeBlock(
            DocumentBlock.CodeBlock code, int[] path, DocumentBlockLayouter layouter,
            Cursor cursor, Theme theme, Environment env, RichDocument document,
            @Nullable DocumentBlockLayouter.ActivePreedit preedit
    ) {
        var colRect = cursor.colRect();
        var laid = (LaidOutBlock.LaidOutCode) layouter.layout(
                code, path, colRect.width(), theme, env, document.revision(), null,
                FieldResolver.PAGELESS, preedit, List.of());
        var lines = laid.layout().lines();
        int startLine = 0;
        while (startLine < lines.size()) {
            colRect = cursor.colRect();
            float baseTop = lines.get(startLine).bounds().y();
            float pad = DocumentBlockLayouter.CODE_PAD_Y * 2f + code.style().spaceBefore() + code.style().spaceAfter();
            int fit = 0;
            while (startLine + fit < lines.size()) {
                float h = (lines.get(startLine + fit).bounds().maxY() - baseTop) + pad;
                if (h <= cursor.remaining() + 0.5f) fit++;
                else break;
            }
            if (fit == 0) {
                if (cursor.y > 0f) {
                    cursor.advanceColumn();
                    continue;
                }
                fit = 1;
            }
            int endLine = startLine + fit;
            float sliceH = (lines.get(endLine - 1).bounds().maxY() - baseTop) + pad;
            cursor.currentPage().body.add(new PageFragment.CodeFragment(
                    laid, startLine, endLine,
                    new Rect(colRect.x(), colRect.y() + cursor.y, colRect.width(), sliceH),
                    -baseTop));
            cursor.y += sliceH;
            cursor.currentPage().hasContent = true;
            startLine = endLine;
            if (startLine < lines.size()) cursor.advanceColumn();
        }
    }

    /// Places a table block splitting strictly between rows and repeating row 0 headers when enabled.
    private static void placeTable(
            DocumentBlock.TableBlock table, int[] path, DocumentBlockLayouter layouter,
            Cursor cursor, Theme theme, Environment env, RichDocument document,
            @Nullable DocumentBlockLayouter.ActivePreedit preedit
    ) {
        var colRect = cursor.colRect();
        var laid = (LaidOutBlock.LaidOutTable) layouter.layout(
                table, path, colRect.width(), theme, env, document.revision(), null,
                FieldResolver.PAGELESS, preedit, List.of());
        int rowCount = laid.rowH().length;
        boolean repeatHeader = table.repeatHeaderRow() && rowCount > 1 && table.rows().getFirst().header();
        float headerH = repeatHeader ? laid.rowH()[0] : 0f;

        int rowStart = 0;
        int sliceIdx = 0;
        while (rowStart < rowCount) {
            colRect = cursor.colRect();
            float reserved = (sliceIdx > 0 && repeatHeader) ? headerH : 0f;
            float available = cursor.remaining() - reserved;
            int rowEnd = rowStart;
            float accumulated = 0f;
            while (rowEnd < rowCount) {
                // Keep rowSpan groups together when advancing rows.
                int groupEnd = Math.max(rowEnd + 1, maxRowSpanEnd(laid, rowEnd));
                float groupH = 0f;
                for (int r = rowEnd; r < groupEnd && r < rowCount; r++) groupH += laid.rowH()[r];
                if (accumulated + groupH <= available + 0.5f) {
                    accumulated += groupH;
                    rowEnd = groupEnd;
                } else {
                    break;
                }
            }
            if (rowEnd == rowStart) {
                if (cursor.y > 0f) {
                    cursor.advanceColumn();
                    continue;
                }
                // Termination guard: force at least one row group onto an empty column.
                rowEnd = Math.min(rowCount, Math.max(rowStart + 1, maxRowSpanEnd(laid, rowStart)));
                for (int r = rowStart; r < rowEnd; r++) accumulated += laid.rowH()[r];
            }
            float sliceH = reserved + accumulated;
            cursor.currentPage().body.add(new PageFragment.TableFragment(
                    laid, rowStart, rowEnd, sliceIdx > 0 && repeatHeader,
                    new Rect(colRect.x(), colRect.y() + cursor.y, colRect.width(), sliceH)));
            cursor.y += sliceH;
            cursor.currentPage().hasContent = true;
            rowStart = rowEnd;
            sliceIdx++;
            if (rowStart < rowCount) cursor.advanceColumn();
        }
    }

    /// Places an inline/centered, full-width, or floated image block with anti-loop termination guard.
    private static void placeImage(
            DocumentBlock.ImageBlock img, int[] path, DocumentBlockLayouter layouter,
            Cursor cursor, Theme theme, Environment env, long revision,
            @Nullable DocumentBlockLayouter.ActivePreedit preedit
    ) {
        var colRect = cursor.colRect();
        var laid = (LaidOutBlock.LaidOutImage) layouter.layout(
                img, path, colRect.width(), theme, env, revision, null,
                FieldResolver.PAGELESS, preedit, List.of());
        if (laid.height() > cursor.remaining() && cursor.y > 0f) {
            cursor.advanceColumn();
            colRect = cursor.colRect();
        }
        var rect = new Rect(colRect.x(), colRect.y() + cursor.y, colRect.width(), laid.height());
        cursor.currentPage().body.add(new PageFragment.ImageFragment(laid, rect));
        cursor.currentPage().hasContent = true;
        if (img.align() == DocumentBlock.ImageBlockAlign.FLOAT_START
                || img.align() == DocumentBlock.ImageBlockAlign.FLOAT_END) {
            cursor.floats.add(new ActiveFloat(img.align(), cursor.y, cursor.y + laid.height(), laid.imageRect().width()));
        } else {
            cursor.y += laid.height();
        }
    }

    /// Returns exclusive end row covered by any cell starting at {@code rowIdx} with {@code rowSpan > 1}.
    private static int maxRowSpanEnd(LaidOutBlock.LaidOutTable table, int rowIdx) {
        int end = rowIdx + 1;
        for (var cell : table.cells()) {
            if (cell.row() == rowIdx && cell.rowSpan() > 1) {
                end = Math.max(end, cell.row() + cell.rowSpan());
            }
        }
        return end;
    }

    /// Estimates the minimum starting height required by the next block for {@code keepWithNext} lookahead.
    private static float estimateNextBlockMinHeight(
            DocumentBlock next, float colWidth, DocumentBlockLayouter layouter,
            Theme theme, Environment env, long revision
    ) {
        return switch (next) {
            case DocumentBlock.TextContainerBlock tc -> {
                var laid = (LaidOutBlock.LaidOutText) layouter.layout(
                        tc, new int[]{0}, colWidth, theme, env, revision, null,
                        FieldResolver.PAGELESS, null, List.of());
                var lines = laid.layout().lines();
                int req = Math.min(tc.style().orphans(), lines.size());
                yield req == 0 ? 0f : tc.style().spaceBefore() + lines.get(req - 1).bounds().maxY();
            }
            case DocumentBlock.TableBlock table -> {
                var laid = (LaidOutBlock.LaidOutTable) layouter.layout(
                        table, new int[]{0}, colWidth, theme, env, revision, null,
                        FieldResolver.PAGELESS, null, List.of());
                int rows = Math.min(2, laid.rowH().length);
                float sum = 0f;
                for (int r = 0; r < rows; r++) sum += laid.rowH()[r];
                yield sum;
            }
            case DocumentBlock.ImageBlock img -> Math.min(img.height(), colWidth);
            default -> 24f;
        };
    }

    /// Shapes header or footer template blocks using resolved page fields.
    private static List<PageFragment> layoutHeaderFooter(
            HeaderFooter template, float x, float y, float width,
            DocumentBlockLayouter layouter, Theme theme, Environment env, long revision, FieldResolver fields
    ) {
        var out = new ArrayList<PageFragment>(template.blocks().size());
        float cy = y;
        for (int i = 0; i < template.blocks().size(); i++) {
            var laid = layouter.layout(
                    template.blocks().get(i), new int[]{i}, width, theme, env, revision, null, fields, null, List.of());
            out.add(wrapUnfragmented(laid, new Rect(x, cy, width, laid.height())));
            cy += laid.height();
        }
        return out;
    }

    /// Wraps a laid-out block directly as an unsplit {@link PageFragment}.
    private static PageFragment wrapUnfragmented(LaidOutBlock block, Rect rect) {
        return switch (block) {
            case LaidOutBlock.LaidOutText t -> new PageFragment.TextFragment(t, 0, t.layout().lines().size(), rect, 0f, true);
            case LaidOutBlock.LaidOutCode c -> new PageFragment.CodeFragment(c, 0, c.layout().lines().size(), rect, 0f);
            case LaidOutBlock.LaidOutTable tb -> new PageFragment.TableFragment(tb, 0, tb.rowH().length, false, rect);
            case LaidOutBlock.LaidOutImage im -> new PageFragment.ImageFragment(im, rect);
            case LaidOutBlock.LaidOutRule r -> new PageFragment.RuleFragment(r, rect);
            case LaidOutBlock.LaidOutBlockquote q -> new PageFragment.BlockquoteFragment(q, List.of(), rect);
            case LaidOutBlock.LaidOutPageBreak _ -> new PageFragment.RuleFragment(
                    new LaidOutBlock.LaidOutRule(block.id(), block.blockPath(), rect.width(), 0f), rect);
        };
    }

    /// Computes ordered-list ordinal strings across root-level blocks.
    private static @Nullable String[] computeOrdinals(List<DocumentBlock> blocks) {
        var result = new @Nullable String[blocks.size()];
        int[] counters = new int[9];
        for (int i = 0; i < blocks.size(); i++) {
            if (blocks.get(i) instanceof DocumentBlock.ListItemBlock li) {
                if (li.kind() == DocumentBlock.ListKind.ORDERED) {
                    int lvl = li.indentLevel();
                    counters[lvl]++;
                    for (int d = lvl + 1; d < counters.length; d++) counters[d] = 0;
                    result[i] = DocumentBlockLayouter.formatOrdinal(counters[lvl], lvl);
                } else {
                    Arrays.fill(counters, li.indentLevel(), counters.length, 0);
                }
            } else {
                Arrays.fill(counters, 0);
            }
        }
        return result;
    }
}
