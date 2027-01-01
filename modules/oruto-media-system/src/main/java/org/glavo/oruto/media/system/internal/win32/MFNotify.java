package org.glavo.oruto.media.system.internal.win32;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.media.system.internal.MediaABI;
import org.glavo.oruto.win32.abi.Win32COM;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandles;

import static java.lang.foreign.ValueLayout.*;

/// Process-lifetime COM vtable backed by {@link Win32COM.COMCallbackHost}.
/// Each object stays reachable until the engine releases its final reference.
@NotNullByDefault
@SuppressWarnings("restricted")
final class MFNotify {
    /// Event delivery enqueues work without waiting for the media worker.
    @NotNullByDefault
    interface Listener {
        /// Queues the native event and its pointer-sized parameter.
        void event(int event, long parameter);
    }

    /// IMFMediaEngineNotify identity.
    private static final MemorySegment NOTIFY = MediaABI.guid(Arena.global(), "fee7c112-e776-42b5-9bbf-0048524e2bd5");
    /// Stable stubs independent of individual session lifetimes.
    private static final MemorySegment TABLE = table();
    /// Managed COM callback host keeping this instance alive until refcount hits zero.
    private final Win32COM.COMCallbackHost host;
    /// Owning native pointer.
    final MemorySegment object;
    /// Per-source recipient.
    private final Listener listener;

    /// Registers the object before publishing its address.
    MFNotify(Listener listener) {
        this.listener = listener;
        this.host = new Win32COM.COMCallbackHost(TABLE, NOTIFY, this);
        this.object = this.host.object();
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
            vtable.setAtIndex(ADDRESS, 0, linker.upcallStub(lookup.findStatic(MFNotify.class, "query",
                    query.toMethodType()), query, arena));
            vtable.setAtIndex(ADDRESS, 1, linker.upcallStub(lookup.findStatic(MFNotify.class, "add",
                    ref.toMethodType()), ref, arena));
            vtable.setAtIndex(ADDRESS, 2, linker.upcallStub(lookup.findStatic(MFNotify.class, "drop",
                    ref.toMethodType()), ref, arena));
            vtable.setAtIndex(ADDRESS, 3, linker.upcallStub(lookup.findStatic(MFNotify.class, "notify",
                    notify.toMethodType()), notify, arena));
            return vtable;
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    /// Supports only IUnknown and the notification interface.
    private static int query(MemorySegment self, MemorySegment id, MemorySegment result) {
        return Win32COM.COMCallbackHost.queryInterface(self, id, result, MemorySegment::reinterpret);
    }

    /// Retains one native reference.
    private static int add(MemorySegment self) {
        return Win32COM.COMCallbackHost.addRef(self);
    }

    /// Retires the native identity on the last release.
    private static int drop(MemorySegment self) {
        return Win32COM.COMCallbackHost.release(self);
    }

    /// Balances an owned reference.
    int release() {
        return host.release();
    }

    /// Returns immediately without making any media or graphics calls.
    private static int notify(MemorySegment self, int event, long param, int detail) {
        try {
            var entry = Win32COM.COMCallbackHost.find(self);
            if (entry != null) ((MFNotify) entry.target()).listener.event(event, param);
            return Win32COM.S_OK;
        } catch (Throwable ignored) { return Win32COM.E_FAIL; }
    }
}
