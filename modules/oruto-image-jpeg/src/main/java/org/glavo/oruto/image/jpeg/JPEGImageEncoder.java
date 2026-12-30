package org.glavo.oruto.image.jpeg;

import java.io.IOException;
import java.io.OutputStream;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.jpeg.internal.JPEGEncoderCore;
import org.glavo.oruto.image.spi.ImageEncoder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-Java baseline {@code SOF0} JPEG encoder supporting grayscale, YCbCr {@code 4:4:4}, and {@code 4:2:0}.
@NotNullByDefault
public final class JPEGImageEncoder implements ImageEncoder {
    /// Creates a stateless JPEG encoder.
    public JPEGImageEncoder() {}

    /// Identifies JPEG.
    @Override
    public ImageFormat format() {
        return ImageFormat.JPEG;
    }

    /// Encodes {@code source} using quality-based chroma subsampling ({@code 4:4:4} at quality >= 90, else {@code 4:2:0}).
    @Override
    public void encode(PixelBuffer source, EncodeOptions options, OutputStream output) throws IOException {
        encode(source, options, output, options.quality() < 90, null);
    }

    /// Encodes {@code source} with explicit chroma subsampling and optional embedded ICC profile bytes.
    public void encode(PixelBuffer source, EncodeOptions options, OutputStream output,
                       boolean subsample420, byte @Nullable [] iccProfile) throws IOException {
        JPEGEncoderCore.encode(source, options, output, subsample420, iccProfile);
    }
}
