package org.glavo.oruto.image.jpeg;

import java.util.List;
import org.glavo.oruto.image.spi.ImageCodecProvider;
import org.glavo.oruto.image.spi.ImageDecoder;
import org.glavo.oruto.image.spi.ImageEncoder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Service provider supplying the deterministic pure-Java JPEG decoder and encoder.
@NotNullByDefault
public final class JPEGImageCodecProvider implements ImageCodecProvider {
    /// Shared stateless decoder instance.
    private static final JPEGImageDecoder DECODER = new JPEGImageDecoder();
    /// Shared stateless encoder instance.
    private static final JPEGImageEncoder ENCODER = new JPEGImageEncoder();

    /// Creates a provider instance for service loading or explicit AOT registration.
    public JPEGImageCodecProvider() {}

    /// Stable provider identifier.
    @Override
    public String id() {
        return "jpeg";
    }

    /// Standard priority for pure-Java deterministic codecs.
    @Override
    public int priority() {
        return 100;
    }

    /// Returns the pure-Java JPEG decoder.
    @Override
    public @Unmodifiable List<ImageDecoder> decoders() {
        return List.of(DECODER);
    }

    /// Returns the pure-Java JPEG encoder.
    @Override
    public @Unmodifiable List<ImageEncoder> encoders() {
        return List.of(ENCODER);
    }
}
