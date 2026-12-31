package org.glavo.oruto.widgets.document;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional inline diagnostic underline (for example, spellcheck or grammar feedback) rendered over a block.
@NotNullByDefault
public record DiagnosticUnderline(int startUTF16, int endUTF16, Color color, @Nullable String message) {
    /// Validates range and color.
    public DiagnosticUnderline {
        if (startUTF16 < 0 || endUTF16 < startUTF16) {
            throw new IllegalArgumentException("Invalid diagnostic range: " + startUTF16 + ".." + endUTF16);
        }
        Objects.requireNonNull(color, "color");
    }
}
