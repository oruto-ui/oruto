package org.glavo.oruto.print;

import org.jetbrains.annotations.NotNullByDefault;

/// Encoding options controlling compression and font subset embedding.
@NotNullByDefault
public record PDFExportOptions(boolean compressStreams, boolean embedSubsetFonts,
                               boolean allowRestrictedLicenseForPreview) {
    /// Default production settings with FlateDecode compression and strict subset font embedding.
    public static final PDFExportOptions DEFAULT = new PDFExportOptions(true, true, false);
}
