package org.glavo.oruto.image.system.internal;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.util.List;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.spi.ImageDecodeSession;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.*;

/// Android NDK {@code AImageDecoder} ({@code libjnigraphics.so}, API 30+) FFM backend.
@NotNullByDefault
final class AndroidImageDecoderBackend implements SystemImageBackend {
    private static final Linker LINKER = Linker.nativeLinker();
    private static final @Unmodifiable List<ImageFormat> FORMATS = List.of(
            ImageFormat.BMP, ImageFormat.ICO, ImageFormat.GIF, ImageFormat.WEBP,
            ImageFormat.AVIF, ImageFormat.HEIF, ImageFormat.JPEG, ImageFormat.PNG);

    private final MethodHandle createFromBuffer;
    private final MethodHandle deleteDecoder;
    private final MethodHandle getHeaderInfo;
    private final MethodHandle headerGetWidth;
    private final MethodHandle headerGetHeight;
    private final MethodHandle setTargetSize;
    private final MethodHandle setUnpremultiplied;
    private final MethodHandle decodeImage;

    private AndroidImageDecoderBackend(MethodHandle createFromBuffer, MethodHandle deleteDecoder,
                                       MethodHandle getHeaderInfo, MethodHandle headerGetWidth,
                                       MethodHandle headerGetHeight, MethodHandle setTargetSize,
                                       MethodHandle setUnpremultiplied, MethodHandle decodeImage) {
        this.createFromBuffer = createFromBuffer;
        this.deleteDecoder = deleteDecoder;
        this.getHeaderInfo = getHeaderInfo;
        this.headerGetWidth = headerGetWidth;
        this.headerGetHeight = headerGetHeight;
        this.setTargetSize = setTargetSize;
        this.setUnpremultiplied = setUnpremultiplied;
        this.decodeImage = decodeImage;
    }

