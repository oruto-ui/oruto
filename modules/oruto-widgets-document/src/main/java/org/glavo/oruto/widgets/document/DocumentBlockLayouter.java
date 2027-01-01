package org.glavo.oruto.widgets.document;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.font.FontManager;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.text.FontSlant;
import org.glavo.oruto.text.FontSynthesis;
import org.glavo.oruto.spi.ime.IMECompositionClause;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.Hyphens;
import org.glavo.oruto.text.InlineEmbed;
import org.glavo.oruto.text.LineExclusion;
import org.glavo.oruto.text.ParagraphFormat;
import org.glavo.oruto.text.RubyAnnotation;
import org.glavo.oruto.text.RubyPosition;
import org.glavo.oruto.text.TextBaseline;
import org.glavo.oruto.text.TextDecoration;
import org.glavo.oruto.text.TextDecorationLine;
import org.glavo.oruto.text.TextDecorationStyle;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextOverflow;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Shapes individual {@link DocumentBlock}s via {@link TextLayoutEngine}, resolving fonts,
/// marks, list markers, table cell grids, float exclusions, and transient IME preedit overlays.
@NotNullByDefault
final class DocumentBlockLayouter {
    /// Horizontal padding reserved inside table cells.
    static final float CELL_PAD_X = 10f;
    /// Vertical padding reserved inside table cells.
    static final float CELL_PAD_Y = 7f;
    /// Base indentation step per list nesting level.
    static final float LIST_INDENT_STEP = 24f;
    /// Gap between list marker glyph and text content.
    static final float LIST_MARKER_GAP = 8f;
    /// Blockquote accent indent width.
    static final float QUOTE_INDENT = 18f;
    /// Horizontal/vertical padding inside fenced code blocks.
    static final float CODE_PAD_X = 12f;
    /// Vertical padding inside fenced code blocks.
    static final float CODE_PAD_Y = 10f;
    /// Relative scale used for superscript and subscript runs.
    private static final float SCRIPT_SCALE = 0.72f;

    /// Active shaping engine (bound to {@code UIRuntime#textLayoutEngine()} when hosted).
    private TextLayoutEngine engine;

    /// Creates a layouter backed by a standalone default-dictionary engine.
    DocumentBlockLayouter() {
        this(TextLayoutEngine.withDefaultDictionaries());
    }

    /// Creates a layouter sharing the supplied {@link TextLayoutEngine}.
    DocumentBlockLayouter(TextLayoutEngine engine) {
        this.engine = engine;
    }

    /// Rebinds this layouter to the host runtime's shared {@link TextLayoutEngine}.
    void useEngine(TextLayoutEngine engine) {
        this.engine = engine;
    }

    /// Active IME preedit injection targeting a single leaf block path.
    record ActivePreedit(int[] blockPath, int startOffset, int endOffset, String text,
                         @Unmodifiable List<IMECompositionClause> clauses) {}

    /// Shapes one top-level or nested block at {@code availableWidth}.
    LaidOutBlock layout(
            DocumentBlock block,
            int[] blockPath,
            float availableWidth,
            Theme theme,
            Environment env,
            long revision,
            @Nullable String listOrdinal,
            FieldResolver fields,
            @Nullable ActivePreedit preedit,
            List<LineExclusion> exclusions
    ) {
        float width = Math.max(24f, availableWidth);
        return switch (block) {
            case DocumentBlock.TextContainerBlock tc -> layoutTextBlock(
                    tc, blockPath, width, theme, env, revision, listOrdinal, fields, preedit, exclusions);
            case DocumentBlock.CodeBlock code -> layoutCodeBlock(
                    code, blockPath, width, theme, env, revision, preedit);
            case DocumentBlock.HorizontalRuleBlock rule -> new LaidOutBlock.LaidOutRule(
                    rule.id(), blockPath, width, 20f);
            case DocumentBlock.PageBreakBlock pb -> new LaidOutBlock.LaidOutPageBreak(
                    pb.id(), blockPath, width, 26f);
            case DocumentBlock.ImageBlock img -> layoutImageBlock(
                    img, blockPath, width, theme, env, revision);
            case DocumentBlock.BlockquoteBlock quote -> layoutBlockquote(
                    quote, blockPath, width, theme, env, revision, fields, preedit);
            case DocumentBlock.TableBlock table -> layoutTable(
                    table, blockPath, width, theme, env, revision, fields, preedit);
        };
    }

