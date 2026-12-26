package org.glavo.oruto.image;

import org.glavo.oruto.base.color.ColorSpace;
import org.jetbrains.annotations.NotNullByDefault;

/// Supplies writable buffers whose ownership transfers to the caller.
@SuppressWarnings("exports")
@NotNullByDefault
@FunctionalInterface
public interface PixelBufferAllocator {
    /// Allocates the requested layout with optional row padding.
    PixelBuffer allocate(int width, int height, PixelFormat pixelFormat, AlphaMode alphaMode, ColorSpace colorSpace);

    /// Lower bound for preallocation budget checks, including known padding.
    default long minStrideBytes(int width, PixelFormat format) {
        return format.minStrideBytes(width);
    }

    /// Returns a tightly packed heap allocator.
    static PixelBufferAllocator heap() {
        return PixelBuffer::allocateHeap;
    }

    /// Returns a tightly packed shared native allocator.
    static PixelBufferAllocator offHeap() {
        return offHeapAligned(1);
    }

    /// Rounds native row strides up to a positive power of two.
    static PixelBufferAllocator offHeapAligned(int rowAlignmentBytes) {
        if (rowAlignmentBytes <= 0 || Integer.bitCount(rowAlignmentBytes) != 1) {
            throw new IllegalArgumentException("Alignment must be a positive power of two");
        }
        return new NativeAllocator(rowAlignmentBytes);
    }
}

/// Shared native storage with a known power-of-two row alignment.
@NotNullByDefault
record NativeAllocator(int alignment) implements PixelBufferAllocator {
    /// Includes row padding in budget checks.
    @Override
    public long minStrideBytes(int width, PixelFormat format) {
        long mask = alignment - 1L;
        return (format.minStrideBytes(width) + mask) & ~mask;
    }

    /// Allocates the same stride reported for budget checks.
    @Override
    public PixelBuffer allocate(int width, int height, PixelFormat format, AlphaMode alpha, ColorSpace space) {
        long stride = minStrideBytes(width, format);
        if (stride > Integer.MAX_VALUE) {
            throw new ImageLimitExceededException("Stride exceeds integer range");
        }
        return PixelBuffer.allocateOffHeap(width, height, (int) stride, format, alpha, space);
    }
}
