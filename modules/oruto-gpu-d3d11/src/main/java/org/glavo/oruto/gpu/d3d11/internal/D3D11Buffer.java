package org.glavo.oruto.gpu.d3d11.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.*;
import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.gpu.d3d11.internal.Call.*;
import static org.glavo.oruto.gpu.d3d11.internal.COM.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Direct3D 11 buffer supporting dynamic host-writable uploads, default-usage UAV storage buffers,
/// and stride-matched structured buffer SRV/UAV views.
@NotNullByDefault
final class D3D11Buffer implements GPUBuffer {
    /// Key for cached structured or typed buffer views.
    @NotNullByDefault
    private record ViewKey(int stride, long offsetBytes, long sizeBytes) {}

    /// Default-usage structured buffer mirror created when a shader declares a stride different from the primary buffer.
    @NotNullByDefault
    private static final class StructuredMirror implements AutoCloseable {
        /// Backing {@code D3D11_RESOURCE_MISC_BUFFER_STRUCTURED} buffer.
        final COM buffer;
        /// Last CPU upload revision copied into this mirror for read-only primary buffers.
        long syncedRevision = -1L;

        /// Stores ownership of the mirror COM handle.
        StructuredMirror(COM buffer) {
            this.buffer = buffer;
        }

        /// Releases the mirror buffer.
        @Override
        public void close() {
            buffer.close();
        }
    }

    /// Owning immediate context.
    final D3D11Device device;
    /// Primary buffer lifetime.
    final COM buffer;
    /// Allocation parameters.
    private final GPUBufferDescriptor desc;
    /// Final D3D11 bind flags passed to CreateBuffer.
    final int bindFlags;
    /// {@code D3D11_USAGE} value ({@code 0 = DEFAULT}, {@code 2 = DYNAMIC}).
    private final int usageMode;
    /// Whether this buffer permits GPU UAV writes ({@link GPUBufferUsage#STORAGE}).
    private final boolean hasStorage;
    /// Structured element stride of the primary buffer, or {@code 0} when not created with {@code BUFFER_STRUCTURED}.
    private final int primaryStride;
    /// Borrowed pointer to whichever buffer (primary or mirror) currently holds the latest GPU data for UAV-writable buffers.
    private MemorySegment activeBuffer;
    /// Structured byte stride of {@link #activeBuffer}, or {@code 0} if non-structured.
    private int activeStride;
    /// Lazy non-structured GPU copy bridge used only when transferring between two structured buffers with different strides.
    private @Nullable COM rawBridge;
    /// Monotonic revision incremented on every host upload to keep read-only mirrors synchronized.
    private long uploadRevision;
    /// Shadow storage for callers replacing subranges or reading non-zero uniform slices.
    private @Nullable MemorySegment shadow;
    /// Cached typed {@code R32_FLOAT} buffer SRVs for non-structured read-only storage bindings.
    private @Nullable Map<Long, COM> readOnlySrvs;
    /// Cached structured buffer mirrors keyed by element byte stride.
    private @Nullable Map<Integer, StructuredMirror> structuredMirrors;
    /// Cached structured buffer SRVs keyed by {@link ViewKey}.
    private @Nullable Map<ViewKey, COM> structuredSrvs;
    /// Cached structured buffer UAVs keyed by {@link ViewKey}.
    private @Nullable Map<ViewKey, COM> structuredUavs;

