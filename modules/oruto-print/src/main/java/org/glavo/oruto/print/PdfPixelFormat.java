package org.glavo.oruto.print;

import org.jetbrains.annotations.NotNullByDefault;

/// Byte order of packed 8-bit image rows supplied to the PDF exporter.
@SuppressWarnings("exports")
@NotNullByDefault
public enum PdfPixelFormat {
    /// Red, green, blue, alpha in ascending byte order.
    RGBA8_UNORM,
    /// Blue, green, red, alpha in ascending byte order.
    BGRA8_UNORM
}
