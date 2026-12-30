package org.glavo.oruto.image.system.internal;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.spi.ImageDecodeSession;
import org.glavo.oruto.image.spi.ImageDecoder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Common contract implemented by each OS-native FFM imaging backend.
@NotNullByDefault
public interface SystemImageBackend {
    /// Returns the formats supported by this OS backend.
    @Unmodifiable List<ImageFormat> supportedFormats();

    /// Inspects metadata without decoding pixel buffers.
    ImageHeader readHeader(ImageFormat format, MemorySegment source);

    /// Opens a decoding session over borrowed {@code source}.
    ImageDecodeSession open(ImageFormat format, MemorySegment source, DecodeOptions options);

    /// Probes the current OS and wraps its active backend in {@link ImageDecoder} adapters.
    static @Unmodifiable List<ImageDecoder> createDecoders() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        @Nullable SystemImageBackend backend = null;
        try {
            if (os.contains("win")) {
                backend = Win32WICBackend.tryCreate();
            } else if (os.contains("mac")) {
                backend = MacOSImageIOBackend.tryCreate();
            } else if (System.getProperty("java.vm.name", "").toLowerCase(Locale.ROOT).contains("android")
                    || System.getProperty("java.vendor", "").toLowerCase(Locale.ROOT).contains("android")) {
                backend = AndroidImageDecoderBackend.tryCreate();
            } else if (os.contains("linux")) {
                backend = LinuxSystemImageBackend.tryCreate();
            }
        } catch (Throwable ignored) {
            return List.of();
        }
        if (backend == null) {
            return List.of();
        }
        var active = backend;
        var formats = active.supportedFormats();
        var decoders = new ArrayList<ImageDecoder>(formats.size());
        for (var fmt : formats) {
            decoders.add(new Adapter(active, fmt));
        }
        return List.copyOf(decoders);
    }

    /// Lightweight pure-Java adapter delegating actual decode sessions to the OS backend.
    @NotNullByDefault
    final class Adapter implements ImageDecoder {
        private final SystemImageBackend backend;
        private final ImageFormat format;

        Adapter(SystemImageBackend backend, ImageFormat format) {
            this.backend = backend;
            this.format = format;
        }

        @Override
        public ImageFormat format() {
            return format;
        }

        @Override
        public @Unmodifiable Set<CodecCapability> capabilities() {
            if (format.equals(ImageFormat.GIF) || format.equals(ImageFormat.WEBP)) {
                return Set.of(CodecCapability.ANIMATED);
            }
            if (format.equals(ImageFormat.ICO)) {
                return Set.of(CodecCapability.MULTI_IMAGE);
            }
            return Set.of();
        }

        @Override
        public int maxSignatureBytes() {
            return SystemImageSignatures.maxSignatureBytes(format);
        }

        @Override
        public boolean matchesSignature(MemorySegment prefix) {
            return SystemImageSignatures.matches(format, prefix);
        }

        @Override
        public ImageHeader readHeader(MemorySegment source) {
            return backend.readHeader(format, source.asReadOnly());
        }

        @Override
        public ImageDecodeSession open(MemorySegment source, DecodeOptions options) {
            return backend.open(format, source.asReadOnly(), options);
        }
    }
}