    static @Nullable AndroidImageDecoderBackend tryCreate() {
        try {
            var arena = Arena.global();
            var lib = SymbolLookup.libraryLookup("libjnigraphics.so", arena);
            if (lib.find("AImageDecoder_createFromBuffer").isEmpty()) return null;
            return new AndroidImageDecoderBackend(
                    LINKER.downcallHandle(lib.findOrThrow("AImageDecoder_createFromBuffer"),
                            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_LONG, ADDRESS)),
                    LINKER.downcallHandle(lib.findOrThrow("AImageDecoder_delete"),
                            FunctionDescriptor.ofVoid(ADDRESS)),
                    LINKER.downcallHandle(lib.findOrThrow("AImageDecoder_getHeaderInfo"),
                            FunctionDescriptor.of(ADDRESS, ADDRESS)),
                    LINKER.downcallHandle(lib.findOrThrow("AImageDecoderHeaderInfo_getWidth"),
                            FunctionDescriptor.of(JAVA_INT, ADDRESS)),
                    LINKER.downcallHandle(lib.findOrThrow("AImageDecoderHeaderInfo_getHeight"),
                            FunctionDescriptor.of(JAVA_INT, ADDRESS)),
                    LINKER.downcallHandle(lib.findOrThrow("AImageDecoder_setTargetSize"),
                            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT)),
                    LINKER.downcallHandle(lib.findOrThrow("AImageDecoder_setUnpremultipliedRequired"),
                            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT)),
                    LINKER.downcallHandle(lib.findOrThrow("AImageDecoder_decodeImage"),
                            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG, JAVA_LONG)));
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Override
    public @Unmodifiable List<ImageFormat> supportedFormats() {
        return FORMATS;
    }

    @Override
    public ImageHeader readHeader(ImageFormat format, MemorySegment source) {
        try (var s = open(format, source, DecodeOptions.defaults())) {
            return s.header();
        }
    }

    @Override
    public ImageDecodeSession open(ImageFormat format, MemorySegment source, DecodeOptions options) {
        return new Session(format, source, options);
    }

    @NotNullByDefault
    private final class Session implements ImageDecodeSession {
        private final Arena arena;
        private final MemorySegment decoder;
        private final ImageHeader header;
        private final DecodeOptions options;
        private boolean consumed;
        private boolean closed;

        Session(ImageFormat format, MemorySegment source, DecodeOptions options) {
            this.arena = Arena.ofConfined();
            this.options = options;
            MemorySegment dec = MemorySegment.NULL;
            try {
                var nativeBytes = arena.allocate(Math.max(1L, source.byteSize()));
                if (source.byteSize() > 0) MemorySegment.copy(source, 0, nativeBytes, 0, source.byteSize());
                var outPtr = arena.allocate(ADDRESS);
                int rc = (int) createFromBuffer.invokeExact(nativeBytes, source.byteSize(), outPtr);
                if (rc != 0) throw new UnsupportedImageFormatException("AImageDecoder_createFromBuffer failed: " + rc);
                dec = outPtr.get(ADDRESS, 0);
                var info = (MemorySegment) getHeaderInfo.invokeExact(dec);
                int w = (int) headerGetWidth.invokeExact(info);
                int h = (int) headerGetHeight.invokeExact(info);
                this.decoder = dec;
                this.header = new ImageHeader(format, ContainerKind.SINGLE, w, h,
                        PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ImageOrientation.NORMAL,
                        ImageColorInfo.SRGB, 1, 0, List.of(), List.of());
            } catch (RuntimeException | Error ex) {
                if (!dec.equals(MemorySegment.NULL)) {
                    try { deleteDecoder.invokeExact(dec); } catch (Throwable ignored) {}
                }
                arena.close();
                throw ex;
            } catch (Throwable t) {
                if (!dec.equals(MemorySegment.NULL)) {
                    try { deleteDecoder.invokeExact(dec); } catch (Throwable ignored) {}
                }
                arena.close();
                var ex = new UnsupportedImageFormatException("AImageDecoder failed");
                ex.initCause(t);
                throw ex;
            }
        }

        @Override public ImageHeader header() { return header; }

        @Override public @Nullable ImageFrame decodeNextFrame() {
            if (closed) throw new IllegalStateException("AImageDecoder session closed");
            if (consumed) return null;
            consumed = true;
            return decodeFrame(0);
        }

        @Override public ImageFrame decodeFrame(int index) {
            if (closed) throw new IllegalStateException("AImageDecoder session closed");
            if (index != 0) throw new IndexOutOfBoundsException(index);
            int w = header.width(), h = header.height();
            if (w <= 0 || h <= 0 || w > options.maxDimension() || h > options.maxDimension()
                    || (long) w * h * 4L > options.maxPixelBytes()) {
                throw new ImageLimitExceededException("AImageDecoder image exceeds decode limits");
            }
            try (var callArena = Arena.ofConfined()) {
                int rc = (int) setTargetSize.invokeExact(decoder, w, h);
                if (rc != 0) throw new CorruptImageException("AImageDecoder_setTargetSize failed: " + rc);
                var alpha = options.preferredAlphaMode() == AlphaMode.PREMULTIPLIED
                        ? AlphaMode.PREMULTIPLIED : AlphaMode.STRAIGHT;
                int ignored = (int) setUnpremultiplied.invokeExact(decoder, alpha == AlphaMode.STRAIGHT ? 1 : 0);
                long stride = (long) w * 4;
                long size = stride * h;
                var pixels = callArena.allocate(size);
                rc = (int) decodeImage.invokeExact(decoder, pixels, stride, size);
                if (rc != 0) throw new CorruptImageException("AImageDecoder_decodeImage failed: " + rc);
                var out = options.allocator().allocate(w, h, PixelFormat.RGBA8_UNORM, alpha, ColorSpace.SRGB);
                try {
                    for (int y = 0; y < h; y++) {
                        MemorySegment.copy(pixels, y * stride, out.segment(), out.rowOffset(y), stride);
                    }
                    return new ImageFrame(out, 0, 0);
                } catch (RuntimeException | Error ex) {
                    out.close();
                    throw ex;
                }
            } catch (RuntimeException | Error ex) {
                throw ex;
            } catch (Throwable t) {
                var ex = new CorruptImageException("AImageDecoder decode failed");
                ex.initCause(t);
                throw ex;
            }
        }

        @Override public void reset() { consumed = false; }

        @Override public void close() {
            if (closed) return;
            closed = true;
            try { deleteDecoder.invokeExact(decoder); } catch (Throwable ignored) {}
            arena.close();
        }
    }
}
