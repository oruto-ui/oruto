package org.glavo.oruto.media.system.internal.win32;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.media.system.internal.MediaAbi;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandles;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static java.lang.foreign.ValueLayout.*;

/// Process-lifetime COM vtable. Each object stays reachable until the engine releases its final reference.
@NotNullByDefault
@SuppressWarnings("restricted")
final class MfNotify {
    /// Event delivery enqueues work without waiting for the media worker.
    @NotNullByDefault
    interface Listener {
        /// Queues the native event and its pointer-sized parameter.
        void event(int event, long parameter);
    }

    /// Live COM identities including any still shutting down asynchronously.
    private static final ConcurrentHashMap<Long, MfNotify> LIVE = new ConcurrentHashMap<>();
    /// IUnknown identity.
    private static final MemorySegment UNKNOWN = MediaAbi.guid(Arena.global(), "00000000-0000-0000-c000-000000000046");
    /// IMFMediaEngineNotify identity.
    private static final MemorySegment NOTIFY = MediaAbi.guid(Arena.global(), "fee7c112-e776-42b5-9bbf-0048524e2bd5");
    /// Stable stubs independent of individual session lifetimes.
    private static final MemorySegment TABLE = table();
    /// Owning native pointer.
    final MemorySegment object = Arena.ofAuto().allocateFrom(ADDRESS, TABLE);
    /// Reference owned by the caller until CreateInstance returns.
    private final AtomicInteger refs = new AtomicInteger(1);
    /// Per-source recipient.
    private final Listener listener;

    /// Registers the object before publishing its address.
    MfNotify(Listener listener) {
        this.listener = listener;
        LIVE.put(object.address(), this);
    }

    /// Creates the four standard entries of IMFMediaEngineNotify.
    private static MemorySegment table() {
        var arena = Arena.global();
        var vtable = arena.allocate(ADDRESS, 4);
        var ref = FunctionDescriptor.of(JAVA_INT, ADDRESS);
        var query = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS);
        var notify = FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_LONG, JAVA_INT);
        var linker = Linker.nativeLinker();
        var lookup = MethodHandles.lookup();
        try {
            vtable.setAtIndex(ADDRESS, 0, linker.upcallStub(lookup.findStatic(MfNotify.class, "query",
                    query.toMethodType()), query, arena));
            vtable.setAtIndex(ADDRESS, 1, linker.upcallStub(lookup.findStatic(MfNotify.class, "add",
                    ref.toMethodType()), ref, arena));
            vtable.setAtIndex(ADDRESS, 2, linker.upcallStub(lookup.findStatic(MfNotify.class, "drop",
                    ref.toMethodType()), ref, arena));
            vtable.setAtIndex(ADDRESS, 3, linker.upcallStub(lookup.findStatic(MfNotify.class, "notify",
                    notify.toMethodType()), notify, arena));
            return vtable;
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    /// Supports only IUnknown and the notification interface.
    private static int query(MemorySegment self, MemorySegment id, MemorySegment result) {
        try {
            var iid = id.reinterpret(16);
            var out = result.reinterpret(8);
            if (iid.mismatch(UNKNOWN) != -1 && iid.mismatch(NOTIFY) != -1) {
                out.set(ADDRESS, 0, MemorySegment.NULL);
                return 0x80004002;
            }
            add(self);
            out.set(ADDRESS, 0, self);
            return 0;
        } catch (Throwable ignored) { return 0x80004005; }
    }

    /// Retains one native reference.
    private static int add(MemorySegment self) {
        try {
            return LIVE.get(self.address()).refs.incrementAndGet();
        } catch (Throwable ignored) { return 0; }
    }

    /// Retires the native identity on the last release.
    private static int drop(MemorySegment self) {
        try {
            return LIVE.get(self.address()).release();
        } catch (Throwable ignored) { return 0; }
    }

    /// Balances an owned reference.
    int release() {
        int count = refs.decrementAndGet();
        if (count == 0) LIVE.remove(object.address());
        return count;
    }

    /// Returns immediately without making any media or graphics calls.
    private static int notify(MemorySegment self, int event, long param, int detail) {
        try {
            LIVE.get(self.address()).listener.event(event, param);
            return 0;
        } catch (Throwable ignored) { return 0x80004005; }
    }
}
