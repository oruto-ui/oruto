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

/// macOS {@code ImageIO} / {@code CoreFoundation} / {@code CoreGraphics} FFM backend.
@NotNullByDefault
final class MacOSImageIOBackend implements SystemImageBackend {
    private static final Linker LINKER = Linker.nativeLinker();
    private static final @Unmodifiable List<ImageFormat> FORMATS = List.of(
            ImageFormat.BMP, ImageFormat.ICO, ImageFormat.GIF, ImageFormat.WEBP,
            ImageFormat.AVIF, ImageFormat.HEIF, ImageFormat.JXL, ImageFormat.JPEG, ImageFormat.PNG);

    private static final GroupLayout CG_RECT = MemoryLayout.structLayout(
            JAVA_DOUBLE.withName("x"), JAVA_DOUBLE.withName("y"),
            JAVA_DOUBLE.withName("w"), JAVA_DOUBLE.withName("h"));

    private final MethodHandle cfDataCreate;
    private final MethodHandle cfRelease;
    private final MethodHandle cgSourceCreate;
    private final MethodHandle cgSourceGetCount;
    private final MethodHandle cgSourceCreateImageAtIndex;
    private final MethodHandle cgImageGetWidth;
    private final MethodHandle cgImageGetHeight;
    private final MethodHandle cgImageRelease;
    private final MethodHandle cgColorSpaceSRGB;
    private final MethodHandle cgBitmapContextCreate;
    private final MethodHandle cgContextDrawImage;
    private final MethodHandle cgContextRelease;

    private MacOSImageIOBackend(MethodHandle cfDataCreate, MethodHandle cfRelease, MethodHandle cgSourceCreate,
                                MethodHandle cgSourceGetCount, MethodHandle cgSourceCreateImageAtIndex,
                                MethodHandle cgImageGetWidth, MethodHandle cgImageGetHeight,
                                MethodHandle cgImageRelease, MethodHandle cgColorSpaceSRGB,
                                MethodHandle cgBitmapContextCreate, MethodHandle cgContextDrawImage,
                                MethodHandle cgContextRelease) {
        this.cfDataCreate = cfDataCreate;
        this.cfRelease = cfRelease;
        this.cgSourceCreate = cgSourceCreate;
        this.cgSourceGetCount = cgSourceGetCount;
        this.cgSourceCreateImageAtIndex = cgSourceCreateImageAtIndex;
        this.cgImageGetWidth = cgImageGetWidth;
        this.cgImageGetHeight = cgImageGetHeight;
        this.cgImageRelease = cgImageRelease;
        this.cgColorSpaceSRGB = cgColorSpaceSRGB;
        this.cgBitmapContextCreate = cgBitmapContextCreate;
        this.cgContextDrawImage = cgContextDrawImage;
        this.cgContextRelease = cgContextRelease;
    }

