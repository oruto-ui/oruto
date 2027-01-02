package org.glavo.oruto.image.gif;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.spi.ImageEncoder;
import org.jetbrains.annotations.NotNullByDefault;

/// Stateless pure-Java single-frame GIF encoder supporting exact lossless palette bypass
/// for {@code <= 256}-color images and median-cut quantization with optional Floyd-Steinberg dithering.
@NotNullByDefault
public final class GIFImageEncoder implements ImageEncoder {
    /// Shared stateless encoder instance.
    public static final GIFImageEncoder INSTANCE = new GIFImageEncoder();

    /// Creates a stateless GIF encoder.
    public GIFImageEncoder() {}

    /// Identifies {@link ImageFormat#GIF}.
    @Override
    public ImageFormat format() {
        return ImageFormat.GIF;
    }

    /// Encodes a single {@link PixelBuffer} as a GIF89a image without closing {@code output}.
    /// Floyd-Steinberg dithering is enabled when {@code !options.lossless() || options.quality() < 100}
    /// and automatically bypassed whenever all opaque colors fit losslessly in the palette.
    @Override
    public void encode(PixelBuffer source, EncodeOptions options, OutputStream output) throws IOException {
        Objects.requireNonNull(source);
        Objects.requireNonNull(options);
        Objects.requireNonNull(output);
        AnimatedGIFEncoder.encodeAnimation(List.of(new GIFFrame(source, 0L)), 1, options, output);
    }
}
