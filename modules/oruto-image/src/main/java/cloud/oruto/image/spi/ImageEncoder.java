package cloud.oruto.image.spi;

import cloud.oruto.image.EncodeOptions;
import cloud.oruto.image.ImageFormat;
import cloud.oruto.image.PixelBuffer;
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
