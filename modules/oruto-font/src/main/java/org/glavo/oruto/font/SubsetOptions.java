package org.glavo.oruto.font;

import org.jetbrains.annotations.*;
/// Controls embedding output. The restricted override requires separate preview authorization.
@NotNullByDefault
@SuppressWarnings("exports")
public record SubsetOptions(boolean retainKerning, boolean retainNameTable, boolean retainGlyphIds,
                            boolean allowRestrictedLicenseForPreview) {
    /// Dense TrueType identifiers with names and legacy kerning retained.
    public static final SubsetOptions DEFAULT = new SubsetOptions(true, true, false, false);
}
