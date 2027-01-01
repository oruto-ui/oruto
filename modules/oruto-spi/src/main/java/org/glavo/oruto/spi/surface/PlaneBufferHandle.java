package org.glavo.oruto.spi.surface;

import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Sealed buffer handle delivered to hardware planes without exposing FFM linker or reflection types.
@NotNullByDefault
public sealed interface PlaneBufferHandle {
    /// Logical pixel width of the buffer.
    int width();

    /// Logical pixel height of the buffer.
    int height();

    /// Pixel format matching the buffer layout.
    PlanePixelFormat format();

    /// YUV-to-RGB color matrix used when scanning out planar YUV buffers.
    @NotNullByDefault
    enum ColorMatrix {
        /// Standard-definition ITU-R BT.601 matrix.
        BT601,
        /// High-definition ITU-R BT.709 matrix.
        BT709,
        /// Ultra-high-definition / HDR ITU-R BT.2020 matrix.
        BT2020
    }

    /// Sample quantization range used for planar YUV buffers.
    @NotNullByDefault
    enum ColorRange {
        /// Studio / video range (luma 16..235, chroma 16..240 for 8-bit).
        LIMITED,
        /// Full 0..255 (or 0..1023) quantization range.
        FULL
    }

    /// Semi-planar YUV (`NV12` or `P010`) memory planes with color-matrix metadata.
    ///
    /// @param width pixel width (positive)
    /// @param height pixel height (positive)
    /// @param format planar YUV pixel format
    /// @param lumaPlane Y plane storage
    /// @param lumaStrideBytes Y plane row stride in bytes
    /// @param chromaPlane interleaved UV plane storage
    /// @param chromaStrideBytes UV plane row stride in bytes
    /// @param colorMatrix YUV-to-RGB conversion matrix
    /// @param colorRange limited or full quantization range
    @NotNullByDefault
    record PlanarYUVBuffer(
            int width,
            int height,
            PlanePixelFormat format,
            MemorySegment lumaPlane,
            int lumaStrideBytes,
            MemorySegment chromaPlane,
            int chromaStrideBytes,
            ColorMatrix colorMatrix,
            ColorRange colorRange
    ) implements PlaneBufferHandle {
        /// Validates planar YUV format, dimensions, strides, and backing segment sizes.
        public PlanarYUVBuffer {
            Objects.requireNonNull(format, "format");
            Objects.requireNonNull(lumaPlane, "lumaPlane");
            Objects.requireNonNull(chromaPlane, "chromaPlane");
            Objects.requireNonNull(colorMatrix, "colorMatrix");
            Objects.requireNonNull(colorRange, "colorRange");
            if (!format.isPlanarYUV()) {
                throw new IllegalArgumentException("Expected planar YUV format, got " + format);
            }
            if (width <= 0 || height <= 0) {
                throw new IllegalArgumentException("Planar YUV dimensions must be positive");
            }
            int sampleBytes = format.primaryBytesPerPixel();
            long minLumaStride = (long) width * sampleBytes;
            int chromaWidth = (width + 1) / 2;
            int chromaHeight = (height + 1) / 2;
            long minChromaStride = (long) chromaWidth * 2L * sampleBytes;
            if (lumaStrideBytes < minLumaStride || chromaStrideBytes < minChromaStride) {
                throw new IllegalArgumentException("Insufficient planar YUV stride");
            }
            long requiredLuma = (long) (height - 1) * lumaStrideBytes + minLumaStride;
            long requiredChroma = (long) (chromaHeight - 1) * chromaStrideBytes + minChromaStride;
            if (lumaPlane.byteSize() < requiredLuma || chromaPlane.byteSize() < requiredChroma) {
                throw new IllegalArgumentException("Planar YUV segment is smaller than required layout");
            }
        }
    }

    /// Single-plane linear RGB/RGBA pixel storage.
    ///
    /// @param width pixel width (positive)
    /// @param height pixel height (positive)
    /// @param format non-planar RGB/RGBA pixel format
    /// @param pixels backing pixel storage
    /// @param strideBytes row stride in bytes
    @NotNullByDefault
    record LinearRGBABuffer(
            int width,
            int height,
            PlanePixelFormat format,
            MemorySegment pixels,
            int strideBytes
    ) implements PlaneBufferHandle {
        /// Validates non-planar format, dimensions, stride, and backing segment size.
        public LinearRGBABuffer {
            Objects.requireNonNull(format, "format");
            Objects.requireNonNull(pixels, "pixels");
            if (format.isPlanarYUV()) {
                throw new IllegalArgumentException("Expected non-planar RGB/RGBA format, got " + format);
            }
            if (width <= 0 || height <= 0) {
                throw new IllegalArgumentException("Buffer dimensions must be positive");
            }
            long minRowBytes = (long) width * format.primaryBytesPerPixel();
            if (strideBytes < minRowBytes) {
                throw new IllegalArgumentException("Insufficient buffer stride");
            }
            long required = (long) (height - 1) * strideBytes + minRowBytes;
            if (pixels.byteSize() < required) {
                throw new IllegalArgumentException("Pixel segment is smaller than required layout");
            }
        }
    }

