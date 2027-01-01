package org.glavo.oruto.widgets.document.codec;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.widgets.document.DocumentBlock;
import org.glavo.oruto.widgets.document.DocumentNodeId;
import org.glavo.oruto.widgets.document.InlineNode;
import org.glavo.oruto.widgets.document.ParagraphStyle;
import org.glavo.oruto.widgets.document.TextMarkStyle;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

    /// Tolerant streaming HTML fragment parser producing normalized {@link DocumentBlock} lists.
    @NotNullByDefault
final class DocumentHTMLParser {
    /// Browser clipboard start marker.
    private static final String START_FRAGMENT = "<!--StartFragment-->";
    /// Browser clipboard end marker.
    private static final String END_FRAGMENT = "<!--EndFragment-->";

    /// Raw HTML input string.
    private final String input;
    /// Current read index.
    private int pos;
    /// Active inline mark stack.
    private final Deque<TextMarkStyle> markStack = new ArrayDeque<>();
    /// Active list container stack (`kind`, `level`).
    private final Deque<ListFrame> listStack = new ArrayDeque<>();
    /// Open container blocks receiving child blocks.
    private final Deque<ContainerFrame> containers = new ArrayDeque<>();
    /// Buffered inline nodes for the currently open text block.
    private final List<InlineNode> pendingInlines = new ArrayList<>();
    /// Pending text block tag kind (`"p"`, `"h1"`..`"h6"`, `"li"`).
    private @Nullable String activeBlockTag;
    /// Pending paragraph style for the active text block.
    private ParagraphStyle activeStyle = ParagraphStyle.DEFAULT;
    /// Pending task-item checkbox state.
    private boolean activeTaskChecked;
    /// Pending task-item marker flag.
    private boolean activeIsTask;
    /// Whether currently accumulating literal {@code <pre>} code content.
    private boolean inPre;
    /// Language hint captured from {@code <code class="language-...">} inside {@code <pre>}.
    private String preLanguage = "";
    /// Literal accumulated code buffer inside {@code <pre>}.
    private final StringBuilder preBuffer = new StringBuilder();
    /// Whether currently inside {@code <rt>} ruby annotation text.
    private boolean inRubyRt;
    /// Base text captured inside {@code <ruby>} before {@code <rt>}.
    private final StringBuilder rubyBase = new StringBuilder();
    /// Annotation text captured inside {@code <rt>}.
    private final StringBuilder rubyRt = new StringBuilder();
    /// Saved mark active when {@code <ruby>} opened.
    private @Nullable TextMarkStyle rubyMark;
    /// Whether currently capturing ruby base content.
    private boolean inRuby;
    /// Active table builder stack.
    private final Deque<TableFrame> tableStack = new ArrayDeque<>();
    /// Whether inside a skipped metadata tag ({@code <script>}, {@code <style>}, {@code <head>}).
    private @Nullable String skipUntilTag;

    /// List frame describing one nested {@code <ul>}/{@code <ol>}.
    @NotNullByDefault
    private record ListFrame(DocumentBlock.ListKind kind, int level) {}

    /// Container frame gathering child blocks for root, blockquote, or table cell.
    @NotNullByDefault
    private static final class ContainerFrame {
        /// Container tag (`"root"`, `"blockquote"`, `"cell"`).
        final String kind;
        /// Accumulated blocks.
        final List<DocumentBlock> blocks = new ArrayList<>();

        /// Creates an empty container frame.
        ContainerFrame(String kind) { this.kind = kind; }
    }

    /// In-progress table construction state.
    @NotNullByDefault
    private static final class TableFrame {
        /// Repeating header flag.
        final boolean repeatHeader;
        /// Completed rows.
        final List<DocumentBlock.TableRowNode> rows = new ArrayList<>();
        /// Cells of the currently open row.
        @Nullable List<DocumentBlock.TableCellNode> currentRowCells;
        /// Whether currently inside {@code <thead>}.
        boolean inHead;
        /// Whether current row contains header cells.
        boolean rowHeader;
        /// Active cell spans and background.
        int cellColSpan = 1, cellRowSpan = 1;
        /// Optional active cell background.
        @Nullable Color cellBg;

