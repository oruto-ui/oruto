package org.glavo.oruto.image.system;

import java.util.List;
import org.glavo.oruto.image.spi.ImageCodecProvider;
import org.glavo.oruto.image.spi.ImageDecoder;
import org.glavo.oruto.image.spi.ImageEncoder;
import org.glavo.oruto.image.system.internal.SystemImageBackend;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Optional OS-native image codec provider registering at low priority ({@code -100}) so
/// pure-Java deterministic codecs ({@code priority = 100}) automatically take precedence.
@NotNullByDefault
public final class SystemImageCodecProvider implements ImageCodecProvider {
    /// Lazily resolved platform backend for the running OS.
    private static final @Unmodifiable List<ImageDecoder> DECODERS = SystemImageBackend.createDecoders();

    /// Creates a provider instance for service loading or explicit AOT registration.
    public SystemImageCodecProvider() {}

    /// Stable provider identifier.
    @Override
    public String id() {
        return "system";
    }

    /// Low fallback priority so pure-Java codecs win for overlapping formats (PNG, JPEG, QOI).
    @Override
    public int priority() {
        return -100;
    }

    /// Returns OS-native decoders available on the current host, or an empty list if unsupported.
    @Override
    public @Unmodifiable List<ImageDecoder> decoders() {
        return DECODERS;
    }

    /// System backend focuses on decoding heavyweight/legacy formats.
    @Override
    public @Unmodifiable List<ImageEncoder> encoders() {
        return List.of();
    }
}
