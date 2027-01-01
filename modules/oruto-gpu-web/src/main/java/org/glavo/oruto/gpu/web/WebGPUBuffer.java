package org.glavo.oruto.gpu.web;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Remote allocation with byte-range updates.
@NotNullByDefault
final class WebGPUBuffer implements GPUBuffer {
    /// Owner generation.
    final WebGPUDevice device;
    /// Browser handle.
    final int id;
    /// Immutable capacity and usage.
    private final GPUBufferDescriptor descriptor;
    /// Last submitted bytes for common dynamic UI buffers. Larger uploads bypass the mirror.
    private @Nullable MemorySegment shadow;
    /// Rejects use after destruction.
    boolean closed;

    /// Emits creation ahead of the first update.
    WebGPUBuffer(WebGPUDevice device, int id, GPUBufferDescriptor descriptor) {
        this.device = device;
        this.id = id;
        this.descriptor = descriptor;
        int size = Math.toIntExact(byteSize());
        device.commands.op(1).word(id).word(size).word(usageMask());
    }

    /// Logical byte capacity.
    @Override public long byteSize() { return descriptor.byteSize(); }
    /// Intended uses.
    @Override public int usageMask() { return descriptor.usageMask(); }

    /// Writes only the requested interval.
    @Override public void upload(MemorySegment source, long from, long to, long length) {
        device.check();
        if (closed || !descriptor.hostWritable()) throw new IllegalStateException("Buffer is not host writable");
        Objects.checkFromIndexSize(from, length, source.byteSize());
        Objects.checkFromIndexSize(to, length, byteSize());
        if (length == 0) return;
        if (!device.transport.incrementalUploads() || byteSize() > 16 * 1024 * 1024) {
            send(source, from, to, length);
            return;
        }
        if (shadow == null) {
            shadow = MemorySegment.ofArray(new byte[(int) byteSize()]);
            send(source, from, to, length);
        } else {
            // Locate changed blocks in bulk and combine adjacent runs into one queue write.
            long cursor = 0;
            while (cursor < length) {
                long skip = MemorySegment.mismatch(source, from + cursor, from + length, shadow, to + cursor, to + length);
                if (skip < 0) break;
                long begin = cursor + (skip & ~63L);
                cursor = Math.min(length, begin + 256);
                while (cursor < length) {
                    long end = Math.min(length, cursor + 256);
                    if (MemorySegment.mismatch(source, from + cursor, from + end, shadow, to + cursor, to + end) < 0) break;
                    cursor = end;
                }
                send(source, from + begin, to + begin, cursor - begin);
            }
        }
    }

    /// Commits the same range to the wire and the optional local mirror.
    private void send(MemorySegment source, long from, long to, long length) {
        device.commands.op(2).word(id).word((int) to).word((int) length).bytes(source, from, (int) length);
        if (shadow != null) MemorySegment.copy(source, from, shadow, to, length);
    }

    /// Retires this handle once.
    @Override public void close() {
        if (!closed && !device.isLost()) device.commands.op(3).word(id);
        shadow = null;
        closed = true;
    }
}