        /// Starts a new table builder.
        TableFrame(boolean repeatHeader) { this.repeatHeader = repeatHeader; }
    }

    /// Creates a parser positioned at offset 0.
    private DocumentHTMLParser(String input) {
        this.input = input;
        this.markStack.push(TextMarkStyle.DEFAULT);
        this.containers.push(new ContainerFrame("root"));
    }

    /// Decodes an HTML string or clipboard fragment into a normalized list of blocks.
    static @Unmodifiable List<DocumentBlock> parse(String html) {
        Objects.requireNonNull(html, "html");
        String slice = extractClipboardFragment(html);
        var blocks = new DocumentHTMLParser(slice).readBlocks();
        return blocks.isEmpty() ? List.of(DocumentBlock.ParagraphBlock.empty()) : List.copyOf(blocks);
    }

    /// Parses the entire HTML fragment into top-level document blocks.
    private List<DocumentBlock> readBlocks() {
        while (pos < input.length()) {
            int lt = input.indexOf('<', pos);
            if (lt < 0) {
                emitText(input.substring(pos));
                pos = input.length();
                break;
            }
            if (lt > pos) {
                emitText(input.substring(pos, lt));
                pos = lt;
            }
            if (input.startsWith("<!--", pos)) {
                int end = input.indexOf("-->", pos + 4);
                pos = end >= 0 ? end + 3 : input.length();
                continue;
            }
            int gt = input.indexOf('>', pos + 1);
            if (gt < 0) break;
            String rawTag = input.substring(pos + 1, gt).trim();
            pos = gt + 1;
            if (rawTag.isEmpty() || rawTag.startsWith("!") || rawTag.startsWith("?")) continue;
            boolean closing = rawTag.startsWith("/");
            boolean selfClosing = rawTag.endsWith("/");
            if (closing) rawTag = rawTag.substring(1).trim();
            if (selfClosing) rawTag = rawTag.substring(0, rawTag.length() - 1).trim();
            int sp = findTagNameEnd(rawTag);
            String tag = rawTag.substring(0, sp).toLowerCase(Locale.ROOT);
            String attrs = sp < rawTag.length() ? rawTag.substring(sp).trim() : "";
            if (skipUntilTag != null) {
                if (closing && tag.equals(skipUntilTag)) skipUntilTag = null;
                continue;
            }
            if (closing) handleClose(tag);
            else handleOpen(tag, attrs, selfClosing);
        }
        flushActiveBlock();
        while (containers.size() > 1) {
            var frame = containers.pop();
            if ("blockquote".equals(frame.kind)) {
                containers.peek().blocks.add(new DocumentBlock.BlockquoteBlock(
                        DocumentNodeId.next(), frame.blocks, ParagraphStyle.DEFAULT));
            }
        }
        return containers.peek().blocks;
    }

