package cloud.oruto.gpu.d3d11.internal;

import java.lang.foreign.*;
import java.util.Arrays;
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

    /// Creates an interface via a final output parameter.
    static Com create(Call call, Object... args) {
        try (var arena = Arena.ofConfined()) {
            var output = arena.allocate(ADDRESS);
            var all = Arrays.copyOf(args, args.length + 1);
            all[args.length] = output;
            call.check(all);
            return new Com(output.get(ADDRESS, 0));
        }
    }

    /// Packs a native array of borrowed pointers.
    static MemorySegment pointers(Arena arena, MemorySegment... items) {
        var data = arena.allocate(ADDRESS, items.length);
        for (int i = 0; i < items.length; i++) data.setAtIndex(ADDRESS, i, items[i]);
        return data;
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
