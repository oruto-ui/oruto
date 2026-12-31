package org.glavo.oruto.widgets.document;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable structural block node inside a {@link RichDocument}.
@NotNullByDefault
public sealed interface DocumentBlock
        permits DocumentBlock.TextContainerBlock,
        DocumentBlock.BlockquoteBlock,
        DocumentBlock.CodeBlock,
        DocumentBlock.HorizontalRuleBlock,
        DocumentBlock.PageBreakBlock,
        DocumentBlock.ImageBlock,
        DocumentBlock.TableBlock {
    /// Returns the stable identifier of this block.
    DocumentNodeId id();

    /// List marker semantics for {@link ListItemBlock}.
    @NotNullByDefault
    enum ListKind {
        /// Unordered bullet item (`•`, `◦`, `▪`).
        BULLET,
        /// Sequential ordered item (`1.`, `a.`, `i.`).
        ORDERED,
        /// Interactive task checklist item (`☐` / `☑`).
        TASK
    }

    /// Horizontal/float placement for {@link ImageBlock}.
    @NotNullByDefault
    enum ImageBlockAlign {
        /// Centered standalone image block.
        INLINE_CENTER,
        /// Floated to the leading inline edge with text wrapping alongside.
        FLOAT_START,
        /// Floated to the trailing inline edge with text wrapping alongside.
        FLOAT_END,
        /// Stretched across the full available column width.
        FULL_WIDTH
    }

    /// Vertical content alignment inside a {@link TableCellNode}.
    @NotNullByDefault
    enum CellVerticalAlign {
        /// Align content to the top of the cell.
        TOP,
        /// Center content vertically within the cell.
        MIDDLE,
        /// Align content to the bottom of the cell.
        BOTTOM
    }

    /// Shared sealed contract for blocks that carry normalized inline content and paragraph styling.
    @NotNullByDefault
    sealed interface TextContainerBlock extends DocumentBlock
            permits ParagraphBlock, HeadingBlock, ListItemBlock {
        /// Normalized inline children.
        @Unmodifiable List<InlineNode> inlines();

        /// Paragraph-level typographic and pagination style.
        ParagraphStyle style();

        /// Returns a copy preserving {@link #id()} with normalized {@code nextInlines}.
        TextContainerBlock withInlines(List<? extends InlineNode> nextInlines);

        /// Returns a copy preserving {@link #id()} with {@code nextStyle}.
        TextContainerBlock withStyle(ParagraphStyle nextStyle);
    }

    /// Standard body paragraph block.
    @NotNullByDefault
    record ParagraphBlock(DocumentNodeId id, @Unmodifiable List<InlineNode> inlines, ParagraphStyle style)
            implements TextContainerBlock {
        /// Validates and normalizes inline children.
        public ParagraphBlock {
            Objects.requireNonNull(id, "id");
            inlines = InlineNode.normalize(inlines);
            Objects.requireNonNull(style, "style");
        }

        /// Creates a new empty paragraph with a fresh ID and default style.
        public static ParagraphBlock empty() {
            return new ParagraphBlock(DocumentNodeId.next(), List.of(), ParagraphStyle.DEFAULT);
        }

        /// Creates a new paragraph containing plain text with default marks and style.
        public static ParagraphBlock ofText(String text) {
            return new ParagraphBlock(DocumentNodeId.next(),
                    text.isEmpty() ? List.of() : List.of(new InlineNode.TextRun(text, TextMarkStyle.DEFAULT)),
                    ParagraphStyle.DEFAULT);
        }

        @Override public ParagraphBlock withInlines(List<? extends InlineNode> nextInlines) {
            return new ParagraphBlock(id, InlineNode.normalize(nextInlines), style);
        }

        @Override public ParagraphBlock withStyle(ParagraphStyle nextStyle) {
            return new ParagraphBlock(id, inlines, nextStyle);
        }
    }

    /// Section heading block with level in {@code 1..6}.
    @NotNullByDefault
    record HeadingBlock(DocumentNodeId id, int level, @Unmodifiable List<InlineNode> inlines, ParagraphStyle style)
            implements TextContainerBlock {
        /// Validates heading level and normalizes inline children.
        public HeadingBlock {
            Objects.requireNonNull(id, "id");
            if (level < 1 || level > 6) {
                throw new IllegalArgumentException("Heading level must be in 1..6: " + level);
            }
            inlines = InlineNode.normalize(inlines);
            Objects.requireNonNull(style, "style");
        }

        /// Creates a new heading block with a fresh ID and {@link ParagraphStyle#HEADING_DEFAULT}.
        public static HeadingBlock ofText(int level, String text) {
            return new HeadingBlock(DocumentNodeId.next(), level,
                    text.isEmpty() ? List.of() : List.of(new InlineNode.TextRun(text, TextMarkStyle.DEFAULT)),
                    ParagraphStyle.HEADING_DEFAULT);
        }

        /// Returns a copy preserving {@link #id()} with updated heading {@code nextLevel}.
        public HeadingBlock withLevel(int nextLevel) {
            return new HeadingBlock(id, nextLevel, inlines, style);
        }

        @Override public HeadingBlock withInlines(List<? extends InlineNode> nextInlines) {
            return new HeadingBlock(id, level, InlineNode.normalize(nextInlines), style);
        }

        @Override public HeadingBlock withStyle(ParagraphStyle nextStyle) {
            return new HeadingBlock(id, level, inlines, nextStyle);
        }
    }

    /// Bullet, ordered, or task list item block with nesting level in {@code 0..8}.
    @NotNullByDefault
    record ListItemBlock(
            DocumentNodeId id,
            ListKind kind,
            int indentLevel,
            boolean checked,
            @Unmodifiable List<InlineNode> inlines,
            ParagraphStyle style
    ) implements TextContainerBlock {
        /// Validates list kind, nesting bounds, and normalizes inline children.
        public ListItemBlock {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(kind, "kind");
            if (indentLevel < 0 || indentLevel > 8) {
                throw new IllegalArgumentException("indentLevel must be in 0..8: " + indentLevel);
            }
            inlines = InlineNode.normalize(inlines);
            Objects.requireNonNull(style, "style");
        }

        /// Creates a new list item with fresh ID and default style.
        public static ListItemBlock ofText(ListKind kind, int indentLevel, boolean checked, String text) {
            return new ListItemBlock(DocumentNodeId.next(), kind, indentLevel, checked,
                    text.isEmpty() ? List.of() : List.of(new InlineNode.TextRun(text, TextMarkStyle.DEFAULT)),
                    ParagraphStyle.DEFAULT);
        }

        /// Returns a copy with updated {@code nextKind}.
        public ListItemBlock withKind(ListKind nextKind) {
            return new ListItemBlock(id, nextKind, indentLevel, checked, inlines, style);
        }

        /// Returns a copy with updated {@code nextIndentLevel}.
        public ListItemBlock withIndentLevel(int nextIndentLevel) {
            return new ListItemBlock(id, kind, nextIndentLevel, checked, inlines, style);
        }

        /// Returns a copy with updated {@code nextChecked}.
        public ListItemBlock withChecked(boolean nextChecked) {
            return new ListItemBlock(id, kind, indentLevel, nextChecked, inlines, style);
        }

        @Override public ListItemBlock withInlines(List<? extends InlineNode> nextInlines) {
            return new ListItemBlock(id, kind, indentLevel, checked, InlineNode.normalize(nextInlines), style);
        }

        @Override public ListItemBlock withStyle(ParagraphStyle nextStyle) {
            return new ListItemBlock(id, kind, indentLevel, checked, inlines, nextStyle);
        }
    }

    /// Blockquote container holding at least one child block.
    @NotNullByDefault
    record BlockquoteBlock(DocumentNodeId id, @Unmodifiable List<DocumentBlock> children, ParagraphStyle style)
            implements DocumentBlock {
        /// Validates non-null components and ensures at least one child block exists.
        public BlockquoteBlock {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(style, "style");
            children = children.isEmpty() ? List.of(ParagraphBlock.empty()) : List.copyOf(children);
        }

        /// Returns a copy preserving {@link #id()} with normalized {@code nextChildren}.
        public BlockquoteBlock withChildren(List<? extends DocumentBlock> nextChildren) {
            return new BlockquoteBlock(id, List.copyOf(nextChildren), style);
        }

        /// Returns a copy preserving {@link #id()} with {@code nextStyle}.
        public BlockquoteBlock withStyle(ParagraphStyle nextStyle) {
            return new BlockquoteBlock(id, children, nextStyle);
        }
    }

    /// Fenced literal code block with optional language hint.
    @NotNullByDefault
    record CodeBlock(DocumentNodeId id, String language, String code, ParagraphStyle style) implements DocumentBlock {
        /// Validates non-null components.
        public CodeBlock {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(language, "language");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(style, "style");
        }

        /// Returns a copy preserving {@link #id()} with {@code nextCode}.
        public CodeBlock withCode(String nextCode) {
            return new CodeBlock(id, language, nextCode, style);
        }

        /// Returns a copy preserving {@link #id()} with {@code nextLanguage}.
        public CodeBlock withLanguage(String nextLanguage) {
            return new CodeBlock(id, nextLanguage, code, style);
        }

        /// Returns a copy preserving {@link #id()} with {@code nextStyle}.
        public CodeBlock withStyle(ParagraphStyle nextStyle) {
            return new CodeBlock(id, language, code, nextStyle);
        }
    }

    /// Thematic horizontal divider block.
    @NotNullByDefault
    record HorizontalRuleBlock(DocumentNodeId id) implements DocumentBlock {
        /// Validates non-null identifier.
        public HorizontalRuleBlock {
            Objects.requireNonNull(id, "id");
        }

        /// Creates a horizontal rule with a fresh ID.
        public static HorizontalRuleBlock create() {
            return new HorizontalRuleBlock(DocumentNodeId.next());
        }
    }

    /// Explicit forced page break block honored by {@code DocumentPaginator}.
    @NotNullByDefault
    record PageBreakBlock(DocumentNodeId id) implements DocumentBlock {
        /// Validates non-null identifier.
        public PageBreakBlock {
            Objects.requireNonNull(id, "id");
        }

        /// Creates an explicit page break with a fresh ID.
        public static PageBreakBlock create() {
            return new PageBreakBlock(DocumentNodeId.next());
        }
    }

    /// Standalone or floated image block with optional caption.
    @NotNullByDefault
    record ImageBlock(
            DocumentNodeId id,
            ImageResourceId imageId,
            float width,
            float height,
            @Nullable String caption,
            ImageBlockAlign align
    ) implements DocumentBlock {
        /// Validates non-null fields and positive finite dimensions.
        public ImageBlock {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(imageId, "imageId");
            Objects.requireNonNull(align, "align");
            if (!(width > 0f) || !Float.isFinite(width) || !(height > 0f) || !Float.isFinite(height)) {
                throw new IllegalArgumentException("ImageBlock size must be finite and positive: " + width + "x" + height);
            }
            if (caption != null && caption.isEmpty()) caption = null;
        }
    }

    /// Rich table block supporting merged cells, relative column weights, and repeating header rows.
    @NotNullByDefault
    record TableBlock(
            DocumentNodeId id,
            @Unmodifiable List<TableRowNode> rows,
            @Unmodifiable List<Float> columnWeights,
            boolean repeatHeaderRow,
            float borderWidth,
            @Nullable Color borderColor
    ) implements DocumentBlock {
        /// Validates row, column weight, and border invariants.
        public TableBlock {
            Objects.requireNonNull(id, "id");
            if (rows.isEmpty()) {
                throw new IllegalArgumentException("TableBlock must contain at least one row");
            }
            rows = List.copyOf(rows);
            if (columnWeights.isEmpty()) {
                throw new IllegalArgumentException("TableBlock must contain at least one column weight");
            }
            columnWeights = List.copyOf(columnWeights);
            for (float w : columnWeights) {
                if (!(w > 0f) || !Float.isFinite(w)) {
                    throw new IllegalArgumentException("columnWeight must be finite and positive: " + w);
                }
            }
            if (!(borderWidth >= 0f) || !Float.isFinite(borderWidth)) {
                throw new IllegalArgumentException("borderWidth must be finite and non-negative: " + borderWidth);
            }
        }

        /// Returns the logical column count determined by {@link #columnWeights()}.
        public int columnCount() {
            return columnWeights.size();
        }

        /// Creates a uniform empty table with {@code rowCount} rows and {@code colCount} columns.
        public static TableBlock createEmpty(int rowCount, int colCount, boolean headerFirstRow) {
            if (rowCount < 1 || colCount < 1) {
                throw new IllegalArgumentException("Table dimensions must be >= 1: " + rowCount + "x" + colCount);
            }
            var weights = new java.util.ArrayList<Float>(colCount);
            for (int c = 0; c < colCount; c++) weights.add(1f);
            var rows = new java.util.ArrayList<TableRowNode>(rowCount);
            for (int r = 0; r < rowCount; r++) {
                var cells = new java.util.ArrayList<TableCellNode>(colCount);
                for (int c = 0; c < colCount; c++) {
                    cells.add(TableCellNode.empty());
                }
                rows.add(new TableRowNode(DocumentNodeId.next(), headerFirstRow && r == 0, cells));
            }
            return new TableBlock(DocumentNodeId.next(), rows, weights, headerFirstRow, 1f, null);
        }

        /// Returns a copy preserving {@link #id()} with updated {@code nextRows}.
        public TableBlock withRows(List<TableRowNode> nextRows) {
            return new TableBlock(id, nextRows, columnWeights, repeatHeaderRow, borderWidth, borderColor);
        }

        /// Returns a copy preserving {@link #id()} with updated {@code nextWeights}.
        public TableBlock withColumnWeights(List<Float> nextWeights) {
            return new TableBlock(id, rows, nextWeights, repeatHeaderRow, borderWidth, borderColor);
        }
    }

    /// Single row inside a {@link TableBlock}.
    @NotNullByDefault
    record TableRowNode(DocumentNodeId id, boolean header, @Unmodifiable List<TableCellNode> cells) {
        /// Validates non-null identifier and non-empty cell list.
        public TableRowNode {
            Objects.requireNonNull(id, "id");
            if (cells.isEmpty()) {
                throw new IllegalArgumentException("TableRowNode must contain at least one cell");
            }
            cells = List.copyOf(cells);
        }

        /// Returns a copy preserving {@link #id()} with updated {@code nextCells}.
        public TableRowNode withCells(List<TableCellNode> nextCells) {
            return new TableRowNode(id, header, nextCells);
        }
    }

    /// Single cell inside a {@link TableRowNode} containing at least one nested block.
    @NotNullByDefault
    record TableCellNode(
            DocumentNodeId id,
            int colSpan,
            int rowSpan,
            @Unmodifiable List<DocumentBlock> blocks,
            @Nullable Color background,
            CellVerticalAlign verticalAlign
    ) {
        /// Validates span bounds and guarantees at least one block exists inside the cell.
        public TableCellNode {
            Objects.requireNonNull(id, "id");
            if (colSpan < 1 || rowSpan < 1) {
                throw new IllegalArgumentException("Cell spans must be >= 1: " + colSpan + "x" + rowSpan);
            }
            Objects.requireNonNull(verticalAlign, "verticalAlign");
            blocks = blocks.isEmpty() ? List.of(ParagraphBlock.empty()) : List.copyOf(blocks);
        }

        /// Creates a new empty 1x1 cell containing one blank paragraph.
        public static TableCellNode empty() {
            return new TableCellNode(DocumentNodeId.next(), 1, 1,
                    List.of(ParagraphBlock.empty()), null, CellVerticalAlign.TOP);
        }

        /// Returns a copy preserving {@link #id()} with updated {@code nextBlocks}.
        public TableCellNode withBlocks(List<? extends DocumentBlock> nextBlocks) {
            return new TableCellNode(id, colSpan, rowSpan, List.copyOf(nextBlocks), background, verticalAlign);
        }

        /// Returns a copy preserving {@link #id()} with updated {@code nextBackground}.
        public TableCellNode withBackground(@Nullable Color nextBackground) {
            return new TableCellNode(id, colSpan, rowSpan, blocks, nextBackground, verticalAlign);
        }
    }
}