    /// Dispatches opening tag tokens.
    private void handleOpen(String tag, String attrs, boolean selfClosing) {
        if ("script".equals(tag) || "style".equals(tag) || "head".equals(tag)) {
            if (!selfClosing) skipUntilTag = tag;
            return;
        }
        if (inPre && !"code".equals(tag)) {
            if ("br".equals(tag)) preBuffer.append('\n');
            return;
        }
        switch (tag) {
            case "p" -> {
                flushActiveBlock();
                activeBlockTag = "p";
                activeStyle = parseBlockStyle(attrs, ParagraphStyle.DEFAULT);
            }
            case "h1", "h2", "h3", "h4", "h5", "h6" -> {
                flushActiveBlock();
                activeBlockTag = tag;
                activeStyle = parseBlockStyle(attrs, ParagraphStyle.HEADING_DEFAULT);
            }
            case "ul" -> {
                flushActiveBlock();
                boolean task = "true".equalsIgnoreCase(attrValue(attrs, "data-task-list"));
                listStack.push(new ListFrame(task ? DocumentBlock.ListKind.TASK : DocumentBlock.ListKind.BULLET,
                        listStack.size()));
            }
            case "ol" -> {
                flushActiveBlock();
                listStack.push(new ListFrame(DocumentBlock.ListKind.ORDERED, listStack.size()));
            }
            case "li" -> {
                flushActiveBlock();
                if (listStack.isEmpty()) {
                    listStack.push(new ListFrame(DocumentBlock.ListKind.BULLET, 0));
                }
                activeBlockTag = "li";
                activeIsTask = "true".equalsIgnoreCase(attrValue(attrs, "data-task"));
                activeTaskChecked = "true".equalsIgnoreCase(attrValue(attrs, "data-checked"));
                activeStyle = ParagraphStyle.DEFAULT;
            }
            case "blockquote" -> {
                flushActiveBlock();
                containers.push(new ContainerFrame("blockquote"));
            }
            case "pre" -> {
                flushActiveBlock();
                inPre = true;
                preLanguage = "";
                preBuffer.setLength(0);
            }
            case "code" -> {
                if (inPre) {
                    @Nullable String cls = attrValue(attrs, "class");
                    if (cls != null && cls.startsWith("language-")) {
                        preLanguage = cls.substring("language-".length()).trim();
                    }
                } else {
                    markStack.push(markStack.peek().withCode(true));
                }
            }
            case "hr" -> {
                flushActiveBlock();
                containers.peek().blocks.add(DocumentBlock.HorizontalRuleBlock.create());
            }
            case "div" -> {
                if ("true".equalsIgnoreCase(attrValue(attrs, "data-oruto-page-break"))) {
                    flushActiveBlock();
                    containers.peek().blocks.add(DocumentBlock.PageBreakBlock.create());
                }
            }
            case "br" -> pendingInlines.add(InlineNode.InlineBreak.INSTANCE);
            case "strong", "b" -> markStack.push(markStack.peek().withBold(true));
            case "em", "i" -> markStack.push(markStack.peek().withItalic(true));
            case "u" -> markStack.push(markStack.peek().withUnderline(true));
            case "s", "strike", "del" -> markStack.push(markStack.peek().withStrikethrough(true));
            case "sup" -> markStack.push(markStack.peek().withSuperscript(true));
            case "sub" -> markStack.push(markStack.peek().withSubscript(true));
            case "a" -> {
                @Nullable String safe = DocumentHTMLCodec.sanitizeHref(attrValue(attrs, "href"));
                markStack.push(markStack.peek().withLinkHref(safe));
            }
            case "span" -> {
                @Nullable String fieldAttr = attrValue(attrs, "data-oruto-field");
                if (fieldAttr != null) {
                    try {
                        var kind = InlineNode.FieldKind.valueOf(fieldAttr);
                        pendingInlines.add(new InlineNode.InlineField(kind, markStack.peek()));
                    } catch (IllegalArgumentException _) {
                        // Ignore unknown field tags gracefully.
                    }
                }
                markStack.push(applyCSSStyle(markStack.peek(), attrValue(attrs, "style")));
            }
            case "ruby" -> {
                inRuby = true;
                inRubyRt = false;
                rubyBase.setLength(0);
                rubyRt.setLength(0);
                rubyMark = markStack.peek();
            }
            case "rt" -> {
                if (inRuby) inRubyRt = true;
            }
            case "table" -> {
                flushActiveBlock();
                String repeat = attrValue(attrs, "data-repeat-header");
                tableStack.push(new TableFrame(repeat == null || !"false".equalsIgnoreCase(repeat)));
            }
            case "thead" -> {
                if (!tableStack.isEmpty()) tableStack.peek().inHead = true;
            }
            case "tbody" -> {
                if (!tableStack.isEmpty()) tableStack.peek().inHead = false;
            }
            case "tr" -> {
                if (!tableStack.isEmpty()) {
                    var tf = tableStack.peek();
                    tf.currentRowCells = new ArrayList<>();
                    tf.rowHeader = tf.inHead;
                }
            }
            case "th", "td" -> {
                if (!tableStack.isEmpty()) {
                    flushActiveBlock();
                    var tf = tableStack.peek();
                    if (tf.currentRowCells == null) tf.currentRowCells = new ArrayList<>();
                    if ("th".equals(tag)) tf.rowHeader = true;
                    tf.cellColSpan = parsePositiveInt(attrValue(attrs, "colspan"), 1);
                    tf.cellRowSpan = parsePositiveInt(attrValue(attrs, "rowspan"), 1);
                    tf.cellBg = parseBackgroundColor(attrValue(attrs, "style"));
                    containers.push(new ContainerFrame("cell"));
                }
            }
            default -> {}
        }
    }

