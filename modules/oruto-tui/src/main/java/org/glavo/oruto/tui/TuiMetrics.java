package org.glavo.oruto.tui;

import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.glavo.oruto.tui.spi.TerminalSize;
import org.jetbrains.annotations.NotNullByDefault;

/// Fixed cell-grid metrics mapping terminal cells to Oruto logical coordinates.
@SuppressWarnings("exports")
@NotNullByDefault
public final class TuiMetrics {
    /// Logical width of one standard monospace terminal cell.
    public static final float CELL_WIDTH_PX = 8f;
    /// Logical height of one standard monospace terminal cell.
    public static final float CELL_HEIGHT_PX = 16f;

    /// Utility constants only.
    private TuiMetrics() {}

    /// Converts character-grid dimensions into Oruto logical units.
    public static Size logicalSize(TerminalSize size) {
        return new Size(size.columns() * CELL_WIDTH_PX, size.rows() * CELL_HEIGHT_PX);
    }

    /// Converts character-grid dimensions into a scale-1 surface metrics snapshot.
    public static SurfaceMetrics toSurfaceMetrics(TerminalSize size) {
        Size logical = logicalSize(size);
        var physical = new IntSize(Math.round(logical.width()), Math.round(logical.height()));
        return new SurfaceMetrics(logical, physical, 1f, Rect.EMPTY);
    }

    /// Maps a zero-based column index to the logical X center of that cell.
    public static float cellCenterX(int column) {
        return (column + 0.5f) * CELL_WIDTH_PX;
    }

    /// Maps a zero-based row index to the logical Y center of that cell.
    public static float cellCenterY(int row) {
        return (row + 0.5f) * CELL_HEIGHT_PX;
    }

    /// Maps a 1-based VT column coordinate to its Oruto logical X center.
    public static float vtColumnToLogicalX(int oneBasedColumn) {
        return (oneBasedColumn - 0.5f) * CELL_WIDTH_PX;
    }

    /// Maps a 1-based VT row coordinate to its Oruto logical Y center.
    public static float vtRowToLogicalY(int oneBasedRow) {
        return (oneBasedRow - 0.5f) * CELL_HEIGHT_PX;
    }

    /// Maps a logical X coordinate to its containing zero-based cell column.
    public static int columnForX(float x) {
        return (int) Math.floor(x / CELL_WIDTH_PX);
    }

    /// Maps a logical Y coordinate to its containing zero-based cell row.
    public static int rowForY(float y) {
        return (int) Math.floor(y / CELL_HEIGHT_PX);
    }
}
