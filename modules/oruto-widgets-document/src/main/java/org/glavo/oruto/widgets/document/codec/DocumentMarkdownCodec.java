package org.glavo.oruto.widgets.document.codec;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.widgets.document.DocumentBlock;
import org.glavo.oruto.widgets.document.DocumentNodeId;
import org.glavo.oruto.widgets.document.InlineNode;
import org.glavo.oruto.widgets.document.ParagraphStyle;
import org.glavo.oruto.widgets.document.RichDocument;
import org.glavo.oruto.widgets.document.TextMarkStyle;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-Java CommonMark/GFM subset Markdown encoder and decoder for {@link RichDocument}.
///
/// Supports ATX headings, bullet/ordered/task lists with nesting, blockquotes, fenced code blocks,
/// GFM pipe tables, horizontal rules, emphasis, strikethrough, inline code, links, and soft breaks.
@NotNullByDefault
public final class DocumentMarkdownCodec {
    /// Utility container only.
    private DocumentMarkdownCodec() {}

    /// Encodes {@code document} into GFM-flavored Markdown.
    public static String encode(RichDocument document) {
        Objects.requireNonNull(document, "document");
        var sb = new StringBuilder();
        encodeBlockList(document.blocks(), "", sb);
        return sb.toString();
    }

    /// Decodes a CommonMark/GFM subset Markdown document into a {@link RichDocument}.
    public static RichDocument decode(String markdown) {
        Objects.requireNonNull(markdown, "markdown");
        String normalized = markdown.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n", -1);
        var blocks = parseBlocks(lines, 0, lines.length);
        return new RichDocument(0L, null, blocks);
    }

    /// Encodes sibling blocks with optional blockquote line prefix.
    private static void encodeBlockList(List<DocumentBlock> blocks, String prefix, StringBuilder sb) {
        for (int i = 0; i < blocks.size(); i++) {
            var block = blocks.get(i);
            if (i > 0) {
                boolean bothList = block instanceof DocumentBlock.ListItemBlock
                        && blocks.get(i - 1) instanceof DocumentBlock.ListItemBlock;
                sb.append('\n');
                if (!bothList) sb.append(prefix).append('\n');
            }
            switch (block) {
                case DocumentBlock.ParagraphBlock p ->
                        sb.append(prefix).append(encodeInlines(p.inlines()));
                case DocumentBlock.HeadingBlock h ->
                        sb.append(prefix).append("#".repeat(h.level())).append(' ').append(encodeInlines(h.inlines()));
                case DocumentBlock.ListItemBlock li -> {
                    sb.append(prefix).append("  ".repeat(li.indentLevel()));
                    switch (li.kind()) {
                        case BULLET -> sb.append("- ");
                        case ORDERED -> sb.append("1. ");
                        case TASK -> sb.append(li.checked() ? "- [x] " : "- [ ] ");
                    }
                    sb.append(encodeInlines(li.inlines()));
                }
                case DocumentBlock.BlockquoteBlock q -> {
                    var inner = new StringBuilder();
                    encodeBlockList(q.children(), "", inner);
                    String[] qLines = inner.toString().split("\n", -1);
                    for (int l = 0; l < qLines.length; l++) {
                        if (l > 0) sb.append('\n');
                        sb.append(prefix).append("> ").append(qLines[l]);
                    }
                }
                case DocumentBlock.CodeBlock code -> {
                    sb.append(prefix).append("```").append(code.language()).append('\n');
                    String[] cLines = code.code().split("\n", -1);
                    for (String line : cLines) {
                        sb.append(prefix).append(line).append('\n');
                    }
                    sb.append(prefix).append("```");
                }
                case DocumentBlock.HorizontalRuleBlock _ -> sb.append(prefix).append("---");
                case DocumentBlock.PageBreakBlock _ -> sb.append(prefix).append("<!-- pagebreak -->");
                case DocumentBlock.ImageBlock img -> {
                    sb.append(prefix).append("![").append(img.caption() == null ? "" : img.caption())
                            .append("](oruto-image:").append(img.imageId().value()).append(')');
                }
                case DocumentBlock.TableBlock table -> encodeTable(table, prefix, sb);
            }
        }
    }