    /// Dispatches closing tag tokens.
    private void handleClose(String tag) {
        switch (tag) {
            case "p", "h1", "h2", "h3", "h4", "h5", "h6", "li" -> flushActiveBlock();
            case "ul", "ol" -> {
                flushActiveBlock();
                if (!listStack.isEmpty()) listStack.pop();
            }
            case "blockquote" -> {
                flushActiveBlock();
                if (containers.size() > 1 && "blockquote".equals(containers.peek().kind)) {
                    var q = containers.pop();
                    containers.peek().blocks.add(new DocumentBlock.BlockquoteBlock(
                            DocumentNodeId.next(), q.blocks, ParagraphStyle.DEFAULT));
                }
            }
            case "pre" -> {
                if (inPre) {
                    inPre = false;
                    containers.peek().blocks.add(new DocumentBlock.CodeBlock(
                            DocumentNodeId.next(), preLanguage, preBuffer.toString(), ParagraphStyle.DEFAULT));
                    preBuffer.setLength(0);
                }
            }
            case "strong", "b", "em", "i", "u", "s", "strike", "del", "sup", "sub", "a", "span" -> {
                if (markStack.size() > 1) markStack.pop();
            }
            case "code" -> {
                if (!inPre && markStack.size() > 1) markStack.pop();
            }
            case "rt" -> inRubyRt = false;
            case "ruby" -> {
                if (inRuby) {
                    String base = rubyBase.toString();
                    String rt = rubyRt.toString();
                    if (!base.isEmpty()) {
                        var baseMark = rubyMark != null ? rubyMark : markStack.peek();
                        pendingInlines.add(new InlineNode.TextRun(base,
                                rt.isEmpty() ? baseMark : baseMark.withRubyText(rt)));
                    }
                    inRuby = false;
                    inRubyRt = false;
                }
            }
            case "th", "td" -> {
                if (!tableStack.isEmpty() && containers.size() > 1 && "cell".equals(containers.peek().kind)) {
                    flushActiveBlock();
                    var cellFrame = containers.pop();
                    var tf = tableStack.peek();
                    if (tf.currentRowCells != null) {
                        tf.currentRowCells.add(new DocumentBlock.TableCellNode(
                                DocumentNodeId.next(), tf.cellColSpan, tf.cellRowSpan,
                                cellFrame.blocks, tf.cellBg, DocumentBlock.CellVerticalAlign.TOP));
                    }
                }
            }
            case "tr" -> {
                if (!tableStack.isEmpty()) {
                    var tf = tableStack.peek();
                    if (tf.currentRowCells != null && !tf.currentRowCells.isEmpty()) {
                        tf.rows.add(new DocumentBlock.TableRowNode(
                                DocumentNodeId.next(), tf.rowHeader, tf.currentRowCells));
                    }
                    tf.currentRowCells = null;
                }
            }
            case "table" -> {
                if (!tableStack.isEmpty()) {
                    var tf = tableStack.pop();
                    if (!tf.rows.isEmpty()) {
                        int cols = 1;
                        for (var row : tf.rows) {
                            int rowCols = 0;
                            for (var cell : row.cells()) rowCols += cell.colSpan();
                            cols = Math.max(cols, rowCols);
                        }
                        var weights = new ArrayList<Float>(cols);
                        for (int c = 0; c < cols; c++) weights.add(1f);
                        containers.peek().blocks.add(new DocumentBlock.TableBlock(
                                DocumentNodeId.next(), tf.rows, weights, tf.repeatHeader, 1f, null));
                    }
                }
            }
            default -> {}
        }
    }