    /// Chooses usage, bind flags, and structured misc flags according to D3D11 rules.
    D3D11Buffer(D3D11Device device, GPUBufferDescriptor desc) {
        this.device = device;
        this.desc = desc;
        int size = Math.toIntExact(desc.byteSize());
        int usage = desc.usageMask();
        int bind = 0;
        boolean hasVertexOrIndex = (usage & (GPUBufferUsage.INSTANCE.mask()
                | GPUBufferUsage.VERTEX.mask() | GPUBufferUsage.INDEX.mask())) != 0;
        boolean storage = (usage & GPUBufferUsage.STORAGE.mask()) != 0;
        boolean storageRead = (usage & GPUBufferUsage.STORAGE_READ.mask()) != 0;
        if ((usage & (GPUBufferUsage.INSTANCE.mask() | GPUBufferUsage.VERTEX.mask())) != 0) bind |= 1;
        if ((usage & GPUBufferUsage.INDEX.mask()) != 0) bind |= 2;
        if ((usage & GPUBufferUsage.UNIFORM.mask()) != 0) bind |= 4;
        if (storageRead || storage) bind |= 8;
        if (storage) bind |= 0x80;
        int width = size;
        if ((bind & 4) != 0) {
            if (bind == 4) width = Math.toIntExact((desc.byteSize() + 15L) & ~15L);
            // D3D11 forbids combining constant-buffer binding with other bind flags.
            else bind &= ~4;
        }
        int miscFlags = 0;
        int stride = 0;
        int d3dUsage = 2; // D3D11_USAGE_DYNAMIC
        int cpuAccess = 0x10000; // D3D11_CPU_ACCESS_WRITE
        if (storage) {
            // D3D11 forbids DYNAMIC usage with D3D11_BIND_UNORDERED_ACCESS.
            d3dUsage = 0; // D3D11_USAGE_DEFAULT
            cpuAccess = 0;
            // D3D11 forbids BUFFER_STRUCTURED combined with VERTEX/INDEX/CONSTANT bindings.
            if (!hasVertexOrIndex && (bind & 4) == 0) {
                miscFlags = 0x40; // D3D11_RESOURCE_MISC_BUFFER_STRUCTURED
                stride = chooseStructuredStride(width);
            }
        } else if (storageRead && !hasVertexOrIndex && (bind & 4) == 0) {
            miscFlags = 0x40;
            stride = chooseStructuredStride(width);
        }
        this.bindFlags = bind;
        this.usageMode = d3dUsage;
        this.hasStorage = storage;
        this.primaryStride = stride;
        this.byteWidth = width;
        try (var arena = Arena.ofConfined()) {
            buffer = create(CreateBuffer, device.ptr(),
                    ints(arena, byteWidth, usageMode, bindFlags, cpuAccess, miscFlags, primaryStride), NULL);
        }
        this.activeBuffer = buffer.ptr();
        this.activeStride = primaryStride;
        device.live.add(this);
    }

    /// Selects a default structured element stride dividing {@code byteWidth}, preferring 16 bytes for {@code VEC4}.
    private static int chooseStructuredStride(int byteWidth) {
        if (byteWidth % 16 == 0) return 16;
        if (byteWidth % 4 == 0) return 4;
        return 1;
    }

    /// Returns the default structured stride used when a shader does not declare an explicit stride.
    int defaultStructuredStride() {
        return primaryStride > 0 ? primaryStride : chooseStructuredStride(byteWidth);
    }

    /// Declared capacity.
    @Override public long byteSize() { return desc.byteSize(); }
    /// Permitted bindings.
    @Override public int usageMask() { return desc.usageMask(); }

