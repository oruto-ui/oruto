package org.glavo.oruto.widgets.document.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.print.PageMargins;
import org.glavo.oruto.print.PageSize;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.document.DocumentBlock;
import org.glavo.oruto.widgets.document.DocumentNodeId;
import org.glavo.oruto.widgets.document.DocumentPaginator;
import org.glavo.oruto.widgets.document.HeaderFooter;
import org.glavo.oruto.widgets.document.InlineNode;
import org.glavo.oruto.widgets.document.PageFragment;
import org.glavo.oruto.widgets.document.PageSetup;
import org.glavo.oruto.widgets.document.ParagraphStyle;
import org.glavo.oruto.widgets.document.RichDocument;
import org.glavo.oruto.widgets.document.TextMarkStyle;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verification suite for {@link DocumentPaginator} semantic fragmentation invariants.
@NotNullByDefault
final class DocumentPaginatorTest {
    /// Creates a deterministic headless environment with test fonts.
    private static Environment env() {
        return Themes.light().environment()
                .with(TextWidget.FONTS, DocumentTestFonts.chain())
                .with(Environment.LOCALE, Locale.ENGLISH);
    }

    /// Verifies every line 0..N-1 of a long paragraph appears exactly once in contiguous order with zero mid-line cuts.
    @Test void longParagraphSplitsStrictlyOnLineBoundariesWithNoMissingOrDuplicateLines() {
        var longText = "Semantic pagination keeps every single visual line completely intact across page breaks. ".repeat(70);
        var doc = RichDocument.of(DocumentBlock.ParagraphBlock.ofText(longText));
        var paged = DocumentPaginator.paginate(doc, PageSetup.DEFAULT, Themes.light(), env());
        assertTrue(paged.pageCount() >= 2, "Expected multi-page split");

        int expectedStart = 0;
        int totalLines = -1;
        for (var page : paged.pages()) {
            for (var frag : page.bodyFragments()) {
                if (frag instanceof PageFragment.TextFragment tf) {
                    if (totalLines < 0) totalLines = tf.source().layout().lines().size();
                    assertEquals(expectedStart, tf.firstLine(), "Lines must be strictly contiguous");
                    assertTrue(tf.endLine() > tf.firstLine());
                    expectedStart = tf.endLine();
                }
            }
        }
        assertEquals(totalLines, expectedStart, "Every line must appear exactly once");
    }

    /// Verifies orphan/widow rules prevent stranding a single line at page boundaries.
    @Test void orphansAndWidowsEnforcedAcrossBreak() {
        var blocks = new ArrayList<DocumentBlock>();
        // Fill most of page 1 leaving room for ~1 line before a multi-line paragraph.
        for (int i = 0; i < 31; i++) {
            blocks.add(DocumentBlock.ParagraphBlock.ofText("Spacer line " + i));
        }
        var target = new DocumentBlock.ParagraphBlock(
                DocumentNodeId.next(),
                List.of(new InlineNode.TextRun("Line content word ".repeat(35), TextMarkStyle.DEFAULT)),
                ParagraphStyle.DEFAULT.withWidowsAndOrphans(2, 2));
        blocks.add(target);
        var paged = DocumentPaginator.paginate(new RichDocument(0L, null, blocks), PageSetup.DEFAULT, Themes.light(), env());

        for (var page : paged.pages()) {
            for (var frag : page.bodyFragments()) {
                if (frag instanceof PageFragment.TextFragment tf && tf.blockId().equals(target.id())) {
                    int total = tf.source().layout().lines().size();
                    if (total >= 4) {
                        int count = tf.endLine() - tf.firstLine();
                        assertTrue(count >= 2, "Fragment violated orphans/widows minimum of 2 lines: " + count);
                    }
                }
            }
        }
    }

    /// Verifies keepWithNext keeps headings glued to the following paragraph instead of stranding at page bottom.
    @Test void keepWithNextPreventsStrandedHeading() {
        var blocks = new ArrayList<DocumentBlock>();
        for (int i = 0; i < 32; i++) {
            blocks.add(DocumentBlock.ParagraphBlock.ofText("Lead line " + i));
        }
        var heading = DocumentBlock.HeadingBlock.ofText(2, "Kept Heading");
        var body = DocumentBlock.ParagraphBlock.ofText("Opening paragraph immediately following heading. ".repeat(6));
        blocks.add(heading);
        blocks.add(body);

        var paged = DocumentPaginator.paginate(new RichDocument(0L, null, blocks), PageSetup.DEFAULT, Themes.light(), env());
        assertTrue(paged.pageCount() >= 2);

        int headingPage = -1;
        int bodyFirstPage = -1;
        for (var page : paged.pages()) {
            for (var frag : page.bodyFragments()) {
                if (frag.blockId().equals(heading.id())) headingPage = page.pageIndex();
                if (frag.blockId().equals(body.id()) && bodyFirstPage < 0) bodyFirstPage = page.pageIndex();
            }
        }
        assertEquals(bodyFirstPage, headingPage, "Heading with keepWithNext must share page with its body start");
    }

    /// Verifies explicit PageBreakBlock forces a fresh page and 2-column layout fills column 0 before column 1.
    @Test void explicitPageBreakAndTwoColumnFlow() {
        var doc = RichDocument.of(
                DocumentBlock.ParagraphBlock.ofText("Col 0. ".repeat(260)),
                DocumentBlock.PageBreakBlock.create(),
                DocumentBlock.ParagraphBlock.ofText("After forced break"));
        var twoCol = PageSetup.DEFAULT.withColumns(2, 24f, true);
        var paged = DocumentPaginator.paginate(doc, twoCol, Themes.light(), env());
        assertTrue(paged.pageCount() >= 2);

        var page0 = paged.pages().getFirst();
        assertTrue(page0.bodyFragments().stream().anyMatch(f -> f.bounds().x() > page0.contentRect().x() + 10f),
                "Expected column 1 fragment on page 0");

        var lastPage = paged.pages().getLast();
        assertTrue(lastPage.bodyFragments().stream().anyMatch(f -> f.blockId().equals(doc.blocks().getLast().id())));
    }

