package org.glavo.oruto.widgets.document;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.text.TextLayoutResult;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable shaped layout tree for rich-document blocks, shared by editing, pagination, and PDF export.
@NotNullByDefault
sealed interface LaidOutBlock
        permits LaidOutBlock.LaidOutText,
        LaidOutBlock.LaidOutCode,
        LaidOutBlock.LaidOutRule,
        LaidOutBlock.LaidOutPageBreak,
        LaidOutBlock.LaidOutImage,
        LaidOutBlock.LaidOutBlockquote,
        LaidOutBlock.LaidOutTable {
    /// Stable ID of the source block.
    DocumentNodeId id();

    /// Tree path to the source block.
    int[] blockPath();

    /// Total occupied width in logical px.
    float width();

    /// Total occupied height in logical px (including vertical block spacing).
    float height();

    /// Inline background highlight rectangle in block-local text coordinates.
    record InlineHighlight(int startUTF16, int endUTF16, Color color, boolean pill) {}

    /// Hyperlink hit target spanning {@code [startUTF16, endUTF16)} inside a text block.
    record InlineLinkTarget(int startUTF16, int endUTF16, String href) {}

    /// Rendered bullet, ordinal number, or interactive task checkbox marker alongside a list item.
    record ListMarker(DocumentBlock.ListKind kind, String label, boolean checked, float x, float y, float size) {
        /// Returns the local hit rectangle for toggling a task checkbox.
        Rect checkboxRect() {
            return new Rect(x, y, size, size);
        }
    }

    /// Active IME preedit span rendered inline inside a leaf block without mutating {@link RichDocument}.
    record PreeditRange(int startUTF16, int endUTF16, @Unmodifiable List<org.glavo.oruto.spi.ime.IMECompositionClause> clauses) {}

    /// Shaped paragraph, heading, or list item block.
    record LaidOutText(
            DocumentNodeId id,
            int[] blockPath,
            DocumentBlock.TextContainerBlock block,
            TextLayoutResult layout,
            @Unmodifiable List<InlineHighlight> highlights,
            @Unmodifiable List<InlineLinkTarget> links,
            float contentX,
            float contentY,
            float spaceBefore,
            float spaceAfter,
            float width,
            float height,
            @Nullable ListMarker marker,
            @Nullable PreeditRange preedit,
            float baseFontSize
    ) implements LaidOutBlock {}

    /// Shaped fenced code block.
    record LaidOutCode(
            DocumentNodeId id,
            int[] blockPath,
            DocumentBlock.CodeBlock block,
            TextLayoutResult layout,
            float contentX,
            float contentY,
            float spaceBefore,
            float spaceAfter,
            float width,
            float height,
            @Nullable PreeditRange preedit
    ) implements LaidOutBlock {}

    /// Horizontal rule divider.
    record LaidOutRule(DocumentNodeId id, int[] blockPath, float width, float height) implements LaidOutBlock {}

    /// Explicit page break marker (visible indicator in pageless mode, forced split in paginated mode).
    record LaidOutPageBreak(DocumentNodeId id, int[] blockPath, float width, float height) implements LaidOutBlock {}

    /// Placed image block with optional caption layout.
    record LaidOutImage(
            DocumentNodeId id,
            int[] blockPath,
            DocumentBlock.ImageBlock block,
            Rect imageRect,
            @Nullable TextLayoutResult captionLayout,
            float captionX,
            float captionY,
            float width,
            float height
    ) implements LaidOutBlock {}

    /// Container blockquote with left accent rail and laid-out children.
    record LaidOutBlockquote(
            DocumentNodeId id,
            int[] blockPath,
            @Unmodifiable List<LaidOutBlock> children,
            float[] childY,
            float indentX,
            float width,
            float height
    ) implements LaidOutBlock {}

    /// Laid-out rich table with column geometry, row heights, and nested cell block layouts.
    record LaidOutTable(
            DocumentNodeId id,
            int[] blockPath,
            DocumentBlock.TableBlock block,
            float[] colX,
            float[] colW,
            float[] rowY,
            float[] rowH,
            @Unmodifiable List<LaidOutTableCell> cells,
            float width,
            float height
    ) implements LaidOutBlock {}

    /// Geometry and laid-out child blocks inside one table cell.
    record LaidOutTableCell(
            int row,
            int col,
            int cellIndex,
            int colSpan,
            int rowSpan,
            boolean header,
            @Nullable Color background,
            DocumentBlock.CellVerticalAlign verticalAlign,
            Rect rect,
            @Unmodifiable List<LaidOutBlock> blocks,
            float[] blockY
    ) {}
}