    /// Uploads host bytes via {@code UpdateSubresource} for default-usage storage buffers or {@code WRITE_DISCARD} for dynamic buffers.
    @Override public void upload(MemorySegment source, long from, long to, long length) {
        if (!desc.hostWritable()) throw new IllegalStateException("Buffer is not host writable");
        java.util.Objects.checkFromIndexSize(to, length, byteSize());
        java.util.Objects.checkFromIndexSize(from, length, source.byteSize());
        if (length == 0) return;
        if (usageMode == 0) {
            // Preserve untouched regions if the latest GPU writes currently reside in a stride mirror.
            if (activeBuffer != buffer.ptr() && length != byteSize()) {
                copyBuffer(buffer.ptr(), primaryStride, activeBuffer, activeStride);
            }
            var src = source.asSlice(from, length);
            if (!src.isNative()) {
                var staged = device.stage(length);
                MemorySegment.copy(src, 0, staged, 0, length);
                src = staged;
            }
            if (to == 0 && length == byteSize()) {
                UpdateSubresource.run(device.context(), buffer.ptr(), 0, NULL, src, 0, 0);
            } else {
                var box = device.scratch;
                box.set(JAVA_INT, 0, Math.toIntExact(to));
                box.set(JAVA_INT, 4, 0);
                box.set(JAVA_INT, 8, 0);
                box.set(JAVA_INT, 12, Math.toIntExact(to + length));
                box.set(JAVA_INT, 16, 1);
                box.set(JAVA_INT, 20, 1);
                UpdateSubresource.run(device.context(), buffer.ptr(), 0, box, src, 0, 0);
            }
            if (shadow != null) {
                MemorySegment.copy(source, from, shadow, to, length);
            }
            activeBuffer = buffer.ptr();
            activeStride = primaryStride;
            written = true;
            uploadRevision++;
            return;
        }
        boolean needsUniformShadow = (desc.usageMask() & GPUBufferUsage.UNIFORM.mask()) != 0
                && (desc.byteSize() > GPU3DPipelineKind.UNIFORM_SIZE_BYTES || (bindFlags & 4) == 0);
        if (shadow == null && (length != byteSize() || needsUniformShadow)) {
            shadow = preserve();
        }
        if (shadow != null) MemorySegment.copy(source, from, shadow, to, length);
        {
            var mapped = device.scratch;
            Map.check(device.context(), buffer.ptr(), 0, 4, 0, mapped);
            try {
                MemorySegment.copy(shadow == null ? source : shadow, shadow == null ? from : 0,
                        mapped(mapped, byteSize()), 0, byteSize());
                written = true;
                uploadRevision++;
            } finally {
                Unmap.run(device.context(), buffer.ptr(), 0);
            }
        }
    }

    /// Rejects subsequent usage after {@link #close()}.
    void ensureOpen() {
        buffer.ptr();
    }

    /// Returns a CPU-readable slice of this buffer for dynamic constant-buffer staging.
    MemorySegment cpuSlice(long offset, long length) {
        if (shadow == null) shadow = preserve();
        return shadow.asSlice(offset, length);
    }

    /// Returns or creates a buffer SRV for {@code READ_ONLY_STORAGE_BUFFER} bindings without an explicit stride.
    MemorySegment readOnlySrv(long offsetBytes, long sizeBytes) {
        if ((bindFlags & 8) == 0) {
            throw new IllegalStateException("Buffer lacks STORAGE_READ or STORAGE usage");
        }
        if ((offsetBytes & 3L) != 0L || (sizeBytes & 3L) != 0L) {
            throw new IllegalArgumentException("Buffer SRV offset and size must be 4-byte aligned");
        }
        if (primaryStride > 0) {
            int stride = (offsetBytes % primaryStride == 0 && sizeBytes % primaryStride == 0) ? primaryStride : 4;
            return structuredSrv(stride, offsetBytes, sizeBytes);
        }
        long key = (offsetBytes << 32) | (sizeBytes & 0xFFFFFFFFL);
        if (readOnlySrvs == null) {
            readOnlySrvs = new HashMap<>();
        }
        @Nullable COM cached = readOnlySrvs.get(key);
        if (cached != null) {
            return cached.ptr();
        }
        int firstElement = Math.toIntExact(offsetBytes / 4L);
        int numElements = Math.toIntExact(sizeBytes / 4L);
        try (var arena = Arena.ofConfined()) {
            // D3D11_SHADER_RESOURCE_VIEW_DESC: Format R32_FLOAT (41), Dimension BUFFER (1), FirstElement, NumElements.
            var viewDesc = ints(arena, 41, 1, firstElement, numElements);
            cached = create(CreateShaderResourceView, device.ptr(), buffer.ptr(), viewDesc);
        }
        readOnlySrvs.put(key, cached);
        return cached.ptr();
    }

