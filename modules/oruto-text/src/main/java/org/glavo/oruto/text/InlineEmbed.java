package org.glavo.oruto.text;

import org.jetbrains.annotations.NotNullByDefault;

/// Atomic object occupying one U+FFFC. The baseline is measured from the block start.
@SuppressWarnings("exports")
@NotNullByDefault
public record InlineEmbed(int id, float inlineSize, float blockSize, float baselineOffset) {
    /// Requires finite dimensions and a baseline inside the object.
    public InlineEmbed {
        if (!Float.isFinite(inlineSize) || !Float.isFinite(blockSize) || !Float.isFinite(baselineOffset)
                || inlineSize < 0 || blockSize < 0 || baselineOffset < 0 || baselineOffset > blockSize) {
            throw new IllegalArgumentException("Invalid inline object geometry");
        }
    }
}
