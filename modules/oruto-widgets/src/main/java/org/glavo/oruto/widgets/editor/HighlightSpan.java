package org.glavo.oruto.widgets.editor;

import org.glavo.oruto.base.color.Color;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// A half-open UTF-16 decoration range within one committed line.
@SuppressWarnings("exports")
@NotNullByDefault
public record HighlightSpan(int startUtf16InLine, int endUtf16InLine, Color color, boolean bold, boolean italic) {
    /// Rejects reversed ranges.
    public HighlightSpan {
        if (startUtf16InLine < 0 || endUtf16InLine < startUtf16InLine) throw new IllegalArgumentException("Range");
        Objects.requireNonNull(color);
    }
}
