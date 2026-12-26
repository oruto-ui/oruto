package org.glavo.oruto.image;

import org.glavo.oruto.base.color.ColorSpace;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Strided pixel storage. Finish all reads and writes before closing.
@SuppressWarnings("exports")
@NotNullByDefault
public final class PixelBuffer implements AutoCloseable {
    /// Width in pixels.
    private final int width;
    /// Height in pixels.
    private final int height;
    /// Distance between row starts.
    private final int strideBytes;
    /// Pixel layout.
    private final PixelFormat pixelFormat;
    /// Alpha representation.
    private final AlphaMode alphaMode;
    /// Stored RGB encoding.
    private final ColorSpace colorSpace;
    /// Storage limited to this buffer.
    private final MemorySegment storage;
    /// Whether storage was allocated by this buffer.
    private final boolean owned;
    /// Native storage owner, if any.
    private final @Nullable Arena arena;
    /// One-way close state.
    private final AtomicBoolean closed = new AtomicBoolean();

    /// Restricts access to the validated row span.
    private PixelBuffer(MemorySegment segment, int width, int height, int strideBytes,
                        PixelFormat pixelFormat, AlphaMode alphaMode, ColorSpace colorSpace,
                        boolean owned, @Nullable Arena arena) {
        long size = size(width, height, strideBytes, pixelFormat);
        if (segment.byteSize() < size) {
            throw new IllegalArgumentException("Segment too short");
        }
        this.storage = segment.asSlice(0, size);
        this.width = width;
        this.height = height;
        this.strideBytes = strideBytes;
        this.pixelFormat = Objects.requireNonNull(pixelFormat);
        this.alphaMode = Objects.requireNonNull(alphaMode);
        this.colorSpace = Objects.requireNonNull(colorSpace);
        this.owned = owned;
        this.arena = arena;
    }

    /// Checks row bounds before allocating.
    private static long size(int width, int height, int stride, PixelFormat format) {
        if (width <= 0 || height <= 0 || stride < format.minStrideBytes(width)) {
            throw new IllegalArgumentException("Invalid dimensions or stride");
        }
        return (long) stride * height;
    }

    /// Allocates tightly packed heap storage.
    public static PixelBuffer allocateHeap(int width, int height,
                                           PixelFormat pixelFormat, AlphaMode alphaMode, ColorSpace colorSpace) {
        long stride = pixelFormat.minStrideBytes(width);
        if (stride > Integer.MAX_VALUE) {
            throw new ImageLimitExceededException("Stride exceeds integer range");
        }
        return allocateHeap(width, height, (int) stride, pixelFormat, alphaMode, colorSpace);
    }

    /// Allocates padded heap storage.
    public static PixelBuffer allocateHeap(int width, int height, int strideBytes,
                                           PixelFormat pixelFormat, AlphaMode alphaMode, ColorSpace colorSpace) {
        long bytes = size(width, height, strideBytes, pixelFormat);
        if (bytes > Integer.MAX_VALUE - 8) {
            throw new ImageLimitExceededException("Heap buffer exceeds array size");
        }
        return new PixelBuffer(MemorySegment.ofArray(new byte[(int) bytes]), width, height, strideBytes,
                pixelFormat, alphaMode, colorSpace, true, null);
    }

    /// Allocates native storage accessible across threads until closed.
    public static PixelBuffer allocateOffHeap(int width, int height, int strideBytes,
                                               PixelFormat pixelFormat, AlphaMode alphaMode, ColorSpace colorSpace) {
        long bytes = size(width, height, strideBytes, pixelFormat);
        Arena arena = Arena.ofShared();
        try {
            return new PixelBuffer(arena.allocate(bytes), width, height, strideBytes,
                    pixelFormat, alphaMode, colorSpace, true, arena);
        } catch (RuntimeException | Error failure) {
            arena.close();
            throw failure;
        }
    }

    /// Borrows the segment without taking ownership of its lifetime.
    public static PixelBuffer wrapBorrowed(MemorySegment segment, int width, int height, int strideBytes,
                                               PixelFormat pixelFormat, AlphaMode alphaMode, ColorSpace colorSpace) {
        return new PixelBuffer(segment, width, height, strideBytes, pixelFormat, alphaMode, colorSpace,
                false, null);
    }

    /// Width in pixels.
    public int width() {
        return width;
    }

    /// Height in pixels.
    public int height() {
        return height;
    }

    /// Distance between row starts.
    public int strideBytes() {
        return strideBytes;
    }

    /// Pixel layout.
    public PixelFormat pixelFormat() {
        return pixelFormat;
    }

    /// Alpha representation.
    public AlphaMode alphaMode() {
        return alphaMode;
    }

    /// Stored RGB encoding.
    public ColorSpace colorSpace() {
        return colorSpace;
    }

    /// Returns the checked start offset of a row.
    public long rowOffset(int y) {
        return (long) Objects.checkIndex(y, height) * strideBytes;
    }

    /// Returns total bytes including padding.
    public long byteSize() {
        return storage.byteSize();
    }

    /// Reports whether the buffer owns its storage.
    public boolean isOwned() {
        return owned;
    }

    /// Reports logical closure, including for borrowed buffers.
    public boolean isClosed() {
        return closed.get();
    }

    /// Returns live storage or throws IllegalStateException after close.
    public MemorySegment segment() {
        if (isClosed()) {
            throw new IllegalStateException("Buffer is closed");
        }
        return storage;
    }

    /// Copies matching pixels row by row without touching padding.
    public void copyTo(PixelBuffer destination) {
        if (width != destination.width || height != destination.height || pixelFormat != destination.pixelFormat
                || alphaMode != destination.alphaMode || colorSpace != destination.colorSpace) {
            throw new IllegalArgumentException("Incompatible pixel buffers");
        }
        var source = segment();
        var target = destination.segment();
        long bytes = pixelFormat.minStrideBytes(width);
        for (int y = 0; y < height; y++) {
            MemorySegment.copy(source, rowOffset(y), target, destination.rowOffset(y), bytes);
        }
    }

    /// Releases owned native storage at most once.
    @Override
    public void close() {
        if (closed.compareAndSet(false, true) && arena != null) {
            arena.close();
        }
    }
}