    /// Returns or creates a structured buffer SRV matching the shader-declared element {@code stride}.
    MemorySegment structuredSrv(int stride, long offsetBytes, long sizeBytes) {
        if ((bindFlags & 8) == 0) {
            throw new IllegalStateException("Buffer lacks STORAGE_READ or STORAGE usage");
        }
        validateStructuredRange(stride, offsetBytes, sizeBytes);
        MemorySegment target = resolveStructuredTarget(stride, false);
        var key = new ViewKey(stride, offsetBytes, sizeBytes);
        if (structuredSrvs == null) {
            structuredSrvs = new HashMap<>();
        }
        @Nullable COM cached = structuredSrvs.get(key);
        if (cached != null) {
            return cached.ptr();
        }
        int firstElement = Math.toIntExact(offsetBytes / stride);
        int numElements = Math.toIntExact(sizeBytes / stride);
        try (var arena = Arena.ofConfined()) {
            // DXGI_FORMAT_UNKNOWN (0), D3D11_SRV_DIMENSION_BUFFER (1), FirstElement, NumElements.
            var viewDesc = ints(arena, 0, 1, firstElement, numElements);
            cached = create(CreateShaderResourceView, device.ptr(), target, viewDesc);
        }
        structuredSrvs.put(key, cached);
        return cached.ptr();
    }

    /// Returns or creates a structured buffer UAV matching the shader-declared element {@code stride}.
    MemorySegment structuredUav(int stride, long offsetBytes, long sizeBytes) {
        if (!hasStorage) {
            throw new IllegalStateException("Buffer lacks STORAGE usage");
        }
        validateStructuredRange(stride, offsetBytes, sizeBytes);
        MemorySegment target = resolveStructuredTarget(stride, true);
        var key = new ViewKey(stride, offsetBytes, sizeBytes);
        if (structuredUavs == null) {
            structuredUavs = new HashMap<>();
        }
        @Nullable COM cached = structuredUavs.get(key);
        if (cached != null) {
            return cached.ptr();
        }
        int firstElement = Math.toIntExact(offsetBytes / stride);
        int numElements = Math.toIntExact(sizeBytes / stride);
        try (var arena = Arena.ofConfined()) {
            // DXGI_FORMAT_UNKNOWN (0), D3D11_UAV_DIMENSION_BUFFER (1), FirstElement, NumElements, Flags (0).
            var viewDesc = ints(arena, 0, 1, firstElement, numElements, 0);
            cached = create(CreateUnorderedAccessView, device.ptr(), target, viewDesc);
        }
        structuredUavs.put(key, cached);
        return cached.ptr();
    }

    /// Validates range bounds and alignment against a structured element stride.
    private void validateStructuredRange(int stride, long offsetBytes, long sizeBytes) {
        if (stride <= 0) {
            throw new IllegalArgumentException("Structured buffer stride must be positive: " + stride);
        }
        if (offsetBytes < 0 || sizeBytes < 0 || offsetBytes > byteSize() - sizeBytes) {
            throw new IllegalArgumentException(
                    "Structured buffer range [" + offsetBytes + ", " + (offsetBytes + sizeBytes)
                            + ") exceeds byteSize " + byteSize());
        }
        if (offsetBytes % stride != 0 || sizeBytes % stride != 0) {
            throw new IllegalArgumentException(
                    "Structured buffer range [" + offsetBytes + ", " + sizeBytes
                            + ") must be aligned to stride " + stride);
        }
    }

    /// Copies GPU bytes between two equal-size buffers, routing through a non-structured bridge when
    /// both buffers are structured with different {@code StructureByteStride} values (as required by D3D11).
    private void copyBuffer(MemorySegment dst, int dstStride, MemorySegment src, int srcStride) {
        if (dstStride == 0 || srcStride == 0 || dstStride == srcStride) {
            CopyResource.run(device.context(), dst, src);
            return;
        }
        if (rawBridge == null) {
            try (var arena = Arena.ofConfined()) {
                // DEFAULT non-structured buffer (MiscFlags=0, StructureByteStride=0) bridging mismatched strides.
                rawBridge = create(CreateBuffer, device.ptr(),
                        ints(arena, byteWidth, 0, 8, 0, 0, 0), NULL);
            }
        }
        CopyResource.run(device.context(), rawBridge.ptr(), src);
        CopyResource.run(device.context(), dst, rawBridge.ptr());
    }