    /// Computes heading/body base font size and weight from theme typography and text scale.
    static float baseFontSize(DocumentBlock.TextContainerBlock block, Theme theme, float textScale) {
        float body = theme.metrics().fontMd() * textScale;
        return switch (block) {
            case DocumentBlock.HeadingBlock h -> switch (h.level()) {
                case 1 -> body * 1.90f;
                case 2 -> body * 1.50f;
                case 3 -> body * 1.25f;
                case 4 -> body * 1.10f;
                case 5 -> body * 0.98f;
                default -> body * 0.90f;
            };
            case DocumentBlock.ParagraphBlock _, DocumentBlock.ListItemBlock _ -> body;
        };
    }

    /// Shapes a paragraph, heading, or list item including inline marks, embeds, fields, and optional IME preedit.
    private LaidOutBlock.LaidOutText layoutTextBlock(
            DocumentBlock.TextContainerBlock block,
            int[] blockPath,
            float availableWidth,
            Theme theme,
            Environment env,
            long revision,
            @Nullable String listOrdinal,
            FieldResolver fields,
            @Nullable ActivePreedit preedit,
            List<LineExclusion> exclusions
    ) {
        var style = block.style();
        float textScale = env.get(Environment.TEXT_SCALE);
        float baseSize = baseFontSize(block, theme, textScale);
        float baseWeight = block instanceof DocumentBlock.HeadingBlock ? 700f : 400f;
        float startIndent = style.startIndent();
        float endIndent = style.endIndent();
        float markerWidth = 0f;
        @Nullable LaidOutBlock.ListMarker marker = null;
        if (block instanceof DocumentBlock.ListItemBlock li) {
            float listIndent = (li.indentLevel() + 1) * LIST_INDENT_STEP;
            startIndent += listIndent;
            markerWidth = LIST_INDENT_STEP;
            String label = switch (li.kind()) {
                case BULLET -> switch (li.indentLevel() % 3) {
                    case 0 -> "•";
                    case 1 -> "◦";
                    default -> "▪";
                };
                case ORDERED -> (listOrdinal != null ? listOrdinal : "1") + ".";
                case TASK -> li.checked() ? "☑" : "☐";
            };
            float mx = Math.max(0f, startIndent - LIST_INDENT_STEP + 2f);
            float my = style.spaceBefore() + Math.max(0f, (baseSize - 14f) * 0.4f);
            marker = new LaidOutBlock.ListMarker(li.kind(), label, li.checked(), mx, my, Math.max(14f, baseSize));
        }

        float contentX = startIndent;
        float contentW = Math.max(16f, availableWidth - startIndent - endIndent);
        var defaultFg = theme.palette().textPrimary();
        var defaultStyle = buildTextStyle(TextMarkStyle.DEFAULT, baseSize, baseWeight, defaultFg, style.lineHeightMultiplier(), theme, env);

        var highlights = new ArrayList<LaidOutBlock.InlineHighlight>();
        var links = new ArrayList<LaidOutBlock.InlineLinkTarget>();
        var paraBuilder = TextParagraph.builder();
        int embedId = 1;
        int docOffset = 0;

        @Nullable ActivePreedit matchingPreedit = (preedit != null && Arrays.equals(preedit.blockPath(), blockPath))
                ? preedit : null;
        boolean preeditInserted = false;
        @Nullable LaidOutBlock.PreeditRange preeditRange = null;

        for (var node : block.inlines()) {
            int nodeLen = node.inlineLength();
            if (matchingPreedit != null && !preeditInserted
                    && matchingPreedit.startOffset() >= docOffset
                    && matchingPreedit.startOffset() < docOffset + nodeLen
                    && node instanceof InlineNode.TextRun run) {
                int rel = matchingPreedit.startOffset() - docOffset;
                String before = run.text().substring(0, rel);
                String after = run.text().substring(rel);
                var ts = buildTextStyle(run.marks(), baseSize, baseWeight, defaultFg, style.lineHeightMultiplier(), theme, env);
                if (!before.isEmpty()) {
                    recordSpanExtras(docOffset, before.length(), run.marks(), theme, highlights, links);
                    paraBuilder.append(before, ts);
                }
                int preStart = paraBuilder.build().text().length();
                var preTs = buildPreeditStyle(run.marks(), baseSize, baseWeight, defaultFg, style.lineHeightMultiplier(), theme, env);
                paraBuilder.append(matchingPreedit.text(), preTs);
                preeditRange = new LaidOutBlock.PreeditRange(preStart, preStart + matchingPreedit.text().length(), matchingPreedit.clauses());
                preeditInserted = true;
                if (!after.isEmpty()) {
                    recordSpanExtras(docOffset + rel + matchingPreedit.text().length(), after.length(), run.marks(), theme, highlights, links);
                    paraBuilder.append(after, ts);
                }
                docOffset += nodeLen;
                continue;
            }
            switch (node) {
                case InlineNode.TextRun run -> {
                    var ts = buildTextStyle(run.marks(), baseSize, baseWeight, defaultFg, style.lineHeightMultiplier(), theme, env);
                    recordSpanExtras(docOffset + (preeditInserted && matchingPreedit != null ? matchingPreedit.text().length() : 0),
                            run.text().length(), run.marks(), theme, highlights, links);
                    if (run.marks().rubyText() != null) {
                        paraBuilder.appendRuby(run.text(), ts, new RubyAnnotation(run.marks().rubyText(), 0.55f, RubyPosition.OVER));
                    } else {
                        paraBuilder.append(run.text(), ts);
                    }
                }
                case InlineNode.InlineBreak _ -> paraBuilder.append("\n", defaultStyle);
                case InlineNode.InlineImage img -> paraBuilder.appendEmbed(
                        new InlineEmbed(embedId++, img.width(), img.height(), img.height() * 0.8f));
                case InlineNode.InlineField field -> {
                    var ts = buildTextStyle(field.marks(), baseSize, baseWeight, defaultFg, style.lineHeightMultiplier(), theme, env);
                    paraBuilder.append(fields.resolve(field.kind()), ts);
                }
            }
            docOffset += nodeLen;
        }
        if (matchingPreedit != null && !preeditInserted) {
            int preStart = paraBuilder.build().text().length();
            var preTs = buildPreeditStyle(TextMarkStyle.DEFAULT, baseSize, baseWeight, defaultFg, style.lineHeightMultiplier(), theme, env);
            paraBuilder.append(matchingPreedit.text(), preTs);
            preeditRange = new LaidOutBlock.PreeditRange(preStart, preStart + matchingPreedit.text().length(), matchingPreedit.clauses());
        }
        if (paraBuilder.build().text().isEmpty()) {
            // Preserve a baseline height for empty paragraphs.
            paraBuilder.append("", defaultStyle);
        }

        var paragraph = paraBuilder.build();
        var format = ParagraphFormat.DEFAULT
                .withFirstLineIndent(style.firstLineIndent())
                .withTabStops(style.tabStops())
                .withExclusions(exclusions);
        var direction = style.direction() != null ? style.direction() : env.get(Environment.TEXT_DIRECTION);
        var writingMode = env.get(Environment.WRITING_MODE);
        var locale = env.get(Environment.LOCALE);
        var constraints = new TextLayoutConstraints(
                contentW, writingMode, direction, style.alignment(), revision, 64,
                Integer.MAX_VALUE, TextOverflow.CLIP, Hyphens.MANUAL, null, locale, TextBaseline.AUTO, format);
        var layout = engine.layout(paragraph, constraints);
        float totalH = style.spaceBefore() + Math.max(baseSize * style.lineHeightMultiplier(), layout.extent().height()) + style.spaceAfter();
        return new LaidOutBlock.LaidOutText(
                block.id(), blockPath, block, layout,
                highlights.isEmpty() ? List.of() : List.copyOf(highlights),
                links.isEmpty() ? List.of() : List.copyOf(links),
                contentX, style.spaceBefore(), style.spaceBefore(), style.spaceAfter(),
                availableWidth, totalH, marker, preeditRange, baseSize);
    }

