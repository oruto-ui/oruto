package org.glavo.oruto.core.widgets;

import java.util.BitSet;
import java.util.List;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Deterministic 3-step CSS-style placement solver for {@link GridWidget}.
@NotNullByDefault
final class GridOccupancy {
    /// Resolved cell coordinates and spans indexed by child position.
    final int[] cols;
    final int[] rows;
    final int[] colSpans;
    final int[] rowSpans;
    /// Total implicit+explicit track counts after placing all children.
    final int colCount;
    final int rowCount;

    /// Sparse row-major occupancy grid expanded dynamically as items are placed.
    private GridOccupancy(int[] cols, int[] rows, int[] colSpans, int[] rowSpans, int colCount, int rowCount) {
        this.cols = cols;
        this.rows = rows;
        this.colSpans = colSpans;
        this.rowSpans = rowSpans;
        this.colCount = colCount;
        this.rowCount = rowCount;
    }

    /// Places all {@code items} deterministically according to explicit tracks and {@code flow}.
    static GridOccupancy place(
            List<Widget> items,
            int explicitCols,
            int explicitRows,
            GridAutoFlow flow
    ) {
        int n = items.size();
        int[] cols = new int[n];
        int[] rows = new int[n];
        int[] colSpans = new int[n];
        int[] rowSpans = new int[n];
        var placements = new GridPlacement[n];

        int maxCol = Math.max(0, explicitCols);
        int maxRow = Math.max(0, explicitRows);
        for (int i = 0; i < n; i++) {
            var p = GridPlacement.get(items.get(i));
            placements[i] = p;
            colSpans[i] = p.columnSpan();
            rowSpans[i] = p.rowSpan();
            if (p.column() >= 0) {
                maxCol = Math.max(maxCol, p.column() + p.columnSpan());
            } else {
                maxCol = Math.max(maxCol, p.columnSpan());
            }
            if (p.row() >= 0) {
                maxRow = Math.max(maxRow, p.row() + p.rowSpan());
            } else {
                maxRow = Math.max(maxRow, p.rowSpan());
            }
        }
        if (n > 0) {
            maxCol = Math.max(1, maxCol);
            maxRow = Math.max(1, maxRow);
        }

        boolean rowMajor = flow.isRowMajor();
        boolean dense = flow.isDense();
        int gridCols = maxCol;
        int gridRows = maxRow;
        var map = new OccupancyMap();

        // Step 1: Place items with explicit (column >= 0, row >= 0) coordinates first.
        for (int i = 0; i < n; i++) {
            var p = placements[i];
            if (p.column() >= 0 && p.row() >= 0) {
                cols[i] = p.column();
                rows[i] = p.row();
                map.mark(cols[i], rows[i], colSpans[i], rowSpans[i]);
                gridCols = Math.max(gridCols, cols[i] + colSpans[i]);
                gridRows = Math.max(gridRows, rows[i] + rowSpans[i]);
            }
        }

        // Step 2: Place partially pinned items (only row >= 0 or only column >= 0).
        for (int i = 0; i < n; i++) {
            var p = placements[i];
            if (p.column() < 0 && p.row() >= 0) {
                int r = p.row();
                int c = 0;
                while (!map.isFree(c, r, colSpans[i], rowSpans[i])) {
                    c++;
                }
                cols[i] = c;
                rows[i] = r;
                map.mark(c, r, colSpans[i], rowSpans[i]);
                gridCols = Math.max(gridCols, c + colSpans[i]);
                gridRows = Math.max(gridRows, r + rowSpans[i]);
            } else if (p.column() >= 0 && p.row() < 0) {
                int c = p.column();
                int r = 0;
                while (!map.isFree(c, r, colSpans[i], rowSpans[i])) {
                    r++;
                }
                cols[i] = c;
                rows[i] = r;
                map.mark(c, r, colSpans[i], rowSpans[i]);
                gridCols = Math.max(gridCols, c + colSpans[i]);
                gridRows = Math.max(gridRows, r + rowSpans[i]);
            }
        }

        // Step 3: Place fully auto-flowed items using either a monotonic cursor or dense backfill.
        int cursorCol = 0;
        int cursorRow = 0;
        int colLimit = Math.max(1, gridCols);
        int rowLimit = Math.max(1, gridRows);
        for (int i = 0; i < n; i++) {
            var p = placements[i];
            if (p.column() >= 0 || p.row() >= 0) {
                continue;
            }
            int cs = colSpans[i];
            int rs = rowSpans[i];
            int placedCol;
            int placedRow;
            if (rowMajor) {
                int c = dense ? 0 : cursorCol;
                int r = dense ? 0 : cursorRow;
                int maxStartCol = Math.max(0, colLimit - cs);
                while (true) {
                    if (c > maxStartCol) {
                        c = 0;
                        r++;
                        continue;
                    }
                    if (map.isFree(c, r, cs, rs)) {
                        placedCol = c;
                        placedRow = r;
                        break;
                    }
                    c++;
                }
                if (!dense) {
                    cursorCol = placedCol + cs;
                    cursorRow = placedRow;
                    if (cursorCol >= colLimit) {
                        cursorCol = 0;
                        cursorRow++;
                    }
                }
            } else {
                int c = dense ? 0 : cursorCol;
                int r = dense ? 0 : cursorRow;
                int maxStartRow = Math.max(0, rowLimit - rs);
                while (true) {
                    if (r > maxStartRow) {
                        r = 0;
                        c++;
                        continue;
                    }
                    if (map.isFree(c, r, cs, rs)) {
                        placedCol = c;
                        placedRow = r;
                        break;
                    }
                    r++;
                }
                if (!dense) {
                    cursorCol = placedCol;
                    cursorRow = placedRow + rs;
                    if (cursorRow >= rowLimit) {
                        cursorRow = 0;
                        cursorCol++;
                    }
                }
            }
            cols[i] = placedCol;
            rows[i] = placedRow;
            map.mark(placedCol, placedRow, cs, rs);
            gridCols = Math.max(gridCols, placedCol + cs);
            gridRows = Math.max(gridRows, placedRow + rs);
            if (rowMajor) {
                colLimit = Math.max(colLimit, gridCols);
            } else {
                rowLimit = Math.max(rowLimit, gridRows);
            }
        }

        return new GridOccupancy(cols, rows, colSpans, rowSpans, gridCols, gridRows);
    }

