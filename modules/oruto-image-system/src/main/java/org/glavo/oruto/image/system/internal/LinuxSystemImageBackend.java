package org.glavo.oruto.image.system.internal;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.util.List;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.spi.ImageDecodeSession;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.*;

/// Optional Linux {@code libgdk_pixbuf-2.0.so.0} FFM probe that degrades cleanly when absent.
@NotNullByDefault
final class LinuxSystemImageBackend implements SystemImageBackend {
    private static final Linker LINKER = Linker.nativeLinker();
    private static final @Unmodifiable List<ImageFormat> FORMATS = List.of(
            ImageFormat.BMP, ImageFormat.ICO, ImageFormat.GIF, ImageFormat.WEBP, ImageFormat.JPEG, ImageFormat.PNG);

    private final MethodHandle loaderNew;

    private LinuxSystemImageBackend(MethodHandle loaderNew) {
        this.loaderNew = loaderNew;
    }

    /// Probes optional {@code libgdk_pixbuf-2.0.so.0}, returning null on minimal or headless hosts.
    static @Nullable LinuxSystemImageBackend tryCreate() {
        try {
            var arena = Arena.global();
            var lib = SymbolLookup.libraryLookup("libgdk_pixbuf-2.0.so.0", arena);
            if (lib.find("gdk_pixbuf_loader_new").isEmpty()) return null;
            return new LinuxSystemImageBackend(
                    LINKER.downcallHandle(lib.findOrThrow("gdk_pixbuf_loader_new"),
                            FunctionDescriptor.of(ADDRESS)));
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
        throw new UnsupportedImageFormatException("Linux system image decode requires installed GdkPixbuf loader");
    }

    @Override
    public ImageDecodeSession open(ImageFormat format, MemorySegment source, DecodeOptions options) {
        @SuppressWarnings("unused")
        var ignored = loaderNew;
        throw new UnsupportedImageFormatException("Linux system image decode unavailable for " + format.id());
    }
}