    /// Encodes a table block as a GFM pipe table.
    private static void encodeTable(DocumentBlock.TableBlock table, String prefix, StringBuilder sb) {
        for (int r = 0; r < table.rows().size(); r++) {
            if (r > 0) sb.append('\n');
            sb.append(prefix).append('|');
            var row = table.rows().get(r);
            for (var cell : row.cells()) {
                sb.append(' ').append(cellPlainMarkdown(cell)).append(" |");
            }
            if (r == 0) {
                sb.append('\n').append(prefix).append('|');
                for (int c = 0; c < row.cells().size(); c++) {
                    sb.append(" --- |");
                }
            }
        }
    }

    /// Flattens a table cell's first blocks into single-line GFM cell Markdown.
    private static String cellPlainMarkdown(DocumentBlock.TableCellNode cell) {
        var sb = new StringBuilder();
        for (int i = 0; i < cell.blocks().size(); i++) {
            if (i > 0) sb.append(' ');
            var b = cell.blocks().get(i);
            if (b instanceof DocumentBlock.TextContainerBlock tc) {
                sb.append(encodeInlines(tc.inlines()).replace("\n", " ").replace("|", "\\|"));
            }
        }
        return sb.toString();
    }

    /// Encodes inline nodes to Markdown syntax.
    private static String encodeInlines(List<InlineNode> inlines) {
        var sb = new StringBuilder();
        for (var node : inlines) {
            switch (node) {
                case InlineNode.TextRun run -> {
                    var m = run.marks();
                    String text = run.text();
                    if (m.code()) {
                        sb.append('`').append(text).append('`');
                    } else {
                        String body = text;
                        if (m.bold()) body = "**" + body + "**";
                        if (m.italic()) body = "*" + body + "*";
                        if (m.strikethrough()) body = "~~" + body + "~~";
                        @Nullable String href = DocumentHTMLCodec.sanitizeHref(m.linkHref());
                        if (href != null) {
                            body = "[" + body + "](" + href + ")";
                        }
                        sb.append(body);
                    }
                }
                case InlineNode.InlineBreak _ -> sb.append("  \n");
                case InlineNode.InlineImage img -> sb.append("![").append(img.altText() == null ? "" : img.altText())
                        .append("](oruto-image:").append(img.imageId().value()).append(')');
                case InlineNode.InlineField _ -> sb.append("#");
            }
        }
        return sb.toString();
    }