    /// Shapes a fenced literal code block using monospace font styling.
    private LaidOutBlock.LaidOutCode layoutCodeBlock(
            DocumentBlock.CodeBlock code,
            int[] blockPath,
            float availableWidth,
            Theme theme,
            Environment env,
            long revision,
            @Nullable ActivePreedit preedit
    ) {
        float textScale = env.get(Environment.TEXT_SCALE);
        float fontSize = Math.max(10f, (theme.metrics().fontMd() - 1f) * textScale);
        var monoChain = resolveFontChain(env, theme, "JetBrains Mono", 400f, FontSlant.NORMAL, fontSize);
        var textStyle = TextStyle.builder(monoChain, fontSize)
                .color(theme.palette().textPrimary())
                .lineHeightMultiplier(1.45f)
                .build();
        String text = code.code();
        @Nullable LaidOutBlock.PreeditRange preRange = null;
        if (preedit != null && Arrays.equals(preedit.blockPath(), blockPath)) {
            int pos = Math.clamp(preedit.startOffset(), 0, text.length());
            text = text.substring(0, pos) + preedit.text() + text.substring(pos);
            preRange = new LaidOutBlock.PreeditRange(pos, pos + preedit.text().length(), preedit.clauses());
        }
        float innerW = Math.max(24f, availableWidth - CODE_PAD_X * 2f);
        var para = TextParagraph.of(text, textStyle);
        var constraints = new TextLayoutConstraints(
                innerW, WritingMode.HORIZONTAL_TB, TextDirection.LTR,
                org.glavo.oruto.text.TextAlign.START, revision, 64,
                Integer.MAX_VALUE, TextOverflow.CLIP, Hyphens.NONE, null,
                Locale.ROOT, TextBaseline.AUTO, ParagraphFormat.DEFAULT);
        var layout = engine.layout(para, constraints);
        float spaceBefore = code.style().spaceBefore();
        float spaceAfter = code.style().spaceAfter();
        float bodyH = Math.max(fontSize * 1.45f, layout.extent().height()) + CODE_PAD_Y * 2f;
        return new LaidOutBlock.LaidOutCode(
                code.id(), blockPath, code, layout, CODE_PAD_X, spaceBefore + CODE_PAD_Y,
                spaceBefore, spaceAfter, availableWidth, spaceBefore + bodyH + spaceAfter, preRange);
    }

