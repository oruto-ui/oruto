package org.glavo.oruto.text.unicode;

import org.jetbrains.annotations.NotNullByDefault;

/// Receives line opportunities in increasing UTF-16 order.
@FunctionalInterface
@SuppressWarnings("exports")
@NotNullByDefault
public interface BreakSink {
    /// Reports a non-prohibited break after the preceding cluster.
    void accept(int utf16Offset, BreakOpportunity opportunity);
}
