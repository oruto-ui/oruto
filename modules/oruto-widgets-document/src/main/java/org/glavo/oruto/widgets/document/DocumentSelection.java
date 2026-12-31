package org.glavo.oruto.widgets.document;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable document selection supporting collapsed carets, cross-block ranges, pending typing marks,
/// and rectangular multi-cell table selections.
@NotNullByDefault
public record DocumentSelection(
        DocumentPosition anchor,
        DocumentPosition focus,
        @Nullable TextMarkStyle storedMarks,
        @Nullable TableCellRange cellRange
) {
    /// Initial caret positioned at the start of the first top-level block.
    public static final DocumentSelection START = collapsed(DocumentPosition.topLevel(0, 0));

    /// Validates non-null endpoints.
    public DocumentSelection {
        Objects.requireNonNull(anchor, "anchor");
        Objects.requireNonNull(focus, "focus");
    }

    /// Creates a collapsed caret selection without stored marks or table range.
    public static DocumentSelection collapsed(DocumentPosition position) {
        return new DocumentSelection(position, position, null, null);
    }

    /// Creates a text selection spanning {@code anchor} to {@code focus}.
    public static DocumentSelection range(DocumentPosition anchor, DocumentPosition focus) {
        return new DocumentSelection(anchor, focus, null, null);
    }

    /// Creates a rectangular multi-cell table selection anchored on the first cell's leading offset.
    public static DocumentSelection cells(TableCellRange range) {
        var anchor = new DocumentPosition(
                RichDocument.append(range.tablePath(), range.anchorRow(), range.anchorCol(), 0), 0);
        var focus = new DocumentPosition(
                RichDocument.append(range.tablePath(), range.focusRow(), range.focusCol(), 0), 0);
        return new DocumentSelection(anchor, focus, null, range);
    }

    /// Returns {@code true} when anchor equals focus and no multi-cell range is active.
    public boolean isCollapsed() {
        return cellRange == null && anchor.equals(focus);
    }

    /// Returns the earlier endpoint according to {@code document}'s tree order.
    public DocumentPosition start(RichDocument document) {
        return document.comparePositions(anchor, focus) <= 0 ? anchor : focus;
    }

    /// Returns the later endpoint according to {@code document}'s tree order.
    public DocumentPosition end(RichDocument document) {
        return document.comparePositions(anchor, focus) >= 0 ? anchor : focus;
    }

    /// Returns a copy updating {@link #storedMarks()}.
    public DocumentSelection withStoredMarks(@Nullable TextMarkStyle nextMarks) {
        return new DocumentSelection(anchor, focus, nextMarks, cellRange);
    }

    /// Clamps both endpoints against {@code document} while preserving stored marks when unchanged.
    public DocumentSelection clampTo(RichDocument document) {
        var a = document.clampPosition(anchor);
        var f = document.clampPosition(focus);
        boolean keepStored = a.equals(anchor) && f.equals(focus) && a.equals(f);
        @Nullable TableCellRange nextRange = cellRange;
        if (nextRange != null) {
            try {
                if (!(document.blockAt(nextRange.tablePath()) instanceof DocumentBlock.TableBlock table)) {
                    nextRange = null;
                } else {
                    int maxR = table.rows().size() - 1;
                    int maxC = table.columnCount() - 1;
                    nextRange = new TableCellRange(nextRange.tablePath(),
                            Math.clamp(nextRange.anchorRow(), 0, maxR),
                            Math.clamp(nextRange.anchorCol(), 0, maxC),
                            Math.clamp(nextRange.focusRow(), 0, maxR),
                            Math.clamp(nextRange.focusCol(), 0, maxC));
                }
            } catch (IndexOutOfBoundsException | IllegalArgumentException _) {
                nextRange = null;
            }
        }
        return new DocumentSelection(a, f, keepStored ? storedMarks : null, nextRange);
    }
}
