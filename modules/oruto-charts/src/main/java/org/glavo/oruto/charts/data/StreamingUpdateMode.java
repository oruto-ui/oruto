package org.glavo.oruto.charts.data;

import org.jetbrains.annotations.NotNullByDefault;

/// Selects how a fixed-capacity {@link StreamingSeries} advances when new samples arrive.
@NotNullByDefault
public enum StreamingUpdateMode {
    /// Chronological rolling window that shifts older samples out on overflow.
    SHIFT,
    /// Circular in-place sweep overwriting slots sequentially with a blank erase gap ahead of the write head.
    SWEEP
}
