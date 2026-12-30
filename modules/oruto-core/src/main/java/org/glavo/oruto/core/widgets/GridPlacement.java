package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.PropertyKey;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Explicit coordinates, spans, and optional alignment overrides for a direct {@link GridWidget} child.
///
/// A value of {@code -1} for {@code column} or {@code row} requests auto-placement on that axis.
///
/// @param column          zero-based starting column, or {@code -1} for auto-placement
/// @param row             zero-based starting row, or {@code -1} for auto-placement
/// @param columnSpan      number of spanned columns ({@code >= 1})
/// @param rowSpan         number of spanned rows ({@code >= 1})
/// @param horizontalAlign optional inline-axis alignment override, or {@code null} to inherit grid default
/// @param verticalAlign   optional block-axis alignment override, or {@code null} to inherit grid default
@NotNullByDefault
public record GridPlacement(
        int column,
        int row,
        int columnSpan,
        int rowSpan,
        @Nullable GridCellAlign horizontalAlign,
        @Nullable GridCellAlign verticalAlign
) {
    /// Sparse property key storing placement metadata on a grid child.
    public static final PropertyKey<GridPlacement> KEY = new PropertyKey<>();

    /// Default auto-placed single-cell placement inheriting container alignment.
    public static final GridPlacement AUTO = new GridPlacement(-1, -1, 1, 1, null, null);

    /// Validates coordinate and span invariants.
    public GridPlacement {
        if (column < -1) {
            throw new IllegalArgumentException("Column index must be >= -1: " + column);
        }
        if (row < -1) {
            throw new IllegalArgumentException("Row index must be >= -1: " + row);
        }
        if (columnSpan < 1) {
            throw new IllegalArgumentException("Column span must be >= 1: " + columnSpan);
        }
        if (rowSpan < 1) {
            throw new IllegalArgumentException("Row span must be >= 1: " + rowSpan);
        }
    }

    /// Returns the shared auto-placement single-cell descriptor.
    public static GridPlacement auto() {
        return AUTO;
    }

    /// Creates a placement pinned to explicit {@code (column, row)} coordinates.
    public static GridPlacement at(int column, int row) {
        if (column < 0 || row < 0) {
            throw new IllegalArgumentException("Explicit coordinates must be non-negative: (" + column + ", " + row + ")");
        }
        return new GridPlacement(column, row, 1, 1, null, null);
    }

    /// Creates an auto-placed descriptor spanning {@code columnSpan} columns and {@code rowSpan} rows.
    public static GridPlacement span(int columnSpan, int rowSpan) {
        return new GridPlacement(-1, -1, columnSpan, rowSpan, null, null);
    }

    /// Returns a copy pinned to {@code column} (or {@code -1} for auto).
    public GridPlacement column(int column) {
        return new GridPlacement(column, row, columnSpan, rowSpan, horizontalAlign, verticalAlign);
    }

    /// Returns a copy pinned to {@code row} (or {@code -1} for auto).
    public GridPlacement row(int row) {
        return new GridPlacement(column, row, columnSpan, rowSpan, horizontalAlign, verticalAlign);
    }

    /// Returns a copy with updated {@code columnSpan}.
    public GridPlacement columnSpan(int columnSpan) {
        return new GridPlacement(column, row, columnSpan, rowSpan, horizontalAlign, verticalAlign);
    }

    /// Returns a copy with updated {@code rowSpan}.
    public GridPlacement rowSpan(int rowSpan) {
        return new GridPlacement(column, row, columnSpan, rowSpan, horizontalAlign, verticalAlign);
    }

    /// Returns a copy with explicit horizontal and vertical alignment overrides.
    public GridPlacement align(@Nullable GridCellAlign horizontal, @Nullable GridCellAlign vertical) {
        return new GridPlacement(column, row, columnSpan, rowSpan, horizontal, vertical);
    }

    /// Returns a copy with an explicit horizontal alignment override.
    public GridPlacement horizontalAlign(@Nullable GridCellAlign horizontal) {
        return new GridPlacement(column, row, columnSpan, rowSpan, horizontal, verticalAlign);
    }

    /// Returns a copy with an explicit vertical alignment override.
    public GridPlacement verticalAlign(@Nullable GridCellAlign vertical) {
        return new GridPlacement(column, row, columnSpan, rowSpan, horizontalAlign, vertical);
    }

    /// Attaches this placement to {@code child} and invalidates its parent's layout if mounted.
    public <T extends Widget> T applyTo(T child) {
        Objects.requireNonNull(child, "child").setProperty(KEY, this);
        if (child.parent() != null) {
            child.parent().markDirty(DirtyDomain.LAYOUT);
        }
        return child;
    }

    /// Reads the placement attached to {@code child}, defaulting to {@link #AUTO}.
    public static GridPlacement get(Widget child) {
        return Objects.requireNonNullElse(Objects.requireNonNull(child, "child").property(KEY), AUTO);
    }
}
