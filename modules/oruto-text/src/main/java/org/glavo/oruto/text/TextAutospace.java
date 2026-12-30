package org.glavo.oruto.text;

import org.jetbrains.annotations.NotNullByDefault;

/// Optical spacing adjustment between CJK ideographs and Latin/numeric runs.
@NotNullByDefault
public enum TextAutospace {
    /// No automatic spacing insertion (default).
    NONE,
    /// Inserts {@code 0.125 em} optical spacing between CJK ideographs and Latin letters or ASCII digits
    /// without mutating UTF-16 source indices.
    IDEOGRAPH_ALPHA_NUMERIC
}