    /// Lays out a standalone or floated image block with optional caption.
    private LaidOutBlock.LaidOutImage layoutImageBlock(
            DocumentBlock.ImageBlock img,
            int[] blockPath,
            float availableWidth,
            Theme theme,
            Environment env,
            long revision
    ) {
        float w = switch (img.align()) {
            case FULL_WIDTH -> availableWidth;
            default -> Math.min(img.width(), availableWidth);
        };
        float scale = w / img.width();
        float h = img.height() * scale;
        float x = switch (img.align()) {
            case INLINE_CENTER -> Math.max(0f, (availableWidth - w) * 0.5f);
            case FLOAT_END -> Math.max(0f, availableWidth - w);
            case FLOAT_START, FULL_WIDTH -> 0f;
        };
        float totalH = h + 10f;
        @Nullable TextLayoutResult captionLayout = null;
        float capY = h + 4f;
        if (img.caption() != null) {
            float capSize = Math.max(10f, theme.metrics().fontMd() * 0.85f * env.get(Environment.TEXT_SCALE));
            var capChain = resolveFontChain(env, theme, null, 400f, FontSlant.ITALIC, capSize);
            var capStyle = TextStyle.builder(capChain, capSize).color(theme.palette().textSecondary()).build();
            var constraints = new TextLayoutConstraints(
                    availableWidth, env.get(Environment.WRITING_MODE), env.get(Environment.TEXT_DIRECTION),
                    org.glavo.oruto.text.TextAlign.CENTER, revision, 16,
                    Integer.MAX_VALUE, TextOverflow.CLIP, Hyphens.MANUAL, null,
                    env.get(Environment.LOCALE), TextBaseline.AUTO, ParagraphFormat.DEFAULT);
            captionLayout = engine.layout(TextParagraph.of(img.caption(), capStyle), constraints);
            totalH += captionLayout.extent().height() + 6f;
        }
        return new LaidOutBlock.LaidOutImage(
                img.id(), blockPath, img, new Rect(x, 4f, w, h), captionLayout, 0f, capY, availableWidth, totalH);
    }

