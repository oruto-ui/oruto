package org.glavo.oruto.text;

import org.jetbrains.annotations.NotNullByDefault;

/// Full-width CJK punctuation spacing compression policy following CSS Text 4 / CLREQ conventions.
@NotNullByDefault
public enum TextSpacingTrim {
    /// Leaves full-width punctuation advances unchanged (default).
    NONE,
    /// Compresses consecutive full-width opening/closing/stop punctuation pairs within a line.
    SPACE_FIRST,
    /// Compresses adjacent punctuation pairs and also trims leading {@code 0.5 em} whitespace from
    /// full-width opening punctuation at line start.
    TRIM_START
}