    /// Returns the primary buffer when its stride matches, otherwise creates and synchronizes a mirror buffer.
    private MemorySegment resolveStructuredTarget(int stride, boolean forWrite) {
        if (stride == primaryStride) {
            MemorySegment primary = buffer.ptr();
            if (hasStorage && activeBuffer != primary) {
                copyBuffer(primary, primaryStride, activeBuffer, activeStride);
                activeBuffer = primary;
                activeStride = primaryStride;
            }
            if (forWrite) {
                activeBuffer = primary;
                activeStride = primaryStride;
            }
            return primary;
        }
        if (byteWidth % stride != 0) {
            throw new IllegalArgumentException(
                    "Buffer byteSize " + byteWidth + " is not a multiple of structured stride " + stride);
        }
        if (structuredMirrors == null) {
            structuredMirrors = new HashMap<>();
        }
        @Nullable StructuredMirror mirror = structuredMirrors.get(stride);
        if (mirror == null) {
            int mirrorBind = 8 | (hasStorage ? 0x80 : 0);
            COM created;
            try (var arena = Arena.ofConfined()) {
                created = create(CreateBuffer, device.ptr(),
                        ints(arena, byteWidth, 0, mirrorBind, 0, 0x40, stride), NULL);
            }
            mirror = new StructuredMirror(created);
            structuredMirrors.put(stride, mirror);
        }
        MemorySegment mirrorPtr = mirror.buffer.ptr();
        if (hasStorage) {
            if (activeBuffer != mirrorPtr) {
                copyBuffer(mirrorPtr, stride, activeBuffer, activeStride);
                activeBuffer = mirrorPtr;
                activeStride = stride;
            }
            if (forWrite) {
                activeBuffer = mirrorPtr;
                activeStride = stride;
            }
        } else if (mirror.syncedRevision != uploadRevision) {
            copyBuffer(mirrorPtr, stride, buffer.ptr(), primaryStride);
            mirror.syncedRevision = uploadRevision;
        }
        return mirrorPtr;
    }

    /// Retires the native buffer, all cached views, and any stride mirror buffers.
    @Override public void close() {
        if (structuredUavs != null) {
            structuredUavs.values().forEach(COM::close);
            structuredUavs.clear();
        }
        if (structuredSrvs != null) {
            structuredSrvs.values().forEach(COM::close);
            structuredSrvs.clear();
        }
        if (readOnlySrvs != null) {
            readOnlySrvs.values().forEach(COM::close);
            readOnlySrvs.clear();
        }
        if (structuredMirrors != null) {
            structuredMirrors.values().forEach(StructuredMirror::close);
            structuredMirrors.clear();
        }
        if (rawBridge != null) {
            rawBridge.close();
            rawBridge = null;
        }
        if (storage != null && storage.scope().isAlive()) storage.close();
        buffer.close();
        device.live.remove(this);
    }

    /// Padded device allocation.
    private final int byteWidth;
    /// Indicates a prior full upload when the first partial write arrives.
    private boolean written;
    /// Lifetime of partial update storage.
    private @org.jetbrains.annotations.Nullable Arena storage;

    /// Reads back once when switching from full discard writes to partial updates or reading GPU-written data.
    private MemorySegment preserve() {
        if (storage == null) storage = Arena.ofShared();
        var bytes = storage.allocate(byteSize());
        if (!written && !hasStorage) return bytes;
        try (var arena = Arena.ofConfined();
             var read = create(CreateBuffer, device.ptr(), ints(arena, byteWidth, 3, 0, 0x20000, 0, 0), NULL)) {
            CopyResource.run(device.context(), read.ptr(), activeBuffer);
            Map.check(device.context(), read.ptr(), 0, 1, 0, device.scratch);
            try {
                bytes.copyFrom(mapped(device.scratch, byteSize()));
            } finally {
                Unmap.run(device.context(), read.ptr(), 0);
            }
        }
        return bytes;
    }
}