    /// Processes decoded character data in the current parser mode.
    private void emitText(String raw) {
        String text = unescapeHTML(raw);
        if (text.isEmpty()) return;
        if (inPre) {
            preBuffer.append(text);
            return;
        }
        if (inRuby) {
            if (inRubyRt) rubyRt.append(text);
            else rubyBase.append(text);
            return;
        }
        if (activeBlockTag == null && text.isBlank()) {
            return;
        }
        pendingInlines.add(new InlineNode.TextRun(text, markStack.peek()));
    }

    /// Commits buffered inline content into the enclosing container as a concrete block.
    private void flushActiveBlock() {
        if (activeBlockTag == null && pendingInlines.isEmpty()) return;
        String tag = activeBlockTag != null ? activeBlockTag : "p";
        var inlines = InlineNode.normalize(pendingInlines);
        pendingInlines.clear();
        activeBlockTag = null;
        DocumentBlock block = switch (tag) {
            case "h1", "h2", "h3", "h4", "h5", "h6" -> new DocumentBlock.HeadingBlock(
                    DocumentNodeId.next(), tag.charAt(1) - '0', inlines, activeStyle);
            case "li" -> {
                var lf = listStack.peek();
                var kind = activeIsTask ? DocumentBlock.ListKind.TASK
                        : lf != null ? lf.kind() : DocumentBlock.ListKind.BULLET;
                int level = lf != null ? Math.min(8, lf.level()) : 0;
                yield new DocumentBlock.ListItemBlock(DocumentNodeId.next(), kind, level,
                        activeTaskChecked, inlines, ParagraphStyle.DEFAULT);
            }
            default -> new DocumentBlock.ParagraphBlock(DocumentNodeId.next(), inlines, activeStyle);
        };
        activeStyle = ParagraphStyle.DEFAULT;
        activeIsTask = false;
        activeTaskChecked = false;
        containers.peek().blocks.add(block);
    }

    /// Finds the end index of the tag name in {@code rawTag}.
    private static int findTagNameEnd(String rawTag) {
        int i = 0;
        while (i < rawTag.length() && !Character.isWhitespace(rawTag.charAt(i))) i++;
        return i;
    }

    /// Extracts a named attribute value (quoted or unquoted) from {@code attrs}.
    private static @Nullable String attrValue(String attrs, String name) {
        String lower = attrs.toLowerCase(Locale.ROOT);
        String target = name.toLowerCase(Locale.ROOT);
        int idx = 0;
        while (idx < lower.length()) {
            int pos = lower.indexOf(target, idx);
            if (pos < 0) return null;
            boolean leftOk = pos == 0 || Character.isWhitespace(lower.charAt(pos - 1));
            int after = pos + target.length();
            if (leftOk && after < lower.length()) {
                while (after < lower.length() && Character.isWhitespace(lower.charAt(after))) after++;
                if (after < lower.length() && lower.charAt(after) == '=') {
                    after++;
                    while (after < lower.length() && Character.isWhitespace(lower.charAt(after))) after++;
                    if (after >= attrs.length()) return "";
                    char q = attrs.charAt(after);
                    if (q == '"' || q == '\'') {
                        int end = attrs.indexOf(q, after + 1);
                        return end >= 0 ? unescapeHTML(attrs.substring(after + 1, end)) : "";
                    }
                    int end = after;
                    while (end < attrs.length() && !Character.isWhitespace(attrs.charAt(end))) end++;
                    return unescapeHTML(attrs.substring(after, end));
                }
            }
            idx = pos + target.length();
        }
        return null;
    }

