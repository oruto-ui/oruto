package org.glavo.oruto.widgets.document;

import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable rectangular multi-cell selection inside a {@link DocumentBlock.TableBlock}.
@NotNullByDefault
public final class TableCellRange {
    /// Tree path to the owning {@link DocumentBlock.TableBlock}.
    private final int @Unmodifiable [] tablePath;
    /// Starting row index of the selection drag.
    private final int anchorRow;
    /// Starting column index of the selection drag.
    private final int anchorCol;
    /// Active end row index of the selection drag.
    private final int focusRow;
    /// Active end column index of the selection drag.
    private final int focusCol;

    /// Creates a rectangular cell range copying {@code tablePath} defensively.
    public TableCellRange(int @Unmodifiable [] tablePath, int anchorRow, int anchorCol, int focusRow, int focusCol) {
        if (tablePath.length == 0) {
            throw new IllegalArgumentException("tablePath must not be empty");
        }
        if (anchorRow < 0 || anchorCol < 0 || focusRow < 0 || focusCol < 0) {
            throw new IllegalArgumentException("Table cell coordinates must be non-negative");
        }
        this.tablePath = tablePath.clone();
        this.anchorRow = anchorRow;
        this.anchorCol = anchorCol;
        this.focusRow = focusRow;
        this.focusCol = focusCol;
    }

    /// Returns a defensive copy of the owning table path.
    public int @Unmodifiable [] tablePath() { return tablePath.clone(); }

    /// Starting row index.
    public int anchorRow() { return anchorRow; }

    /// Starting column index.
    public int anchorCol() { return anchorCol; }

    /// Active end row index.
    public int focusRow() { return focusRow; }

    /// Active end column index.
    public int focusCol() { return focusCol; }

    /// Minimum inclusive row index.
    public int minRow() { return Math.min(anchorRow, focusRow); }

    /// Maximum inclusive row index.
    public int maxRow() { return Math.max(anchorRow, focusRow); }

    /// Minimum inclusive column index.
    public int minCol() { return Math.min(anchorCol, focusCol); }

    /// Maximum inclusive column index.
    public int maxCol() { return Math.max(anchorCol, focusCol); }

    /// Returns {@code true} when this range spans more than one row or column.
    public boolean isMultiCell() {
        return anchorRow != focusRow || anchorCol != focusCol;
    }

    /// Returns {@code true} if {@code (row, col)} lies inside the normalized bounds of this range.
    public boolean contains(int row, int col) {
        return row >= minRow() && row <= maxRow() && col >= minCol() && col <= maxCol();
    }

    @Override public boolean equals(@Nullable Object obj) {
        return this == obj || obj instanceof TableCellRange other
                && anchorRow == other.anchorRow
                && anchorCol == other.anchorCol
                && focusRow == other.focusRow
                && focusCol == other.focusCol
                && Arrays.equals(tablePath, other.tablePath);
    }

    @Override public int hashCode() {
        int h = Arrays.hashCode(tablePath);
        h = 31 * h + anchorRow;
        h = 31 * h + anchorCol;
        h = 31 * h + focusRow;
        h = 31 * h + focusCol;
        return h;
    }

    @Override public String toString() {
        return Arrays.toString(tablePath) + "[(" + anchorRow + "," + anchorCol + ")->(" + focusRow + "," + focusCol + ")]";
    }
}
