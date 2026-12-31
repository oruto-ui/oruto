package org.glavo.oruto.widgets.document.tests;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.widgets.document.DocumentBlock;
import org.glavo.oruto.widgets.document.DocumentNodeId;
import org.glavo.oruto.widgets.document.InlineNode;
import org.glavo.oruto.widgets.document.ParagraphStyle;
import org.glavo.oruto.widgets.document.RichDocument;
import org.glavo.oruto.widgets.document.TextMarkStyle;
import org.glavo.oruto.widgets.document.codec.DocumentHTMLCodec;
import org.glavo.oruto.widgets.document.codec.DocumentMarkdownCodec;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Round-trip and security sanitization tests for {@link DocumentHTMLCodec} and {@link DocumentMarkdownCodec}.
@NotNullByDefault
final class DocumentCodecsTest {
    /// Verifies HTML encode/decode preserves headings, inline marks, ruby, colors, lists, code, and merged tables.
    @Test void htmlRoundTripAndSanitization() {
        var richMarks = TextMarkStyle.builder()
                .bold(true)
                .italic(true)
                .foreground(Color.srgb8(0x11, 0x22, 0x33, 255))
                .linkHref("https://example.org/docs")
                .build();
        var rubyMark = TextMarkStyle.DEFAULT.withRubyText("かんじ");
        var table = new DocumentBlock.TableBlock(
                DocumentNodeId.next(),
                List.of(
                        new DocumentBlock.TableRowNode(DocumentNodeId.next(), true, List.of(
                                new DocumentBlock.TableCellNode(DocumentNodeId.next(), 2, 1,
                                        List.of(DocumentBlock.ParagraphBlock.ofText("Span")),
                                        null, DocumentBlock.CellVerticalAlign.TOP))),
                        new DocumentBlock.TableRowNode(DocumentNodeId.next(), false, List.of(
                                new DocumentBlock.TableCellNode(DocumentNodeId.next(), 1, 1,
                                        List.of(DocumentBlock.ParagraphBlock.ofText("A")),
                                        null, DocumentBlock.CellVerticalAlign.TOP),
                                new DocumentBlock.TableCellNode(DocumentNodeId.next(), 1, 1,
                                        List.of(DocumentBlock.ParagraphBlock.ofText("B")),
                                        null, DocumentBlock.CellVerticalAlign.TOP)))),
                List.of(1f, 1f), true, 1f, null);
        var original = RichDocument.of(
                DocumentBlock.HeadingBlock.ofText(2, "Spec"),
                new DocumentBlock.ParagraphBlock(DocumentNodeId.next(), List.of(
                        new InlineNode.TextRun("Rich", richMarks),
                        new InlineNode.TextRun(" ", TextMarkStyle.DEFAULT),
                        new InlineNode.TextRun("漢字", rubyMark),
                        InlineNode.InlineBreak.INSTANCE,
                        new InlineNode.InlineField(InlineNode.FieldKind.PAGE_NUMBER, TextMarkStyle.DEFAULT)),
                        ParagraphStyle.DEFAULT),
                DocumentBlock.ListItemBlock.ofText(DocumentBlock.ListKind.TASK, 0, true, "Done"),
                DocumentBlock.ListItemBlock.ofText(DocumentBlock.ListKind.BULLET, 1, false, "Sub"),
                new DocumentBlock.CodeBlock(DocumentNodeId.next(), "java", "int x = 1 < 2;", ParagraphStyle.DEFAULT),
                DocumentBlock.HorizontalRuleBlock.create(),
                DocumentBlock.PageBreakBlock.create(),
                table);

        String html = DocumentHTMLCodec.encode(original);
        var decoded = DocumentHTMLCodec.decode(html);
        assertEquals(original.blocks().size(), decoded.blocks().size());
        assertInstanceOf(DocumentBlock.HeadingBlock.class, decoded.blocks().get(0));
        assertEquals(2, ((DocumentBlock.HeadingBlock) decoded.blocks().get(0)).level());

        var para = (DocumentBlock.ParagraphBlock) decoded.blocks().get(1);
        var run0 = (InlineNode.TextRun) para.inlines().get(0);
        assertTrue(run0.marks().bold());
        assertTrue(run0.marks().italic());
        assertEquals("https://example.org/docs", run0.marks().linkHref());
        assertEquals(Color.srgb8(0x11, 0x22, 0x33, 255).toRGBA8(), run0.marks().foreground().toRGBA8());

        var rubyRun = (InlineNode.TextRun) para.inlines().get(2);
        assertEquals("漢字", rubyRun.text());
        assertEquals("かんじ", rubyRun.marks().rubyText());

        var task = (DocumentBlock.ListItemBlock) decoded.blocks().get(2);
        assertEquals(DocumentBlock.ListKind.TASK, task.kind());
        assertTrue(task.checked());

        var code = (DocumentBlock.CodeBlock) decoded.blocks().get(4);
        assertEquals("java", code.language());
        assertEquals("int x = 1 < 2;", code.code());

        assertInstanceOf(DocumentBlock.HorizontalRuleBlock.class, decoded.blocks().get(5));
        assertInstanceOf(DocumentBlock.PageBreakBlock.class, decoded.blocks().get(6));

        var decodedTable = (DocumentBlock.TableBlock) decoded.blocks().get(7);
        assertEquals(2, decodedTable.rows().get(0).cells().get(0).colSpan());
        assertEquals(2, decodedTable.columnCount());
    }

