package org.glavo.oruto.widgets;

import org.glavo.oruto.core.scroll.ScrollAxis;
import org.jetbrains.annotations.NotNullByDefault;

/// Cardinal two-dimensional navigation directions used by {@link TileCoord}, {@link TileSpec}, and {@link TileView}.
@NotNullByDefault
public enum TileDirection {
    /// One column toward decreasing {@code col} (`dCol = -1, dRow = 0`).
    LEFT(-1, 0),
    /// One column toward increasing {@code col} (`dCol = +1, dRow = 0`).
    RIGHT(1, 0),
    /// One row toward decreasing {@code row} (`dCol = 0, dRow = -1`).
    UP(0, -1),
    /// One row toward increasing {@code row} (`dCol = 0, dRow = +1`).
    DOWN(0, 1);

    /// Horizontal grid delta for this direction.
    private final int dCol;
    /// Vertical grid delta for this direction.
    private final int dRow;

    /// Initializes the grid offset vector.
    TileDirection(int dCol, int dRow) {
        this.dCol = dCol;
        this.dRow = dRow;
    }

    /// Column delta (`-1`, `0`, or `+1`).
    public int dCol() {
        return dCol;
    }

    /// Row delta (`-1`, `0`, or `+1`).
    public int dRow() {
        return dRow;
    }

    /// Reports whether this direction moves along the horizontal column axis.
    public boolean isHorizontal() {
        return dCol != 0;
    }

    /// Reports whether this direction moves along the vertical row axis.
    public boolean isVertical() {
        return dRow != 0;
    }

    /// Returns the {@link ScrollAxis} corresponding to this direction.
    public ScrollAxis scrollAxis() {
        return isHorizontal() ? ScrollAxis.HORIZONTAL : ScrollAxis.VERTICAL;
    }

    /// Returns the opposite cardinal direction.
    public TileDirection opposite() {
        return switch (this) {
            case LEFT -> RIGHT;
            case RIGHT -> LEFT;
            case UP -> DOWN;
            case DOWN -> UP;
        };
    }
}
