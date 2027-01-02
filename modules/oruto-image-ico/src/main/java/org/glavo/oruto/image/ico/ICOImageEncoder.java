package org.glavo.oruto.image.ico;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.spi.ImageEncoder;
import org.jetbrains.annotations.NotNullByDefault;

/// Stateless pure-Java single-image ICO encoder.
///
/// Uses embedded PNG compression automatically when either dimension reaches 256 pixels and a PNG
/// encoder is discoverable via {@link java.util.ServiceLoader}, or 32-bit DIB with a 1-bit AND mask otherwise.
@NotNullByDefault
public final class ICOImageEncoder implements ImageEncoder {
    /// Shared stateless ICO encoder instance.
    public static final ICOImageEncoder INSTANCE = new ICOImageEncoder();

    /// Creates a stateless ICO encoder.
    public ICOImageEncoder() {}

    /// Identifies the ICO format.
    @Override
    public ImageFormat format() {
        return ImageFormat.ICO;
    }

    /// Encodes {@code source} as a single-entry ICO stream without closing {@code output}.
    @Override
    public void encode(PixelBuffer source, EncodeOptions options, OutputStream output) throws IOException {
        MultiImageICOEncoder.encodeICO(List.of(ICOEntrySpec.ofIcon(source)), options, output);
    }
}