    /// Parses a positive integer attribute value with fallback.
    private static int parsePositiveInt(@Nullable String raw, int fallback) {
        if (raw == null) return fallback;
        try {
            int v = Integer.parseInt(raw.trim());
            return v >= 1 ? v : fallback;
        } catch (NumberFormatException _) {
            return fallback;
        }
    }

    /// Applies inline CSS text-align onto {@code base}.
    private static ParagraphStyle parseBlockStyle(String attrs, ParagraphStyle base) {
        @Nullable String css = attrValue(attrs, "style");
        if (css == null) return base;
        for (String decl : css.split(";")) {
            int colon = decl.indexOf(':');
            if (colon < 0) continue;
            String prop = decl.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String val = decl.substring(colon + 1).trim().toLowerCase(Locale.ROOT);
            if ("text-align".equals(prop)) {
                var align = switch (val) {
                    case "center" -> org.glavo.oruto.text.TextAlign.CENTER;
                    case "end" -> org.glavo.oruto.text.TextAlign.END;
                    case "left" -> org.glavo.oruto.text.TextAlign.LEFT;
                    case "right" -> org.glavo.oruto.text.TextAlign.RIGHT;
                    case "justify" -> org.glavo.oruto.text.TextAlign.JUSTIFY;
                    default -> org.glavo.oruto.text.TextAlign.START;
                };
                base = base.withAlignment(align);
            }
        }
        return base;
    }

    /// Parses inline CSS formatting declarations onto {@code marks}.
    private static TextMarkStyle applyCSSStyle(TextMarkStyle marks, @Nullable String css) {
        if (css == null || css.isBlank()) return marks;
        var builder = TextMarkStyle.builder(marks);
        for (String decl : css.split(";")) {
            int colon = decl.indexOf(':');
            if (colon < 0) continue;
            String prop = decl.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String val = decl.substring(colon + 1).trim();
            String lower = val.toLowerCase(Locale.ROOT);
            switch (prop) {
                case "font-weight" -> {
                    if ("bold".equals(lower) || "bolder".equals(lower) || lower.compareTo("600") >= 0
                            && lower.length() == 3 && Character.isDigit(lower.charAt(0))) {
                        builder.bold(true);
                    }
                }
                case "font-style" -> {
                    if ("italic".equals(lower) || "oblique".equals(lower)) builder.italic(true);
                }
                case "text-decoration", "text-decoration-line" -> {
                    if (lower.contains("underline")) builder.underline(true);
                    if (lower.contains("line-through")) builder.strikethrough(true);
                }
                case "color" -> {
                    @Nullable var c = parseCSSColor(val);
                    if (c != null) builder.foreground(c);
                }
                case "background-color" -> {
                    @Nullable var c = parseCSSColor(val);
                    if (c != null) builder.background(c);
                }
                case "font-size" -> {
                    @Nullable Float px = parseCSSFontSizePx(lower);
                    if (px != null) builder.fontSize(px);
                }
                case "font-family" -> builder.fontFamily(val.replace("\"", "").replace("'", "").trim());
                default -> {}
            }
        }
        return builder.build();
    }

    /// Extracts `background-color` from a CSS declaration string.
    private static @Nullable Color parseBackgroundColor(@Nullable String css) {
        if (css == null) return null;
        for (String decl : css.split(";")) {
            int colon = decl.indexOf(':');
            if (colon < 0) continue;
            String prop = decl.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            if ("background-color".equals(prop)) {
                return parseCSSColor(decl.substring(colon + 1));
            }
        }
        return null;
    }

