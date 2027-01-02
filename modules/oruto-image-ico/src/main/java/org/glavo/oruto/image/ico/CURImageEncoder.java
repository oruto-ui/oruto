package org.glavo.oruto.image.ico;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.spi.ImageEncoder;
import org.jetbrains.annotations.NotNullByDefault;

/// Stateless pure-Java single-image CUR cursor encoder defaulting the hotspot to {@code (0, 0)}.
@NotNullByDefault
public final class CURImageEncoder implements ImageEncoder {
    /// Shared stateless CUR encoder instance.
    public static final CURImageEncoder INSTANCE = new CURImageEncoder();

    /// Creates a stateless CUR encoder.
    public CURImageEncoder() {}

    /// Identifies the CUR cursor format.
    @Override
    public ImageFormat format() {
        return ImageFormat.CUR;
    }

    /// Encodes {@code source} as a single-entry CUR stream with hotspot {@code (0, 0)} without closing {@code output}.
    @Override
    public void encode(PixelBuffer source, EncodeOptions options, OutputStream output) throws IOException {
        MultiImageICOEncoder.encodeCUR(List.of(ICOEntrySpec.ofCursor(source, 0, 0)), options, output);
    }
}