    /// Recursively lays out blockquote children indented beyond the left accent rail.
    private LaidOutBlock.LaidOutBlockquote layoutBlockquote(
            DocumentBlock.BlockquoteBlock quote,
            int[] blockPath,
            float availableWidth,
            Theme theme,
            Environment env,
            long revision,
            FieldResolver fields,
            @Nullable ActivePreedit preedit
    ) {
        float innerW = Math.max(24f, availableWidth - QUOTE_INDENT);
        var children = new ArrayList<LaidOutBlock>(quote.children().size());
        float[] childY = new float[quote.children().size()];
        float y = quote.style().spaceBefore();
        for (int i = 0; i < quote.children().size(); i++) {
            childY[i] = y;
            var laid = layout(quote.children().get(i), RichDocument.append(blockPath, i),
                    innerW, theme, env, revision, null, fields, preedit, List.of());
            children.add(laid);
            y += laid.height();
        }
        y += quote.style().spaceAfter();
        return new LaidOutBlock.LaidOutBlockquote(
                quote.id(), blockPath, List.copyOf(children), childY, QUOTE_INDENT, availableWidth, y);
    }

    /// Lays out a table grid resolving column widths, merged cell spans, and row heights.
    private LaidOutBlock.LaidOutTable layoutTable(
            DocumentBlock.TableBlock table,
            int[] blockPath,
            float availableWidth,
            Theme theme,
            Environment env,
            long revision,
            FieldResolver fields,
            @Nullable ActivePreedit preedit
    ) {
        int colCount = table.columnCount();
        int rowCount = table.rows().size();
        float weightSum = 0f;
        for (float w : table.columnWeights()) weightSum += w;
        float[] colX = new float[colCount];
        float[] colW = new float[colCount];
        float cx = 0f;
        for (int c = 0; c < colCount; c++) {
            colX[c] = cx;
            colW[c] = availableWidth * (table.columnWeights().get(c) / weightSum);
            cx += colW[c];
        }

        // First pass: lay out each cell respecting colSpan widths and compute minimum row heights.
        boolean[][] occupied = new boolean[rowCount][colCount];
        float[] rowH = new float[rowCount];
        Arrays.fill(rowH, 30f);

        record PlacedDraft(int row, int col, int cellIdx, DocumentBlock.TableCellNode cell,
                           boolean header, List<LaidOutBlock> blocks, float contentH) {}
        var drafts = new ArrayList<PlacedDraft>();
        for (int r = 0; r < rowCount; r++) {
            var row = table.rows().get(r);
            int cCursor = 0;
            for (int ci = 0; ci < row.cells().size(); ci++) {
                while (cCursor < colCount && occupied[r][cCursor]) cCursor++;
                if (cCursor >= colCount) break;
                var cell = row.cells().get(ci);
                int cSpan = Math.min(cell.colSpan(), colCount - cCursor);
                int rSpan = Math.min(cell.rowSpan(), rowCount - r);
                for (int dr = 0; dr < rSpan; dr++) {
                    for (int dc = 0; dc < cSpan; dc++) {
                        occupied[r + dr][cCursor + dc] = true;
                    }
                }
                float spanW = 0f;
                for (int dc = 0; dc < cSpan; dc++) spanW += colW[cCursor + dc];
                float innerW = Math.max(12f, spanW - CELL_PAD_X * 2f);
                var laidBlocks = new ArrayList<LaidOutBlock>(cell.blocks().size());
                float totalH = 0f;
                for (int bi = 0; bi < cell.blocks().size(); bi++) {
                    int[] childPath = RichDocument.append(blockPath, r, ci, bi);
                    var b = layout(cell.blocks().get(bi), childPath, innerW, theme, env, revision, null, fields, preedit, List.of());
                    laidBlocks.add(b);
                    totalH += b.height();
                }
                float requiredH = Math.max(28f, totalH + CELL_PAD_Y * 2f);
                if (rSpan == 1) {
                    rowH[r] = Math.max(rowH[r], requiredH);
                }
                drafts.add(new PlacedDraft(r, cCursor, ci, cell, row.header(), laidBlocks, totalH));
                cCursor += cSpan;
            }
        }
        // Distribute excess height from multi-row spanning cells across their spanned rows.
        for (var d : drafts) {
            int rSpan = Math.min(d.cell().rowSpan(), rowCount - d.row());
            if (rSpan > 1) {
                float covered = 0f;
                for (int dr = 0; dr < rSpan; dr++) covered += rowH[d.row() + dr];
                float needed = d.contentH() + CELL_PAD_Y * 2f;
                if (needed > covered) {
                    float extra = (needed - covered) / rSpan;
                    for (int dr = 0; dr < rSpan; dr++) rowH[d.row() + dr] += extra;
                }
            }
        }
        float[] rowY = new float[rowCount];
        float ry = 4f;
        for (int r = 0; r < rowCount; r++) {
            rowY[r] = ry;
            ry += rowH[r];
        }
        var cells = new ArrayList<LaidOutBlock.LaidOutTableCell>(drafts.size());
        for (var d : drafts) {
            int cSpan = Math.min(d.cell().colSpan(), colCount - d.col());
            int rSpan = Math.min(d.cell().rowSpan(), rowCount - d.row());
            float w = 0f;
            for (int dc = 0; dc < cSpan; dc++) w += colW[d.col() + dc];
            float h = 0f;
            for (int dr = 0; dr < rSpan; dr++) h += rowH[d.row() + dr];
            float[] by = new float[d.blocks().size()];
            float offset = switch (d.cell().verticalAlign()) {
                case TOP -> CELL_PAD_Y;
                case MIDDLE -> Math.max(CELL_PAD_Y, (h - d.contentH()) * 0.5f);
                case BOTTOM -> Math.max(CELL_PAD_Y, h - d.contentH() - CELL_PAD_Y);
            };
            float cyLocal = offset;
            for (int bi = 0; bi < d.blocks().size(); bi++) {
                by[bi] = cyLocal;
                cyLocal += d.blocks().get(bi).height();
            }
            cells.add(new LaidOutBlock.LaidOutTableCell(
                    d.row(), d.col(), d.cellIdx(), cSpan, rSpan, d.header(),
                    d.cell().background(), d.cell().verticalAlign(),
                    new Rect(colX[d.col()], rowY[d.row()], w, h),
                    List.copyOf(d.blocks()), by));
        }
        return new LaidOutBlock.LaidOutTable(
                table.id(), blockPath, table, colX, colW, rowY, rowH,
                List.copyOf(cells), availableWidth, ry + 8f);
    }

