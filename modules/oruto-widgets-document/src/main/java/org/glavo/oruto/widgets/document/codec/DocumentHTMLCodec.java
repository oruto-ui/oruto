package org.glavo.oruto.widgets.document.codec;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.widgets.document.DocumentBlock;
import org.glavo.oruto.widgets.document.DocumentSelection;
import org.glavo.oruto.widgets.document.InlineNode;
import org.glavo.oruto.widgets.document.ParagraphStyle;
import org.glavo.oruto.widgets.document.RichDocument;
import org.glavo.oruto.widgets.document.TextMarkStyle;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Pure-Java, zero-reflection HTML fragment encoder and tolerant decoder for {@link RichDocument}.
///
/// Designed for lossless {@code DataTransfer.TEXT_HTML} clipboard interoperability with browsers, Word,
/// Google Docs, and Notion while sanitizing unsafe URI schemes such as {@code javascript:}.
@NotNullByDefault
public final class DocumentHTMLCodec {
    /// Utility container only.
    private DocumentHTMLCodec() {}

    /// Encodes an entire {@link RichDocument} into a clean HTML5 fragment.
    public static String encode(RichDocument document) {
        Objects.requireNonNull(document, "document");
        var sb = new StringBuilder();
        encodeBlocks(document.blocks(), sb);
        return sb.toString();
    }

