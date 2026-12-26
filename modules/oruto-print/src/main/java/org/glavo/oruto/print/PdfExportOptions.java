package org.glavo.oruto.print;

import org.jetbrains.annotations.NotNullByDefault;

/// Encoding options controlling compression and font subset embedding.
@SuppressWarnings("exports")
@NotNullByDefault
public record PdfExportOptions(boolean compressStreams, boolean embedSubsetFonts,
                               boolean allowRestrictedLicenseForPreview) {
    /// Default production settings with FlateDecode compression and strict subset font embedding.
    public static final PdfExportOptions DEFAULT = new PdfExportOptions(true, true, false);
}
