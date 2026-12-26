package org.glavo.oruto.gpu.gl.internal;

import org.glavo.oruto.spi.gpu.GpuBuffer;
import org.glavo.oruto.spi.gpu.GpuBufferDescriptor;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.gpu.gl.internal.GlBindings.*;

/// OpenGL vertex/instance buffer backed by `GL_ARRAY_BUFFER`.
@NotNullByDefault
final class GlBuffer implements GpuBuffer {
    /// Owning logical device.
    final GlDevice device;
    /// Allocation descriptor.
    private final GpuBufferDescriptor descriptor;
    /// OpenGL buffer object name.
    final int handle;
    /// Prevents further uploads and draws after disposal.
    boolean closed;

    /// Allocates an uninitialized GPU buffer object of the requested byte size.
    GlBuffer(GlDevice device, GpuBufferDescriptor descriptor) {
        this.device = device;
        this.descriptor = descriptor;
        int id = device.genBuffer();
        this.handle = id;
        try {
            var gl = device.gl;
            gl.bindBuffer(GL_ARRAY_BUFFER, id);
            gl.bufferData(GL_ARRAY_BUFFER, descriptor.byteSize(), MemorySegment.NULL,
                    descriptor.hostWritable() ? GL_STREAM_DRAW : GL_DYNAMIC_DRAW);
            device.invalidateVertexBuffer();
            device.live.add(this);
        } catch (RuntimeException | Error failure) {
            device.deleteBuffer(id);
            throw failure;
        }
    }

    /// Capacity in bytes.
    @Override public long byteSize() { return descriptor.byteSize(); }

    /// Usage bitmask.
    @Override public int usageMask() { return descriptor.usageMask(); }

    /// Replaces the specified byte range, staging through native memory when the source is heap-backed.
    @Override public void upload(MemorySegment source, long srcOffset, long dstOffset, long length) {
        device.ensureOpen();
        if (closed || !descriptor.hostWritable()) {
            throw new IllegalStateException("Buffer is not writable");
        }
        if (srcOffset < 0 || dstOffset < 0 || length < 0
                || srcOffset + length > source.byteSize() || dstOffset + length > descriptor.byteSize()) {
            throw new IllegalArgumentException("Buffer upload out of bounds");
        }
        if (length == 0) return;
        device.ensureCurrent();
        var gl = device.gl;
        gl.bindBuffer(GL_ARRAY_BUFFER, handle);
        if (source.isNative()) {
            gl.bufferSubData(GL_ARRAY_BUFFER, dstOffset, length, source.asSlice(srcOffset, length));
        } else {
            var staging = device.staging(length);
            MemorySegment.copy(source, srcOffset, staging, 0, length);
            gl.bufferSubData(GL_ARRAY_BUFFER, dstOffset, length, staging.asSlice(0, length));
        }
        device.invalidateVertexBuffer();
    }

    /// Releases the OpenGL buffer handle.
    @Override public void close() {
        if (closed) return;
        closed = true;
        device.live.remove(this);
        if (device.boundVertexBuffer == handle) device.invalidateVertexBuffer();
        if (!device.isClosed()) {
            device.ensureCurrent();
            device.deleteBuffer(handle);
        }
    }
}
