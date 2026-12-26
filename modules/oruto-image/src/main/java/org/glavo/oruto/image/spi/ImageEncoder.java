package org.glavo.oruto.image.spi;

import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import java.io.IOException;
import java.io.OutputStream;
import org.jetbrains.annotations.NotNullByDefault;

/// Stateless encoder. The caller owns the output stream.
@SuppressWarnings("exports")
@NotNullByDefault
public interface ImageEncoder {
    /// Encoded format.
    ImageFormat format();

    /// Writes one image without closing either argument.
    void encode(PixelBuffer source, EncodeOptions options, OutputStream output) throws IOException;
}