    /// Parses `px` or `pt` font-size CSS values into logical px (96 DPI).
    private static @Nullable Float parseCSSFontSizePx(String raw) {
        try {
            if (raw.endsWith("px")) {
                float v = Float.parseFloat(raw.substring(0, raw.length() - 2).trim());
                return v > 0f && Float.isFinite(v) ? v : null;
            }
            if (raw.endsWith("pt")) {
                float v = Float.parseFloat(raw.substring(0, raw.length() - 2).trim()) * (4f / 3f);
                return v > 0f && Float.isFinite(v) ? v : null;
            }
        } catch (NumberFormatException _) {
            return null;
        }
        return null;
    }

    /// Strips browser clipboard wrapper markers when present.
    private static String extractClipboardFragment(String html) {
        int s = html.indexOf(START_FRAGMENT);
        int e = html.indexOf(END_FRAGMENT);
        if (s >= 0 && e > s) {
            return html.substring(s + START_FRAGMENT.length(), e);
        }
        return html;
    }

    /// Parses `#rgb`, `#rrggbb`, or `rgb(r, g, b)` CSS color strings into sRGB {@link Color}.
    private static @Nullable Color parseCSSColor(String raw) {
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.startsWith("#")) {
            try {
                if (s.length() == 4) {
                    int r = Integer.parseInt(s.substring(1, 2), 16) * 17;
                    int g = Integer.parseInt(s.substring(2, 3), 16) * 17;
                    int b = Integer.parseInt(s.substring(3, 4), 16) * 17;
                    return Color.srgb8(r, g, b, 255);
                }
                if (s.length() == 7 || s.length() == 9) {
                    int r = Integer.parseInt(s.substring(1, 3), 16);
                    int g = Integer.parseInt(s.substring(3, 5), 16);
                    int b = Integer.parseInt(s.substring(5, 7), 16);
                    int a = s.length() == 9 ? Integer.parseInt(s.substring(7, 9), 16) : 255;
                    return Color.srgb8(r, g, b, a);
                }
            } catch (NumberFormatException _) {
                return null;
            }
        }
        if (s.startsWith("rgb(") && s.endsWith(")")) {
            String[] parts = s.substring(4, s.length() - 1).split(",");
            if (parts.length == 3) {
                try {
                    int r = Math.clamp(Integer.parseInt(parts[0].trim()), 0, 255);
                    int g = Math.clamp(Integer.parseInt(parts[1].trim()), 0, 255);
                    int b = Math.clamp(Integer.parseInt(parts[2].trim()), 0, 255);
                    return Color.srgb8(r, g, b, 255);
                } catch (NumberFormatException _) {
                    return null;
                }
            }
        }
        return null;
    }

    /// Decodes named, decimal, and hexadecimal HTML character references.
    private static String unescapeHTML(String text) {
        if (text.indexOf('&') < 0) return text;
        var sb = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '&') {
                int semi = text.indexOf(';', i + 1);
                if (semi > i + 1 && semi - i <= 12) {
                    String ent = text.substring(i + 1, semi);
                    @Nullable String decoded = switch (ent) {
                        case "amp" -> "&";
                        case "lt" -> "<";
                        case "gt" -> ">";
                        case "quot" -> "\"";
                        case "apos" -> "'";
                        case "nbsp" -> "\u00A0";
                        default -> decodeNumericEntity(ent);
                    };
                    if (decoded != null) {
                        sb.append(decoded);
                        i = semi + 1;
                        continue;
                    }
                }
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    /// Decodes `#123` or `#x1F` numeric character references.
    private static @Nullable String decodeNumericEntity(String ent) {
        if (!ent.startsWith("#")) return null;
        try {
            int cp = ent.length() > 2 && (ent.charAt(1) == 'x' || ent.charAt(1) == 'X')
                    ? Integer.parseInt(ent.substring(2), 16)
                    : Integer.parseInt(ent.substring(1), 10);
            if (Character.isValidCodePoint(cp)) {
                return new String(Character.toChars(cp));
            }
        } catch (NumberFormatException _) {
            return null;
        }
        return null;
    }
}
