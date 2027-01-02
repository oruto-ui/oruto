package org.glavo.oruto.image.bmp;

import java.io.IOException;
import java.io.OutputStream;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.spi.ImageEncoder;
import org.jetbrains.annotations.NotNullByDefault;

/// Stateless pure-Java BMP file encoder writing 24-bit {@code BI_RGB} for opaque buffers
/// and 32-bit {@code BITMAPV4HEADER} {@code BI_BITFIELDS} BGRA for translucent buffers.
@NotNullByDefault
public final class BMPImageEncoder implements ImageEncoder {
    /// Shared stateless encoder instance.
    public static final BMPImageEncoder INSTANCE = new BMPImageEncoder();

    /// Creates a stateless BMP encoder.
    public BMPImageEncoder() {}

    /// Identifies the BMP container format.
    @Override
    public ImageFormat format() {
        return ImageFormat.BMP;
    }

    /// Encodes one {@link PixelBuffer} into a complete BMP file without closing either argument.
    @Override
    public void encode(PixelBuffer source, EncodeOptions options, OutputStream output) throws IOException {
        BMPDIBCodec.encodeBMPFile(source, options, output);
    }
}