    /// Verifies browser StartFragment wrappers, inline rgb() CSS, and javascript: URI sanitization.
    @Test void htmlHandlesClipboardWrapperAndRejectsUnsafeSchemes() {
        String clipboard = """
                <html><body><!--StartFragment-->
                <p><span style="font-weight:700;color:rgb(255, 0, 128)">Bold</span>
                <a href="javascript:alert(1)">Unsafe</a>
                <a href="https://example.com">Safe</a></p>
                <!--EndFragment--></body></html>""";
        var doc = DocumentHTMLCodec.decode(clipboard);
        var para = (DocumentBlock.ParagraphBlock) doc.blocks().getFirst();
        var boldRun = (InlineNode.TextRun) para.inlines().getFirst();
        assertTrue(boldRun.marks().bold());
        assertEquals(Color.srgb8(255, 0, 128, 255).toRGBA8(), boldRun.marks().foreground().toRGBA8());

        for (var node : para.inlines()) {
            if (node instanceof InlineNode.TextRun run && run.text().contains("Unsafe")) {
                assertNull(run.marks().linkHref());
            }
            if (node instanceof InlineNode.TextRun run && run.text().contains("Safe")) {
                assertEquals("https://example.com", run.marks().linkHref());
            }
        }
        assertNull(DocumentHTMLCodec.sanitizeHref("javascript:void(0)"));
        assertNull(DocumentHTMLCodec.sanitizeHref("data:text/html,<script>"));
        assertEquals("https://oruto.dev", DocumentHTMLCodec.sanitizeHref("https://oruto.dev"));
        assertEquals("#section-1", DocumentHTMLCodec.sanitizeHref("#section-1"));
    }

    /// Verifies GFM Markdown encode/decode round-trips headings, lists, quotes, code blocks, and tables.
    @Test void markdownRoundTripCoversGFMSubset() {
        String md = """
                # Overview

                Text with **bold**, *italic*, ~~strike~~, `code`, and [link](https://example.com).

                - [x] Ship model
                - [ ] Ship editor

                > Quoted line

                ```java
                System.out.println("ok");
                ```

                | Name | Value |
                | --- | --- |
                | FPS | 120 |

                ---""";
        var doc = DocumentMarkdownCodec.decode(md);
        assertEquals(8, doc.blocks().size());
        assertInstanceOf(DocumentBlock.HeadingBlock.class, doc.blocks().get(0));
        assertInstanceOf(DocumentBlock.ParagraphBlock.class, doc.blocks().get(1));
        var task0 = (DocumentBlock.ListItemBlock) doc.blocks().get(2);
        assertEquals(DocumentBlock.ListKind.TASK, task0.kind());
        assertTrue(task0.checked());
        var task1 = (DocumentBlock.ListItemBlock) doc.blocks().get(3);
        assertFalse(task1.checked());
        assertInstanceOf(DocumentBlock.BlockquoteBlock.class, doc.blocks().get(4));
        var code = (DocumentBlock.CodeBlock) doc.blocks().get(5);
        assertEquals("java", code.language());
        assertTrue(code.code().contains("println"));
        var table = (DocumentBlock.TableBlock) doc.blocks().get(6);
        assertEquals(2, table.rows().size());
        assertEquals(2, table.columnCount());
        assertInstanceOf(DocumentBlock.HorizontalRuleBlock.class, doc.blocks().get(7));

        String encoded = DocumentMarkdownCodec.encode(doc);
        assertTrue(encoded.contains("# Overview"));
        assertTrue(encoded.contains("- [x] Ship model"));
        assertTrue(encoded.contains("| Name | Value |"));
        assertTrue(encoded.contains("```java"));
    }
}