    /// Opaque Linux/DRM DMA-BUF multi-plane handle with optional format modifier.
    ///
    /// @param width pixel width (positive)
    /// @param height pixel height (positive)
    /// @param format plane pixel format
    /// @param planeFDs file descriptor per plane (1..4 entries)
    /// @param planeOffsets byte offset per plane
    /// @param planeStrides byte stride per plane
    /// @param modifier DRM format modifier (`0` for linear)
    @NotNullByDefault
    record DMABufHandle(
            int width,
            int height,
            PlanePixelFormat format,
            int @Unmodifiable [] planeFDs,
            int @Unmodifiable [] planeOffsets,
            int @Unmodifiable [] planeStrides,
            long modifier
    ) implements PlaneBufferHandle {
        /// Defensively copies plane arrays and validates matching plane counts.
        public DMABufHandle {
            Objects.requireNonNull(format, "format");
            Objects.requireNonNull(planeFDs, "planeFDs");
            Objects.requireNonNull(planeOffsets, "planeOffsets");
            Objects.requireNonNull(planeStrides, "planeStrides");
            if (width <= 0 || height <= 0) {
                throw new IllegalArgumentException("DMA-BUF dimensions must be positive");
            }
            int count = planeFDs.length;
            if (count < 1 || count > 4 || planeOffsets.length != count || planeStrides.length != count) {
                throw new IllegalArgumentException("DMA-BUF plane arrays must match and contain 1..4 entries");
            }
            planeFDs = planeFDs.clone();
            planeOffsets = planeOffsets.clone();
            planeStrides = planeStrides.clone();
            for (int i = 0; i < count; i++) {
                if (planeFDs[i] < 0 || planeOffsets[i] < 0 || planeStrides[i] <= 0) {
                    throw new IllegalArgumentException("Invalid DMA-BUF plane parameters at index " + i);
                }
            }
        }

        /// Returns a defensive copy of the plane file descriptors.
        @Override
        public int @Unmodifiable [] planeFDs() {
            return planeFDs.clone();
        }

        /// Returns a defensive copy of the plane byte offsets.
        @Override
        public int @Unmodifiable [] planeOffsets() {
            return planeOffsets.clone();
        }

        /// Returns a defensive copy of the plane byte strides.
        @Override
        public int @Unmodifiable [] planeStrides() {
            return planeStrides.clone();
        }
    }

    /// Opaque Windows DXGI shared-handle reference for DirectComposition / MPO presentation.
    ///
    /// @param sharedHandle non-zero NT or KMT shared handle value
    /// @param width pixel width (positive)
    /// @param height pixel height (positive)
    /// @param format plane pixel format
    /// @param subresourceIndex subresource index within the DXGI resource
    @NotNullByDefault
    record DXGIHandle(
            long sharedHandle,
            int width,
            int height,
            PlanePixelFormat format,
            int subresourceIndex
    ) implements PlaneBufferHandle {
        /// Validates handle identity, dimensions, and subresource index.
        public DXGIHandle {
            Objects.requireNonNull(format, "format");
            if (sharedHandle == 0L) {
                throw new IllegalArgumentException("DXGI shared handle must be non-zero");
            }
            if (width <= 0 || height <= 0 || subresourceIndex < 0) {
                throw new IllegalArgumentException("Invalid DXGI handle dimensions or subresource index");
            }
        }
    }

    /// Opaque macOS `IOSurfaceRef` handle for Core Animation sublayer presentation.
    ///
    /// @param ioSurfaceRef non-zero `IOSurfaceRef` pointer value
    /// @param width pixel width (positive)
    /// @param height pixel height (positive)
    /// @param format plane pixel format
    @NotNullByDefault
    record IOSurfaceHandle(
            long ioSurfaceRef,
            int width,
            int height,
            PlanePixelFormat format
    ) implements PlaneBufferHandle {
        /// Validates pointer identity and dimensions.
        public IOSurfaceHandle {
            Objects.requireNonNull(format, "format");
            if (ioSurfaceRef == 0L) {
                throw new IllegalArgumentException("IOSurface reference must be non-zero");
            }
            if (width <= 0 || height <= 0) {
                throw new IllegalArgumentException("IOSurface dimensions must be positive");
            }
        }
    }
}