    /// Parses lines {@code [from, to)} into normalized document blocks.
    private static List<DocumentBlock> parseBlocks(String[] lines, int from, int to) {
        var blocks = new ArrayList<DocumentBlock>();
        int i = from;
        while (i < to) {
            String line = lines[i];
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                i++;
                continue;
            }
            if ("<!-- pagebreak -->".equals(trimmed)) {
                blocks.add(DocumentBlock.PageBreakBlock.create());
                i++;
                continue;
            }
            // Fenced code block.
            if (trimmed.startsWith("```")) {
                String lang = trimmed.substring(3).trim();
                var code = new StringBuilder();
                i++;
                while (i < to && !lines[i].trim().startsWith("```")) {
                    if (!code.isEmpty()) code.append('\n');
                    code.append(lines[i]);
                    i++;
                }
                if (i < to) i++;
                blocks.add(new DocumentBlock.CodeBlock(DocumentNodeId.next(), lang, code.toString(), ParagraphStyle.DEFAULT));
                continue;
            }
            // Horizontal rule.
            if (isHorizontalRule(trimmed)) {
                blocks.add(DocumentBlock.HorizontalRuleBlock.create());
                i++;
                continue;
            }
            // ATX heading.
            int hLevel = headingLevel(trimmed);
            if (hLevel > 0) {
                String body = trimmed.substring(hLevel).trim();
                blocks.add(new DocumentBlock.HeadingBlock(DocumentNodeId.next(), hLevel,
                        parseInlines(body), ParagraphStyle.HEADING_DEFAULT));
                i++;
                continue;
            }
            // Blockquote.
            if (trimmed.startsWith(">")) {
                var inner = new ArrayList<String>();
                while (i < to && lines[i].trim().startsWith(">")) {
                    String qLine = lines[i].trim().substring(1);
                    if (qLine.startsWith(" ")) qLine = qLine.substring(1);
                    inner.add(qLine);
                    i++;
                }
                var qChildren = parseBlocks(inner.toArray(String[]::new), 0, inner.size());
                blocks.add(new DocumentBlock.BlockquoteBlock(DocumentNodeId.next(), qChildren, ParagraphStyle.DEFAULT));
                continue;
            }
            // GFM pipe table (header row followed by separator row).
            if (line.contains("|") && i + 1 < to && isTableSeparator(lines[i + 1])) {
                var tableRows = new ArrayList<DocumentBlock.TableRowNode>();
                var headerCells = parseTableRowCells(line);
                tableRows.add(new DocumentBlock.TableRowNode(DocumentNodeId.next(), true, headerCells));
                int colCount = headerCells.size();
                i += 2;
                while (i < to && lines[i].contains("|") && !lines[i].trim().isEmpty()) {
                    var cells = parseTableRowCells(lines[i]);
                    while (cells.size() < colCount) cells.add(DocumentBlock.TableCellNode.empty());
                    tableRows.add(new DocumentBlock.TableRowNode(DocumentNodeId.next(), false, cells));
                    i++;
                }
                var weights = new ArrayList<Float>(colCount);
                for (int c = 0; c < colCount; c++) weights.add(1f);
                blocks.add(new DocumentBlock.TableBlock(DocumentNodeId.next(), tableRows, weights, true, 1f, null));
                continue;
            }
            // List item (bullet, ordered, or task).
            @Nullable var li = tryParseListItem(line);
            if (li != null) {
                blocks.add(li);
                i++;
                continue;
            }
            // Standard paragraph joining consecutive plain lines.
            var paraInlines = new ArrayList<InlineNode>();
            while (i < to) {
                String cur = lines[i];
                String curTrim = cur.trim();
                if (curTrim.isEmpty() || curTrim.startsWith("```") || curTrim.startsWith(">")
                        || isHorizontalRule(curTrim) || headingLevel(curTrim) > 0
                        || tryParseListItem(cur) != null
                        || (cur.contains("|") && i + 1 < to && isTableSeparator(lines[i + 1]))) {
                    break;
                }
                boolean hardBreak = cur.endsWith("  ") || cur.endsWith("\\");
                String piece = cur.endsWith("\\") ? cur.substring(0, cur.length() - 1) : curTrim;
                if (!paraInlines.isEmpty()) {
                    paraInlines.add(hardBreak ? InlineNode.InlineBreak.INSTANCE : new InlineNode.TextRun(" ", TextMarkStyle.DEFAULT));
                }
                paraInlines.addAll(parseInlines(piece));
                if (hardBreak && i + 1 < to && !lines[i + 1].trim().isEmpty()) {
                    paraInlines.add(InlineNode.InlineBreak.INSTANCE);
                }
                i++;
            }
            blocks.add(new DocumentBlock.ParagraphBlock(DocumentNodeId.next(),
                    InlineNode.normalize(paraInlines), ParagraphStyle.DEFAULT));
        }
        return blocks.isEmpty() ? List.of(DocumentBlock.ParagraphBlock.empty()) : blocks;
    }

    /// Detects horizontal rule lines (`---`, `***`, `___`).
    private static boolean isHorizontalRule(String trimmed) {
        if (trimmed.length() < 3) return false;
        char ch = trimmed.charAt(0);
        if (ch != '-' && ch != '*' && ch != '_') return false;
        int count = 0;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == ch) count++;
            else if (c != ' ') return false;
        }
        return count >= 3;
    }

    /// Returns ATX heading level `1..6`, or `0` if not a heading.
    private static int headingLevel(String trimmed) {
        int count = 0;
        while (count < trimmed.length() && count < 6 && trimmed.charAt(count) == '#') count++;
        if (count >= 1 && count < trimmed.length() && trimmed.charAt(count) == ' ') {
            return count;
        }
        return 0;
    }

    /// Attempts to parse a bullet, ordered, or task list item line with 2-space indent level detection.
    private static @Nullable DocumentBlock.ListItemBlock tryParseListItem(String line) {
        int spaces = 0;
        while (spaces < line.length() && line.charAt(spaces) == ' ') spaces++;
        int level = Math.min(8, spaces / 2);
        String rest = line.substring(spaces);
        if (rest.startsWith("- [x] ") || rest.startsWith("- [X] ") || rest.startsWith("* [x] ") || rest.startsWith("* [X] ")) {
            return new DocumentBlock.ListItemBlock(DocumentNodeId.next(), DocumentBlock.ListKind.TASK,
                    level, true, parseInlines(rest.substring(6)), ParagraphStyle.DEFAULT);
        }
        if (rest.startsWith("- [ ] ") || rest.startsWith("* [ ] ")) {
            return new DocumentBlock.ListItemBlock(DocumentNodeId.next(), DocumentBlock.ListKind.TASK,
                    level, false, parseInlines(rest.substring(6)), ParagraphStyle.DEFAULT);
        }
        if (rest.startsWith("- ") || rest.startsWith("* ") || rest.startsWith("+ ")) {
            return new DocumentBlock.ListItemBlock(DocumentNodeId.next(), DocumentBlock.ListKind.BULLET,
                    level, false, parseInlines(rest.substring(2)), ParagraphStyle.DEFAULT);
        }
        int dot = 0;
        while (dot < rest.length() && Character.isDigit(rest.charAt(dot))) dot++;
        if (dot > 0 && dot + 1 < rest.length() && rest.charAt(dot) == '.' && rest.charAt(dot + 1) == ' ') {
            return new DocumentBlock.ListItemBlock(DocumentNodeId.next(), DocumentBlock.ListKind.ORDERED,
                    level, false, parseInlines(rest.substring(dot + 2)), ParagraphStyle.DEFAULT);
        }
        return null;
    }

    /// Checks whether {@code line} is a GFM table delimiter row (for example `| --- | :---: |`).
    private static boolean isTableSeparator(String line) {
        String t = line.trim();
        if (!t.contains("-")) return false;
        String[] parts = splitPipeCells(t);
        if (parts.length == 0) return false;
        for (String p : parts) {
            String cell = p.trim();
            if (cell.isEmpty()) return false;
            int s = cell.startsWith(":") ? 1 : 0;
            int e = cell.endsWith(":") ? cell.length() - 1 : cell.length();
            if (e <= s) return false;
            for (int i = s; i < e; i++) {
                if (cell.charAt(i) != '-') return false;
            }
        }
        return true;
    }

    /// Parses one GFM table row into mutable cell nodes.
    private static ArrayList<DocumentBlock.TableCellNode> parseTableRowCells(String line) {
        String[] rawCells = splitPipeCells(line.trim());
        var cells = new ArrayList<DocumentBlock.TableCellNode>(Math.max(1, rawCells.length));
        for (String raw : rawCells) {
            var inlines = parseInlines(raw.trim().replace("\\|", "|"));
            cells.add(new DocumentBlock.TableCellNode(DocumentNodeId.next(), 1, 1,
                    List.of(new DocumentBlock.ParagraphBlock(DocumentNodeId.next(), inlines, ParagraphStyle.DEFAULT)),
                    null, DocumentBlock.CellVerticalAlign.TOP));
        }
        return cells;
    }

    /// Splits a pipe-delimited row preserving escaped `\|` sequences.
    private static String[] splitPipeCells(String line) {
        String s = line;
        if (s.startsWith("|")) s = s.substring(1);
        if (s.endsWith("|") && !s.endsWith("\\|")) s = s.substring(0, s.length() - 1);
        var parts = new ArrayList<String>();
        var cur = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length() && s.charAt(i + 1) == '|') {
                cur.append("\\|");
                i++;
            } else if (c == '|') {
                parts.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        parts.add(cur.toString());
        return parts.toArray(String[]::new);
    }

    /// Parses inline Markdown spans (links, bold, italic, strikethrough, inline code) into normalized {@link InlineNode}s.
    private static List<InlineNode> parseInlines(String text) {
        if (text.isEmpty()) return List.of();
        var out = new ArrayList<InlineNode>();
        parseInlineSlice(text, TextMarkStyle.DEFAULT, out);
        return InlineNode.normalize(out);
    }

    /// Recursive inline span scanner inheriting {@code base} marks.
    private static void parseInlineSlice(String text, TextMarkStyle base, List<InlineNode> out) {
        int i = 0;
        var plain = new StringBuilder();
        while (i < text.length()) {
            // Inline code span.
            if (text.charAt(i) == '`') {
                int end = text.indexOf('`', i + 1);
                if (end > i + 1) {
                    flushPlain(plain, base, out);
                    out.add(new InlineNode.TextRun(text.substring(i + 1, end), base.withCode(true)));
                    i = end + 1;
                    continue;
                }
            }
            // Markdown link `[label](url)`.
            if (text.charAt(i) == '[') {
                int closeBracket = text.indexOf(']', i + 1);
                if (closeBracket > i && closeBracket + 1 < text.length() && text.charAt(closeBracket + 1) == '(') {
                    int closeParen = text.indexOf(')', closeBracket + 2);
                    if (closeParen > closeBracket + 1) {
                        flushPlain(plain, base, out);
                        String label = text.substring(i + 1, closeBracket);
                        @Nullable String href = DocumentHTMLCodec.sanitizeHref(text.substring(closeBracket + 2, closeParen));
                        parseInlineSlice(label, href != null ? base.withLinkHref(href) : base, out);
                        i = closeParen + 1;
                        continue;
                    }
                }
            }
            // Bold `**...**`.
            if (text.startsWith("**", i)) {
                int end = text.indexOf("**", i + 2);
                if (end > i + 2) {
                    flushPlain(plain, base, out);
                    parseInlineSlice(text.substring(i + 2, end), base.withBold(true), out);
                    i = end + 2;
                    continue;
                }
            }
            // Strikethrough `~~...~~`.
            if (text.startsWith("~~", i)) {
                int end = text.indexOf("~~", i + 2);
                if (end > i + 2) {
                    flushPlain(plain, base, out);
                    parseInlineSlice(text.substring(i + 2, end), base.withStrikethrough(true), out);
                    i = end + 2;
                    continue;
                }
            }
            // Italic `*...*`.
            if (text.charAt(i) == '*') {
                int end = text.indexOf('*', i + 1);
                if (end > i + 1) {
                    flushPlain(plain, base, out);
                    parseInlineSlice(text.substring(i + 1, end), base.withItalic(true), out);
                    i = end + 1;
                    continue;
                }
            }
            plain.append(text.charAt(i));
            i++;
        }
        flushPlain(plain, base, out);
    }

    /// Emits buffered plain characters as a {@link InlineNode.TextRun}.
    private static void flushPlain(StringBuilder plain, TextMarkStyle marks, List<InlineNode> out) {
        if (!plain.isEmpty()) {
            out.add(new InlineNode.TextRun(plain.toString(), marks));
            plain.setLength(0);
        }
    }
}