    /// Computes sequential list ordinals for contiguous ordered sibling items.
    static String formatOrdinal(int index, int indentLevel) {
        return switch (indentLevel % 3) {
            case 0 -> Integer.toString(index);
            case 1 -> toAlpha(index);
            default -> toRoman(index);
        };
    }

    /// Converts 1-based ordinal to lowercase alphabetic label (`a`, `b`, ...).
    private static String toAlpha(int n) {
        int v = Math.max(1, n);
        var sb = new StringBuilder();
        while (v > 0) {
            v--;
            sb.append((char) ('a' + (v % 26)));
            v /= 26;
        }
        return sb.reverse().toString();
    }

    /// Converts 1-based ordinal to lowercase Roman numeral string.
    private static String toRoman(int n) {
        int[] vals = {100, 90, 50, 40, 10, 9, 5, 4, 1};
        String[] syms = {"c", "xc", "l", "xl", "x", "ix", "v", "iv", "i"};
        int v = Math.max(1, Math.min(399, n));
        var sb = new StringBuilder();
        for (int i = 0; i < vals.length; i++) {
            while (v >= vals[i]) {
                sb.append(syms[i]);
                v -= vals[i];
            }
        }
        return sb.toString();
    }

    /// Collects background highlight pills and hyperlink hit ranges for a text span.
    private static void recordSpanExtras(
            int start, int length, TextMarkStyle marks, Theme theme,
            List<LaidOutBlock.InlineHighlight> highlights,
            List<LaidOutBlock.InlineLinkTarget> links) {
        int end = start + length;
        if (marks.background() != null) {
            highlights.add(new LaidOutBlock.InlineHighlight(start, end, marks.background(), false));
        } else if (marks.code()) {
            highlights.add(new LaidOutBlock.InlineHighlight(start, end, theme.palette().surfaceSubtle(), true));
        }
        if (marks.linkHref() != null) {
            links.add(new LaidOutBlock.InlineLinkTarget(start, end, marks.linkHref()));
        }
    }

