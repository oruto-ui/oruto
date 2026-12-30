package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Auto-placement progression and packing strategy for {@link GridWidget}.
@NotNullByDefault
public enum GridAutoFlow {
    /// Sparse row-major placement advancing monotonically along columns then rows.
    ROW,
    /// Sparse column-major placement advancing monotonically along rows then columns.
    COLUMN,
    /// Row-major placement scanning from {@code (0, 0)} to backfill earlier gaps.
    ROW_DENSE,
    /// Column-major placement scanning from {@code (0, 0)} to backfill earlier gaps.
    COLUMN_DENSE;

    /// Returns whether placement proceeds primarily along rows (varying column first).
    boolean isRowMajor() {
        return this == ROW || this == ROW_DENSE;
    }

    /// Returns whether placement scans from {@code (0, 0)} to backfill earlier empty slots.
    boolean isDense() {
        return this == ROW_DENSE || this == COLUMN_DENSE;
    }
}
