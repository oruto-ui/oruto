package org.glavo.oruto.widgets.document;

import org.jetbrains.annotations.NotNullByDefault;

/// Deletion and backward/forward navigation granularity inside rich-document leaf blocks.
@NotNullByDefault
public enum EditGranularity {
    /// Single extended grapheme cluster (or atomic inline object).
    GRAPHEME,
    /// Word boundary chunk.
    WORD,
    /// From caret to start/end of the owning block.
    LINE_START
}