    static @Nullable MacOSImageIOBackend tryCreate() {
        try {
            var arena = Arena.global();
            var cf = SymbolLookup.libraryLookup(
                    "/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation", arena);
            var io = SymbolLookup.libraryLookup(
                    "/System/Library/Frameworks/ImageIO.framework/ImageIO", arena);
            var cg = SymbolLookup.libraryLookup(
                    "/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics", arena);
            return new MacOSImageIOBackend(
                    LINKER.downcallHandle(cf.findOrThrow("CFDataCreate"),
                            FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_LONG)),
                    LINKER.downcallHandle(cf.findOrThrow("CFRelease"),
                            FunctionDescriptor.ofVoid(ADDRESS)),
                    LINKER.downcallHandle(io.findOrThrow("CGImageSourceCreateWithData"),
                            FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS)),
                    LINKER.downcallHandle(io.findOrThrow("CGImageSourceGetCount"),
                            FunctionDescriptor.of(JAVA_LONG, ADDRESS)),
                    LINKER.downcallHandle(io.findOrThrow("CGImageSourceCreateImageAtIndex"),
                            FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_LONG, ADDRESS)),
                    LINKER.downcallHandle(cg.findOrThrow("CGImageGetWidth"),
                            FunctionDescriptor.of(JAVA_LONG, ADDRESS)),
                    LINKER.downcallHandle(cg.findOrThrow("CGImageGetHeight"),
                            FunctionDescriptor.of(JAVA_LONG, ADDRESS)),
                    LINKER.downcallHandle(cg.findOrThrow("CGImageRelease"),
                            FunctionDescriptor.ofVoid(ADDRESS)),
                    LINKER.downcallHandle(cg.findOrThrow("CGColorSpaceCreateDeviceRGB"),
                            FunctionDescriptor.of(ADDRESS)),
                    LINKER.downcallHandle(cg.findOrThrow("CGBitmapContextCreate"),
                            FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG,
                                    ADDRESS, JAVA_INT)),
                    LINKER.downcallHandle(cg.findOrThrow("CGContextDrawImage"),
                            FunctionDescriptor.ofVoid(ADDRESS, CG_RECT, ADDRESS)),
                    LINKER.downcallHandle(cg.findOrThrow("CGContextRelease"),
                            FunctionDescriptor.ofVoid(ADDRESS)));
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
        try (var session = open(format, source, DecodeOptions.defaults())) {
            return session.header();
        }
    }

    @Override
    public ImageDecodeSession open(ImageFormat format, MemorySegment source, DecodeOptions options) {
        return new Session(format, source, options);
    }

    @NotNullByDefault
    private final class Session implements ImageDecodeSession {
        private final ImageFormat format;
        private final DecodeOptions options;
        private final Arena arena;
        private final MemorySegment cfData;
        private final MemorySegment imageSource;
        private final ImageHeader header;
        private int nextIndex;
        private boolean closed;

        Session(ImageFormat format, MemorySegment source, DecodeOptions options) {
            this.format = format;
            this.options = options;
            this.arena = Arena.ofConfined();
            MemorySegment dataRef = MemorySegment.NULL;
            MemorySegment srcRef = MemorySegment.NULL;
            MemorySegment img0 = MemorySegment.NULL;
            try {
                var nativeBytes = arena.allocate(Math.max(1L, source.byteSize()));
                if (source.byteSize() > 0) MemorySegment.copy(source, 0, nativeBytes, 0, source.byteSize());
                dataRef = (MemorySegment) cfDataCreate.invokeExact(MemorySegment.NULL, nativeBytes, source.byteSize());
                if (dataRef.equals(MemorySegment.NULL)) throw new CorruptImageException("CFDataCreate failed");
                srcRef = (MemorySegment) cgSourceCreate.invokeExact(dataRef, MemorySegment.NULL);
                if (srcRef.equals(MemorySegment.NULL)) {
                    throw new UnsupportedImageFormatException("ImageIO could not open " + format.id());
                }
                int count = (int) Math.max(1L, (long) cgSourceGetCount.invokeExact(srcRef));
                img0 = (MemorySegment) cgSourceCreateImageAtIndex.invokeExact(srcRef, 0L, MemorySegment.NULL);
                if (img0.equals(MemorySegment.NULL)) {
                    throw new UnsupportedImageFormatException("ImageIO could not decode " + format.id());
                }
                int w = (int) (long) cgImageGetWidth.invokeExact(img0);
                int h = (int) (long) cgImageGetHeight.invokeExact(img0);
                this.cfData = dataRef;
                this.imageSource = srcRef;
                var kind = format.equals(ImageFormat.GIF) && count > 1 ? ContainerKind.ANIMATED
                        : format.equals(ImageFormat.ICO) && count > 1 ? ContainerKind.MULTI_IMAGE
                        : ContainerKind.SINGLE;
                this.header = new ImageHeader(format, kind, w, h, PixelFormat.RGBA8_UNORM, AlphaMode.PREMULTIPLIED,
                        ImageOrientation.NORMAL, ImageColorInfo.SRGB, count, 0, List.of(), List.of());
            } catch (RuntimeException | Error ex) {
                releaseImg(img0);
                releaseCF(srcRef);
                releaseCF(dataRef);
                arena.close();
                throw ex;
            } catch (Throwable t) {
                releaseImg(img0);
                releaseCF(srcRef);
                releaseCF(dataRef);
                arena.close();
                var ex = new UnsupportedImageFormatException("ImageIO invocation failed");
                ex.initCause(t);
                throw ex;
            } finally {
                releaseImg(img0);
            }
        }

        private void releaseCF(MemorySegment ref) {
            if (!ref.equals(MemorySegment.NULL)) {
                try { cfRelease.invokeExact(ref); } catch (Throwable ignored) {}
            }
        }

        private void releaseImg(MemorySegment ref) {
            if (!ref.equals(MemorySegment.NULL)) {
                try { cgImageRelease.invokeExact(ref); } catch (Throwable ignored) {}
            }
        }

        @Override public ImageHeader header() { return header; }

        @Override public @Nullable ImageFrame decodeNextFrame() {
            if (closed) throw new IllegalStateException("ImageIO session closed");
            if (nextIndex >= header.frameCount()) return null;
            return decodeFrame(nextIndex++);
        }

        @Override public ImageFrame decodeFrame(int index) {
            if (closed) throw new IllegalStateException("ImageIO session closed");
            if (index < 0 || index >= header.frameCount()) throw new IndexOutOfBoundsException(index);
            MemorySegment img = MemorySegment.NULL;
            MemorySegment cs = MemorySegment.NULL;
            MemorySegment ctx = MemorySegment.NULL;
            try (var callArena = Arena.ofConfined()) {
                img = (MemorySegment) cgSourceCreateImageAtIndex.invokeExact(imageSource, (long) index, MemorySegment.NULL);
                if (img.equals(MemorySegment.NULL)) throw new CorruptImageException("CGImageSourceCreateImageAtIndex failed");
                int w = (int) (long) cgImageGetWidth.invokeExact(img);
                int h = (int) (long) cgImageGetHeight.invokeExact(img);
                if (w <= 0 || h <= 0 || w > options.maxDimension() || h > options.maxDimension()
                        || (long) w * h * 4L > options.maxPixelBytes()) {
                    throw new ImageLimitExceededException("ImageIO image exceeds decode limits");
                }
                int stride = w * 4;
                var pixels = callArena.allocate((long) stride * h);
                cs = (MemorySegment) cgColorSpaceSRGB.invokeExact();
                // kCGImageAlphaPremultipliedLast (1) | kCGBitmapByteOrder32Big (4 << 12)
                int bitmapInfo = 1 | (4 << 12);
                ctx = (MemorySegment) cgBitmapContextCreate.invokeExact(
                        pixels, (long) w, (long) h, 8L, (long) stride, cs, bitmapInfo);
                if (ctx.equals(MemorySegment.NULL)) throw new CorruptImageException("CGBitmapContextCreate failed");
                var rect = callArena.allocate(CG_RECT);
                rect.set(JAVA_DOUBLE, 0, 0.0);
                rect.set(JAVA_DOUBLE, 8, 0.0);
                rect.set(JAVA_DOUBLE, 16, w);
                rect.set(JAVA_DOUBLE, 24, h);
                cgContextDrawImage.invokeExact(ctx, rect, img);

                var out = options.allocator().allocate(w, h, PixelFormat.RGBA8_UNORM,
                        AlphaMode.PREMULTIPLIED, ColorSpace.SRGB);
                try {
                    for (int y = 0; y < h; y++) {
                        MemorySegment.copy(pixels, (long) y * stride, out.segment(), out.rowOffset(y), stride);
                    }
                    return new ImageFrame(out, format.equals(ImageFormat.GIF) ? 100_000_000L : 0L, index);
                } catch (RuntimeException | Error ex) {
                    out.close();
                    throw ex;
                }
            } catch (RuntimeException | Error ex) {
                throw ex;
            } catch (Throwable t) {
                var ex = new CorruptImageException("ImageIO decode failed");
                ex.initCause(t);
                throw ex;
            } finally {
                if (!ctx.equals(MemorySegment.NULL)) {
                    try { cgContextRelease.invokeExact(ctx); } catch (Throwable ignored) {}
                }
                releaseCF(cs);
                releaseImg(img);
            }
        }

        @Override public void reset() {
            if (closed) throw new IllegalStateException("ImageIO session closed");
            nextIndex = 0;
        }

        @Override public void close() {
            if (closed) return;
            closed = true;
            releaseCF(imageSource);
            releaseCF(cfData);
            arena.close();
        }
    }
}