    /// Encodes the content covered by {@code selection} into an HTML5 fragment preserving inline marks.
    public static String encodeSelection(RichDocument document, DocumentSelection selection) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(selection, "selection");
        if (selection.isCollapsed()) return "";
        var start = document.clampPosition(selection.start(document));
        var end = document.clampPosition(selection.end(document));
        var sb = new StringBuilder();
        var paths = document.linearEditablePaths();
        for (int[] path : paths) {
            var block = document.blockAt(path);
            int cmpS = comparePathArrays(path, start.blockPath());
            int cmpE = comparePathArrays(path, end.blockPath());
            if (cmpS < 0) continue;
            if (cmpE > 0) break;
            if (block instanceof DocumentBlock.TextContainerBlock tc) {
                int len = InlineNode.totalLength(tc.inlines());
                int lo = cmpS == 0 ? start.inlineOffset() : 0;
                int hi = cmpE == 0 ? end.inlineOffset() : len;
                var slice = InlineNode.slice(tc.inlines(), lo, hi);
                sb.append("<p>");
                encodeInlines(slice, sb);
                sb.append("</p>");
            } else if (block instanceof DocumentBlock.CodeBlock code) {
                String text = code.code();
                int lo = cmpS == 0 ? Math.clamp(start.inlineOffset(), 0, text.length()) : 0;
                int hi = cmpE == 0 ? Math.clamp(end.inlineOffset(), lo, text.length()) : text.length();
                sb.append("<pre><code");
                if (!code.language().isEmpty()) {
                    sb.append(" class=\"language-").append(escapeAttr(code.language())).append('"');
                }
                sb.append('>').append(escapeHTML(text.substring(lo, hi))).append("</code></pre>");
            }
        }
        return sb.toString();
    }

    /// Decodes an HTML string or clipboard fragment into a {@link RichDocument}.
    public static RichDocument decode(String html) {
        var blocks = decodeFragment(html);
        return new RichDocument(0L, null, blocks);
    }

    /// Decodes an HTML string or clipboard fragment into a normalized list of blocks.
    public static @Unmodifiable List<DocumentBlock> decodeFragment(String html) {
        return DocumentHTMLParser.parse(html);
    }

    /// Returns {@code href} if it uses an allowed scheme ({@code http}, {@code https}, {@code mailto}, fragment, or relative path), else {@code null}.
    public static @Nullable String sanitizeHref(@Nullable String rawHref) {
        if (rawHref == null) return null;
        String trimmed = rawHref.trim();
        if (trimmed.isEmpty()) return null;
        if (trimmed.startsWith("#") || trimmed.startsWith("/") || trimmed.startsWith("./") || trimmed.startsWith("../")) {
            return trimmed;
        }
        int colon = trimmed.indexOf(':');
        if (colon < 0) return trimmed;
        String lower = trimmed.substring(0, colon).toLowerCase(Locale.ROOT);
        // Reject whitespace or control characters hidden inside protocol prefixes.
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (!Character.isLetterOrDigit(c) && c != '+' && c != '-' && c != '.') {
                return null;
            }
        }
        return switch (lower) {
            case "http", "https", "mailto" -> trimmed;
            default -> null;
        };
    }

    /// Encodes a sequence of sibling blocks, grouping contiguous list items into nested {@code <ul>}/{@code <ol>}.
    private static void encodeBlocks(List<DocumentBlock> blocks, StringBuilder sb) {
        int i = 0;
        while (i < blocks.size()) {
            var block = blocks.get(i);
            if (block instanceof DocumentBlock.ListItemBlock) {
                int start = i;
                while (i < blocks.size() && blocks.get(i) instanceof DocumentBlock.ListItemBlock) i++;
                encodeListRun(blocks.subList(start, i), sb);
                continue;
            }
            encodeSingleBlock(block, sb);
            i++;
        }
    }

    /// Encodes one contiguous run of {@link DocumentBlock.ListItemBlock}s honoring nesting levels.
    private static void encodeListRun(List<DocumentBlock> run, StringBuilder sb) {
        record OpenList(DocumentBlock.ListKind kind, int level) {}
        Deque<OpenList> stack = new ArrayDeque<>();
        for (var block : run) {
            var li = (DocumentBlock.ListItemBlock) block;
            while (!stack.isEmpty() && stack.peek().level() > li.indentLevel()) {
                sb.append("</li>").append(closeListTag(stack.pop().kind()));
            }
            if (!stack.isEmpty() && stack.peek().level() == li.indentLevel() && stack.peek().kind() != li.kind()) {
                sb.append("</li>").append(closeListTag(stack.pop().kind()));
            }
            if (stack.isEmpty() || stack.peek().level() < li.indentLevel()) {
                sb.append(openListTag(li.kind()));
                stack.push(new OpenList(li.kind(), li.indentLevel()));
            } else {
                sb.append("</li>");
            }
            if (li.kind() == DocumentBlock.ListKind.TASK) {
                sb.append("<li data-task=\"true\" data-checked=\"").append(li.checked()).append("\">");
            } else {
                sb.append("<li>");
            }
            encodeInlines(li.inlines(), sb);
        }
        while (!stack.isEmpty()) {
            sb.append("</li>").append(closeListTag(stack.pop().kind()));
        }
    }

    /// Opening HTML list element tag for {@code kind}.
    private static String openListTag(DocumentBlock.ListKind kind) {
        return switch (kind) {
            case ORDERED -> "<ol>";
            case BULLET -> "<ul>";
            case TASK -> "<ul data-task-list=\"true\">";
        };
    }

    /// Closing HTML list element tag for {@code kind}.
    private static String closeListTag(DocumentBlock.ListKind kind) {
        return kind == DocumentBlock.ListKind.ORDERED ? "</ol>" : "</ul>";
    }

    /// Encodes a single non-list block element.
    private static void encodeSingleBlock(DocumentBlock block, StringBuilder sb) {
        switch (block) {
            case DocumentBlock.ParagraphBlock p -> {
                sb.append("<p");
                appendParagraphStyleAttr(p.style(), sb);
                sb.append('>');
                encodeInlines(p.inlines(), sb);
                sb.append("</p>");
            }
            case DocumentBlock.HeadingBlock h -> {
                sb.append("<h").append(h.level());
                appendParagraphStyleAttr(h.style(), sb);
                sb.append('>');
                encodeInlines(h.inlines(), sb);
                sb.append("</h").append(h.level()).append('>');
            }
            case DocumentBlock.BlockquoteBlock q -> {
                sb.append("<blockquote>");
                encodeBlocks(q.children(), sb);
                sb.append("</blockquote>");
            }
            case DocumentBlock.CodeBlock code -> {
                sb.append("<pre><code");
                if (!code.language().isEmpty()) {
                    sb.append(" class=\"language-").append(escapeAttr(code.language())).append('"');
                }
                sb.append('>').append(escapeHTML(code.code())).append("</code></pre>");
            }
            case DocumentBlock.HorizontalRuleBlock _ -> sb.append("<hr>");
            case DocumentBlock.PageBreakBlock _ -> sb.append("<div data-oruto-page-break=\"true\"></div>");
            case DocumentBlock.ImageBlock img -> {
                sb.append("<figure data-oruto-image-id=\"").append(img.imageId().value())
                        .append("\" data-width=\"").append(img.width())
                        .append("\" data-height=\"").append(img.height())
                        .append("\" data-align=\"").append(img.align().name()).append("\">");
                if (img.caption() != null) {
                    sb.append("<figcaption>").append(escapeHTML(img.caption())).append("</figcaption>");
                }
                sb.append("</figure>");
            }
            case DocumentBlock.TableBlock table -> encodeTable(table, sb);
            case DocumentBlock.ListItemBlock li -> encodeListRun(List.of(li), sb);
        }
    }

    /// Encodes a {@link DocumentBlock.TableBlock} with {@code thead}, {@code colspan}, and {@code rowspan}.
    private static void encodeTable(DocumentBlock.TableBlock table, StringBuilder sb) {
        sb.append("<table data-repeat-header=\"").append(table.repeatHeaderRow()).append("\">");
        int headerCount = 0;
        while (headerCount < table.rows().size() && table.rows().get(headerCount).header()) headerCount++;
        if (headerCount > 0) {
            sb.append("<thead>");
            for (int r = 0; r < headerCount; r++) encodeTableRow(table.rows().get(r), true, sb);
            sb.append("</thead>");
        }
        if (headerCount < table.rows().size()) {
            sb.append("<tbody>");
            for (int r = headerCount; r < table.rows().size(); r++) encodeTableRow(table.rows().get(r), false, sb);
            sb.append("</tbody>");
        }
        sb.append("</table>");
    }

    /// Encodes a single table row.
    private static void encodeTableRow(DocumentBlock.TableRowNode row, boolean header, StringBuilder sb) {
        String tag = header ? "th" : "td";
        sb.append("<tr>");
        for (var cell : row.cells()) {
            sb.append('<').append(tag);
            if (cell.colSpan() > 1) sb.append(" colspan=\"").append(cell.colSpan()).append('"');
            if (cell.rowSpan() > 1) sb.append(" rowspan=\"").append(cell.rowSpan()).append('"');
            if (cell.background() != null) {
                sb.append(" style=\"background-color:").append(colorToHex(cell.background())).append('"');
            }
            sb.append('>');
            encodeBlocks(cell.blocks(), sb);
            sb.append("</").append(tag).append('>');
        }
        sb.append("</tr>");
    }

    /// Appends minimal inline alignment style attribute when non-default.
    private static void appendParagraphStyleAttr(ParagraphStyle style, StringBuilder sb) {
        if (style.alignment() != org.glavo.oruto.text.TextAlign.START) {
            String css = switch (style.alignment()) {
                case CENTER -> "center";
                case END -> "end";
                case LEFT -> "left";
                case RIGHT -> "right";
                case JUSTIFY -> "justify";
                case START -> "start";
            };
            sb.append(" style=\"text-align:").append(css).append('"');
        }
    }

    /// Encodes normalized inline nodes with semantic HTML5 formatting tags.
    private static void encodeInlines(List<InlineNode> inlines, StringBuilder sb) {
        for (var node : inlines) {
            switch (node) {
                case InlineNode.TextRun run -> encodeMarkedText(run.text(), run.marks(), sb);
                case InlineNode.InlineBreak _ -> sb.append("<br>");
                case InlineNode.InlineImage img -> sb.append("<img data-oruto-image-id=\"")
                        .append(img.imageId().value()).append("\" width=\"").append(img.width())
                        .append("\" height=\"").append(img.height()).append("\" alt=\"")
                        .append(escapeAttr(img.altText() == null ? "" : img.altText())).append("\">");
                case InlineNode.InlineField field -> sb.append("<span data-oruto-field=\"")
                        .append(field.kind().name()).append("\"></span>");
            }
        }
    }

    /// Wraps escaped text in minimal HTML tags corresponding to {@code marks}.
    private static void encodeMarkedText(String text, TextMarkStyle marks, StringBuilder sb) {
        var open = new StringBuilder();
        var close = new ArrayDeque<String>();
        @Nullable String safeHref = sanitizeHref(marks.linkHref());
        if (safeHref != null) {
            open.append("<a href=\"").append(escapeAttr(safeHref)).append("\">");
            close.push("</a>");
        }
        String css = buildSpanStyle(marks);
        if (!css.isEmpty()) {
            open.append("<span style=\"").append(escapeAttr(css)).append("\">");
            close.push("</span>");
        }
        if (marks.code()) { open.append("<code>"); close.push("</code>"); }
        if (marks.bold()) { open.append("<strong>"); close.push("</strong>"); }
        if (marks.italic()) { open.append("<em>"); close.push("</em>"); }
        if (marks.underline()) { open.append("<u>"); close.push("</u>"); }
        if (marks.strikethrough()) { open.append("<s>"); close.push("</s>"); }
        if (marks.superscript()) { open.append("<sup>"); close.push("</sup>"); }
        if (marks.subscript()) { open.append("<sub>"); close.push("</sub>"); }
        if (marks.rubyText() != null) { open.append("<ruby>"); close.push("<rt>" + escapeHTML(marks.rubyText()) + "</rt></ruby>"); }
        sb.append(open).append(escapeHTML(text));
        while (!close.isEmpty()) sb.append(close.pop());
    }

    /// Serializes color, font-size, and font-family marks into inline CSS declarations.
    private static String buildSpanStyle(TextMarkStyle marks) {
        var sb = new StringBuilder();
        if (marks.foreground() != null) {
            sb.append("color:").append(colorToHex(marks.foreground())).append(';');
        }
        if (marks.background() != null) {
            sb.append("background-color:").append(colorToHex(marks.background())).append(';');
        }
        if (marks.fontSize() != null) {
            sb.append("font-size:").append(marks.fontSize()).append("px;");
        }
        if (marks.fontFamily() != null) {
            sb.append("font-family:").append(marks.fontFamily()).append(';');
        }
        return sb.toString();
    }

    /// Formats a {@link Color} as `#RRGGBB` in sRGB space.
    private static String colorToHex(Color color) {
        int rgba = color.toRGBA8();
        int r = (rgba >>> 24) & 0xFF;
        int g = (rgba >>> 16) & 0xFF;
        int b = (rgba >>> 8) & 0xFF;
        return String.format(Locale.ROOT, "#%02x%02x%02x", r, g, b);
    }

    /// Escapes HTML text content.
    private static String escapeHTML(String text) {
        var sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    /// Escapes HTML attribute values.
    private static String escapeAttr(String text) {
        var sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    /// Lexicographic comparison helper for block paths.
    private static int comparePathArrays(int[] a, int[] b) {
        int len = Math.min(a.length, b.length);
        for (int i = 0; i < len; i++) {
            int cmp = Integer.compare(a[i], b[i]);
            if (cmp != 0) return cmp;
        }
        return Integer.compare(a.length, b.length);
    }
}