    /// Builds a {@link TextStyle} matching {@code marks} and active theme typography.
    private static TextStyle buildTextStyle(
            TextMarkStyle marks, float baseSize, float baseWeight, Color defaultFg,
            float lineHeightMultiplier, Theme theme, Environment env) {
        float textScale = env.get(Environment.TEXT_SCALE);
        float size = marks.fontSize() != null ? marks.fontSize() * textScale : baseSize;
        if (marks.superscript() || marks.subscript()) size *= SCRIPT_SCALE;
        float weight = marks.bold() ? Math.max(700f, baseWeight) : baseWeight;
        var slant = marks.italic() ? FontSlant.ITALIC : FontSlant.NORMAL;
        @Nullable String family = marks.code() ? "JetBrains Mono" : marks.fontFamily();
        var chain = resolveFontChain(env, theme, family, weight, slant, size);
        Color fg = marks.foreground() != null ? marks.foreground()
                : marks.linkHref() != null ? theme.palette().accent()
                : defaultFg;
        var dec = TextDecoration.NONE;
        boolean ul = marks.underline() || marks.linkHref() != null;
        boolean st = marks.strikethrough();
        if (ul && st) dec = TextDecoration.of(TextDecorationLine.UNDERLINE, TextDecorationLine.STRIKETHROUGH);
        else if (ul) dec = TextDecoration.UNDERLINE;
        else if (st) dec = TextDecoration.STRIKETHROUGH;
        return TextStyle.builder(chain, size)
                .color(fg)
                .lineHeightMultiplier(lineHeightMultiplier)
                .decoration(dec)
                .build();
    }

    /// Builds a style for active IME preedit runs with a distinct underline.
    private static TextStyle buildPreeditStyle(
            TextMarkStyle marks, float baseSize, float baseWeight, Color defaultFg,
            float lineHeightMultiplier, Theme theme, Environment env) {
        var base = buildTextStyle(marks, baseSize, baseWeight, defaultFg, lineHeightMultiplier, theme, env);
        return base.withDecoration(TextDecoration.UNDERLINE.withStyle(TextDecorationStyle.SOLID));
    }

    /// Resolves a {@link FontFallbackChain} using the environment's {@link FontManager} when available.
    static FontFallbackChain resolveFontChain(
            Environment env, Theme theme, @Nullable String preferredFamily,
            float weight, FontSlant slant, float fontSize) {
        @Nullable FontManager fm = env.get(Environment.FONT_MANAGER);
        if (fm != null) {
            var families = new ArrayList<String>();
            if (preferredFamily != null && !preferredFamily.isBlank()) families.add(preferredFamily);
            families.add("sans-serif");
            return fm.resolveChain(families, weight, slant, FontSynthesis.ALL, env.get(Environment.LOCALE),
                    100f, fontSize, false);
        }
        return env.get(TextWidget.FONTS);
    }
}