    /// Growable 2D boolean bitmap backed by one {@link BitSet} per row.
    @NotNullByDefault
    private static final class OccupancyMap {
        private @Nullable BitSet[] rows = new @Nullable BitSet[8];

        private BitSet rowSet(int row, boolean create) {
            if (row >= rows.length) {
                if (!create) {
                    return EMPTY;
                }
                int next = Math.max(rows.length * 2, row + 1);
                var copy = new @Nullable BitSet[next];
                System.arraycopy(rows, 0, copy, 0, rows.length);
                rows = copy;
            }
            var set = rows[row];
            if (set == null && create) {
                set = new BitSet();
                rows[row] = set;
            }
            return set != null ? set : EMPTY;
        }

        boolean isFree(int col, int row, int colSpan, int rowSpan) {
            for (int r = row; r < row + rowSpan; r++) {
                var set = rowSet(r, false);
                if (set != EMPTY) {
                    int nextSet = set.nextSetBit(col);
                    if (nextSet >= 0 && nextSet < col + colSpan) {
                        return false;
                    }
                }
            }
            return true;
        }

        void mark(int col, int row, int colSpan, int rowSpan) {
            for (int r = row; r < row + rowSpan; r++) {
                rowSet(r, true).set(col, col + colSpan);
            }
        }

        private static final BitSet EMPTY = new BitSet(0);
    }
}
