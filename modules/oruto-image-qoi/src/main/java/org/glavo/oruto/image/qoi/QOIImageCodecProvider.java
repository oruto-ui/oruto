package org.glavo.oruto.image.qoi;

import java.util.List;
import org.glavo.oruto.image.spi.ImageCodecProvider;
import org.glavo.oruto.image.spi.ImageDecoder;
import org.glavo.oruto.image.spi.ImageEncoder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Service provider supplying the deterministic pure-Java QOI decoder and encoder.
@NotNullByDefault
public final class QOIImageCodecProvider implements ImageCodecProvider {
    /// Shared stateless decoder instance.
    private static final QOIImageDecoder DECODER = new QOIImageDecoder();
    /// Shared stateless encoder instance.
    private static final QOIImageEncoder ENCODER = new QOIImageEncoder();

    /// Creates a provider instance for service loading or explicit AOT registration.
    public QOIImageCodecProvider() {}

    /// Stable provider identifier.
    @Override
    public String id() {
        return "qoi";
    }

    /// Standard priority for pure-Java deterministic codecs.
    @Override
    public int priority() {
        return 100;
    }

    /// Returns the pure-Java QOI decoder.
    @Override
    public @Unmodifiable List<ImageDecoder> decoders() {
        return List.of(DECODER);
    }

    /// Returns the pure-Java QOI encoder.
    @Override
    public @Unmodifiable List<ImageEncoder> encoders() {
        return List.of(ENCODER);
    }
}
