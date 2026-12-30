package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.scene.Brush;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable cell description for a document {@link FlowTableWidget}.
///
/// {@link Float#NaN} for {@code paddingInline} or {@code paddingBlock} inherits the table's default padding.
///
/// @param content       reusable content specification materialized into the cell
/// @param columnSpan    number of spanned columns ({@code >= 1})
/// @param rowSpan       number of spanned rows ({@code >= 1})
/// @param alignment     alignment of {@code content} inside the padded cell box
/// @param header        whether this cell represents a header cell
/// @param background    optional cell background fill overriding row/stripe background
/// @param paddingInline horizontal cell padding in logical units, or {@link Float#NaN} to inherit
/// @param paddingBlock  vertical cell padding in logical units, or {@link Float#NaN} to inherit
@NotNullByDefault
public record FlowTableCell(
        WidgetSpec content,
        int columnSpan,
        int rowSpan,
        Alignment alignment,
        boolean header,
        @Nullable Brush background,
        float paddingInline,
        float paddingBlock
) {
    /// Validates span, alignment, and padding invariants.
    public FlowTableCell {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(alignment, "alignment");
        if (columnSpan < 1) {
            throw new IllegalArgumentException("Column span must be >= 1: " + columnSpan);
        }
        if (rowSpan < 1) {
            throw new IllegalArgumentException("Row span must be >= 1: " + rowSpan);
        }
        if (!Float.isNaN(paddingInline) && (!(paddingInline >= 0f) || !Float.isFinite(paddingInline))) {
            throw new IllegalArgumentException("Invalid inline padding: " + paddingInline);
        }
        if (!Float.isNaN(paddingBlock) && (!(paddingBlock >= 0f) || !Float.isFinite(paddingBlock))) {
            throw new IllegalArgumentException("Invalid block padding: " + paddingBlock);
        }
    }

    /// Creates a standard body cell inheriting table padding.
    public static FlowTableCell of(WidgetSpec content) {
        return new FlowTableCell(content, 1, 1, Alignment.CENTER_LEFT, false, null, Float.NaN, Float.NaN);
    }

    /// Creates a header cell inheriting table padding.
    public static FlowTableCell header(WidgetSpec content) {
        return new FlowTableCell(content, 1, 1, Alignment.CENTER_LEFT, true, null, Float.NaN, Float.NaN);
    }

    /// Returns a copy with updated {@code columnSpan}.
    public FlowTableCell columnSpan(int span) {
        return new FlowTableCell(content, span, rowSpan, alignment, header, background, paddingInline, paddingBlock);
    }

    /// Returns a copy with updated {@code rowSpan}.
    public FlowTableCell rowSpan(int span) {
        return new FlowTableCell(content, columnSpan, span, alignment, header, background, paddingInline, paddingBlock);
    }

    /// Returns a copy with updated {@link Alignment}.
    public FlowTableCell alignment(Alignment align) {
        return new FlowTableCell(content, columnSpan, rowSpan, align, header, background, paddingInline, paddingBlock);
    }

    /// Returns a copy toggling header semantics.
    public FlowTableCell header(boolean isHeader) {
        return new FlowTableCell(content, columnSpan, rowSpan, alignment, isHeader, background, paddingInline, paddingBlock);
    }

    /// Returns a copy with an explicit background brush.
    public FlowTableCell background(@Nullable Brush brush) {
        return new FlowTableCell(content, columnSpan, rowSpan, alignment, header, brush, paddingInline, paddingBlock);
    }

    /// Returns a copy with explicit horizontal and vertical padding.
    public FlowTableCell padding(float inline, float block) {
        return new FlowTableCell(content, columnSpan, rowSpan, alignment, header, background, inline, block);
    }
}
