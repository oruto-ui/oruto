package cloud.oruto.gpu.d3d11.internal;

import java.lang.foreign.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNullByDefault;
import static java.lang.foreign.ValueLayout.*;

/// A single owned COM reference. Destruction is idempotent.
@SuppressWarnings("exports")
@NotNullByDefault
final class Com implements AutoCloseable {
    /// Borrowed until close.
    private final MemorySegment pointer;
    /// Prevents duplicate Release calls.
    private final AtomicBoolean closed = new AtomicBoolean();

    /// Takes ownership of a returned reference.
    Com(MemorySegment pointer) {
        if (pointer.address() == 0) throw new IllegalStateException("Missing COM object");
        this.pointer = pointer;
    }

    /// Checks lifetime before every native operation.
    MemorySegment ptr() {
        if (closed.get()) throw new IllegalStateException("Closed COM object");
        return pointer;
    }

    /// Releases this reference once.
    @Override public void close() {
        if (closed.compareAndSet(false, true)) Call.Release.result(pointer);
    }

    /// Takes ownership of a returned interface.
    static Com create(Call call, MemorySegment a0) {
        try (var arena = Arena.ofConfined()) {
            var output = arena.allocate(ADDRESS);
            call.check(a0, output);
            return new Com(output.get(ADDRESS, 0));
        }
    }

    /// Takes ownership of a returned interface.
    static Com create(Call call, MemorySegment a0, MemorySegment a1) {
        try (var arena = Arena.ofConfined()) {
            var output = arena.allocate(ADDRESS);
            call.check(a0, a1, output);
            return new Com(output.get(ADDRESS, 0));
        }
    }

    /// Takes ownership of a returned interface.
    static Com create(Call call, MemorySegment a0, MemorySegment a1, MemorySegment a2) {
        try (var arena = Arena.ofConfined()) {
            var output = arena.allocate(ADDRESS);
            call.check(a0, a1, a2, output);
            return new Com(output.get(ADDRESS, 0));
        }
    }

    /// Takes ownership of a returned interface.
    static Com create(Call call, MemorySegment a0, MemorySegment a1, MemorySegment a2, MemorySegment a3, MemorySegment a4, MemorySegment a5) {
        try (var arena = Arena.ofConfined()) {
            var output = arena.allocate(ADDRESS);
            call.check(a0, a1, a2, a3, a4, a5, output);
            return new Com(output.get(ADDRESS, 0));
        }
    }

    /// Takes ownership of a returned interface.
    static Com create(Call call, MemorySegment a0, MemorySegment a1, int a2, MemorySegment a3, long a4) {
        try (var arena = Arena.ofConfined()) {
            var output = arena.allocate(ADDRESS);
            call.check(a0, a1, a2, a3, a4, output);
            return new Com(output.get(ADDRESS, 0));
        }
    }

    /// Takes ownership of a returned interface.
    static Com create(Call call, MemorySegment a0, MemorySegment a1, long a2, MemorySegment a3) {
        try (var arena = Arena.ofConfined()) {
            var output = arena.allocate(ADDRESS);
            call.check(a0, a1, a2, a3, output);
            return new Com(output.get(ADDRESS, 0));
        }
    }

    /// Takes ownership of a returned interface.
    static Com create(Call call, MemorySegment a0, int a1, MemorySegment a2) {
        try (var arena = Arena.ofConfined()) {
            var output = arena.allocate(ADDRESS);
            call.check(a0, a1, a2, output);
            return new Com(output.get(ADDRESS, 0));
        }
    }

    /// Packs consecutive Win32 UINT fields.
    static MemorySegment ints(Arena arena, int... fields) {
        return arena.allocateFrom(JAVA_INT, fields);
    }

    /// Maps a bounded driver-owned row range.
    @SuppressWarnings("restricted")
    static MemorySegment mapped(MemorySegment mapping, long size) {
        return mapping.get(ADDRESS, 0).reinterpret(size);
    }
}
