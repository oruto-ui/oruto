package org.glavo.oruto.widgets.editor;

import org.glavo.oruto.base.color.Color;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// A half-open UTF-16 decoration range within one committed line.
@NotNullByDefault
public record HighlightSpan(int startUTF16InLine, int endUTF16InLine, Color color, boolean bold, boolean italic) {
    /// Rejects reversed ranges.
    public HighlightSpan {
        if (startUTF16InLine < 0 || endUTF16InLine < startUTF16InLine) throw new IllegalArgumentException("Range");
        Objects.requireNonNull(color);
    }
}