    /// Verifies a 40-row table splits cleanly across pages and repeats its header row on continuation pages.
    @Test void crossPageTableRepeatsHeaderAndKeepsAllRowsInOrder() {
        var rows = new ArrayList<DocumentBlock.TableRowNode>(40);
        for (int r = 0; r < 40; r++) {
            rows.add(new DocumentBlock.TableRowNode(DocumentNodeId.next(), r == 0, List.of(
                    new DocumentBlock.TableCellNode(DocumentNodeId.next(), 1, 1,
                            List.of(DocumentBlock.ParagraphBlock.ofText("Row " + r)),
                            null, DocumentBlock.CellVerticalAlign.TOP),
                    new DocumentBlock.TableCellNode(DocumentNodeId.next(), 1, 1,
                            List.of(DocumentBlock.ParagraphBlock.ofText("Value " + r)),
                            null, DocumentBlock.CellVerticalAlign.TOP))));
        }
        var table = new DocumentBlock.TableBlock(DocumentNodeId.next(), rows, List.of(1f, 1f), true, 1f, null);
        var paged = DocumentPaginator.paginate(RichDocument.of(table), PageSetup.DEFAULT, Themes.light(), env());
        assertTrue(paged.pageCount() >= 2);

        int expectedRow = 0;
        int sliceCount = 0;
        for (var page : paged.pages()) {
            for (var frag : page.bodyFragments()) {
                if (frag instanceof PageFragment.TableFragment tf) {
                    assertEquals(expectedRow, tf.firstRow());
                    assertEquals(sliceCount > 0, tf.repeatHeaderRow());
                    expectedRow = tf.endRow();
                    sliceCount++;
                }
            }
        }
        assertEquals(40, expectedRow);
    }

    /// Verifies floated images narrow overlapping text lines and oversized images terminate without looping.
    @Test void floatWrappingAndOversizedImageTerminationGuard() {
        var floatImg = new DocumentBlock.ImageBlock(
                DocumentNodeId.next(), new ImageResourceId(1L), 120f, 80f, null,
                DocumentBlock.ImageBlockAlign.FLOAT_START);
        var wrappedPara = DocumentBlock.ParagraphBlock.ofText("Wrapping words around a floated image block. ".repeat(20));
        var paged = DocumentPaginator.paginate(RichDocument.of(floatImg, wrappedPara), PageSetup.DEFAULT, Themes.light(), env());
        var firstText = paged.pages().getFirst().bodyFragments().stream()
                .filter(PageFragment.TextFragment.class::isInstance)
                .map(PageFragment.TextFragment.class::cast)
                .findFirst().orElseThrow();
        var lines = firstText.source().layout().lines();
        assertTrue(lines.size() > 2);
        assertTrue(lines.getFirst().bounds().x() > 10f, "First line should shift past FLOAT_START exclusion");

        // Oversized 2000px image must terminate cleanly on 1 page without infinite blank-page looping.
        var giant = new DocumentBlock.ImageBlock(
                DocumentNodeId.next(), new ImageResourceId(2L), 400f, 2000f, null,
                DocumentBlock.ImageBlockAlign.INLINE_CENTER);
        var giantPaged = DocumentPaginator.paginate(RichDocument.of(giant), PageSetup.DEFAULT, Themes.light(), env());
        assertEquals(1, giantPaged.pageCount());
    }

    /// Verifies Pass-2 dynamic headers/footers resolve PAGE_NUMBER/PAGE_COUNT and honor differentFirstPage.
    @Test void dynamicHeadersFootersAndDifferentFirstPage() {
        var doc = RichDocument.of(
                DocumentBlock.ParagraphBlock.ofText("Page 1"),
                DocumentBlock.PageBreakBlock.create(),
                DocumentBlock.ParagraphBlock.ofText("Page 2"),
                DocumentBlock.PageBreakBlock.create(),
                DocumentBlock.ParagraphBlock.ofText("Page 3"));
        var setup = PageSetup.DEFAULT
                .withPageSize(PageSize.A4)
                .withMargins(PageMargins.all(54f))
                .withHeaderFooter(
                        HeaderFooter.ofText("Header", TextAlign.START, true),
                        HeaderFooter.ofText("{page} / {count}", TextAlign.CENTER, true),
                        true);
        var paged = DocumentPaginator.paginate(doc, setup, Themes.light(), env());
        assertEquals(3, paged.pageCount());
        assertTrue(paged.pages().get(0).footerFragments().isEmpty(), "First page must suppress footer");
        assertFalse(paged.pages().get(1).footerFragments().isEmpty());
        assertFalse(paged.pages().get(2).footerFragments().isEmpty());

        var f1 = (PageFragment.TextFragment) paged.pages().get(1).footerFragments().getFirst();
        var f2 = (PageFragment.TextFragment) paged.pages().get(2).footerFragments().getFirst();
        assertEquals("2 / 3".length(), f1.source().layout().lines().getFirst().endUTF16());
        assertEquals("3 / 3".length(), f2.source().layout().lines().getFirst().endUTF16());
        assertEquals(2, paged.pages().get(1).pageIndex() + 1);
        assertEquals(3, paged.pages().get(1).pageCount());
        assertEquals(3, paged.pages().get(2).pageIndex() + 1);
    }
}
