package org.glavo.oruto.image.ico;

import java.util.List;
import org.glavo.oruto.image.spi.ImageCodecProvider;
import org.glavo.oruto.image.spi.ImageDecoder;
import org.glavo.oruto.image.spi.ImageEncoder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Service provider supplying the deterministic pure-Java ICO and CUR decoders and encoders.
@NotNullByDefault
public final class ICOImageCodecProvider implements ImageCodecProvider {
    /// Creates a provider instance for service loading or explicit AOT registration.
    public ICOImageCodecProvider() {}

    /// Stable provider identifier.
    @Override
    public String id() {
        return "ico";
    }

    /// Standard priority for pure-Java deterministic codecs.
    @Override
    public int priority() {
        return 100;
    }

    /// Returns the pure-Java ICO and CUR decoders.
    @Override
    public @Unmodifiable List<ImageDecoder> decoders() {
        return List.of(ICOImageDecoder.INSTANCE, CURImageDecoder.INSTANCE);
    }

    /// Returns the pure-Java ICO and CUR encoders.
    @Override
    public @Unmodifiable List<ImageEncoder> encoders() {
        return List.of(ICOImageEncoder.INSTANCE, CURImageEncoder.INSTANCE);
    }
}
