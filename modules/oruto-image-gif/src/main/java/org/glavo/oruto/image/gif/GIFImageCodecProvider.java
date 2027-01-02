package org.glavo.oruto.image.gif;

import java.util.List;
import org.glavo.oruto.image.spi.ImageCodecProvider;
import org.glavo.oruto.image.spi.ImageDecoder;
import org.glavo.oruto.image.spi.ImageEncoder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Service provider supplying the pure-Java animated GIF87a and GIF89a decoder and encoder.
@NotNullByDefault
public final class GIFImageCodecProvider implements ImageCodecProvider {
    /// Creates a provider instance for {@link java.util.ServiceLoader} or explicit AOT registration.
    public GIFImageCodecProvider() {}

    /// Stable provider identifier.
    @Override
    public String id() {
        return "gif";
    }

    /// Standard priority for pure-Java deterministic codecs.
    @Override
    public int priority() {
        return 100;
    }

    /// Returns the pure-Java GIF decoder.
    @Override
    public @Unmodifiable List<ImageDecoder> decoders() {
        return List.of(GIFImageDecoder.INSTANCE);
    }

    /// Returns the pure-Java GIF encoder.
    @Override
    public @Unmodifiable List<ImageEncoder> encoders() {
        return List.of(GIFImageEncoder.INSTANCE);
    }
}
