package org.glavo.oruto.text;

import org.jetbrains.annotations.NotNullByDefault;

/// Which neighbor supplies the insertion geometry.
@SuppressWarnings("exports")
@NotNullByDefault
public enum CaretAffinity {
    /// Use the preceding grapheme.
    UPSTREAM,
    /// Use the following grapheme.
    DOWNSTREAM
}
