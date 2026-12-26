package org.glavo.oruto.text;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// UTF-16 insertion index and its preferred neighboring cluster.
@SuppressWarnings("exports")
@NotNullByDefault
public record TextPosition(int utf16Offset, CaretAffinity affinity) {
    /// Rejects negative offsets.
    public TextPosition {
        if (utf16Offset < 0) throw new IllegalArgumentException("Negative offset");
        Objects.requireNonNull(affinity);
    }
}
