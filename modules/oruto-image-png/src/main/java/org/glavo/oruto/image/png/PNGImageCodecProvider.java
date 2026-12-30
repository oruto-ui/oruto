package org.glavo.oruto.image.png;

import java.util.List;
import org.glavo.oruto.image.spi.ImageCodecProvider;
import org.glavo.oruto.image.spi.ImageDecoder;
import org.glavo.oruto.image.spi.ImageEncoder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Service provider supplying the deterministic pure-Java PNG/APNG decoder and encoder.
@NotNullByDefault
public final class PNGImageCodecProvider implements ImageCodecProvider {
    /// Shared stateless decoder instance.
    private static final PNGImageDecoder DECODER = new PNGImageDecoder();
    /// Shared stateless encoder instance.
    private static final PNGImageEncoder ENCODER = new PNGImageEncoder();

    /// Creates a provider instance for service loading or explicit AOT registration.
    public PNGImageCodecProvider() {}

    /// Stable provider identifier.
    @Override
    public String id() {
        return "png";
    }

    /// Standard priority for pure-Java deterministic codecs.
    @Override
    public int priority() {
        return 100;
    }

    /// Returns the pure-Java PNG/APNG decoder.
    @Override
    public @Unmodifiable List<ImageDecoder> decoders() {
        return List.of(DECODER);
    }

    /// Returns the pure-Java PNG/APNG encoder.
    @Override
    public @Unmodifiable List<ImageEncoder> encoders() {
        return List.of(ENCODER);
    }
}
