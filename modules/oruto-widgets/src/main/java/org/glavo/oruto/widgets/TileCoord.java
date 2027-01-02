package org.glavo.oruto.widgets;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable two-dimensional grid coordinate locating a tile inside a {@link TileView} topology.
@NotNullByDefault
public record TileCoord(int col, int row) {
    /// Origin coordinate `(0, 0)`.
    public static final TileCoord ORIGIN = new TileCoord(0, 0);

    /// Returns the neighboring coordinate one step away in {@code direction}.
    public TileCoord adjacent(TileDirection direction) {
        Objects.requireNonNull(direction, "direction");
        return new TileCoord(Math.addExact(col, direction.dCol()), Math.addExact(row, direction.dRow()));
    }

    /// Returns the coordinate displaced by {@code (dCol, dRow)}.
    public TileCoord offset(int dCol, int dRow) {
        return new TileCoord(Math.addExact(col, dCol), Math.addExact(row, dRow));
    }
}
