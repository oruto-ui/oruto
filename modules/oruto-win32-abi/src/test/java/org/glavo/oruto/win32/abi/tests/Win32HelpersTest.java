package org.glavo.oruto.win32.abi.tests;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.UUID;
import org.glavo.oruto.win32.abi.Win32COM;
import org.glavo.oruto.win32.abi.Win32Downcalls;
import org.glavo.oruto.win32.abi.Win32GUID;
import org.glavo.oruto.win32.abi.Win32Libraries;
import org.junit.jupiter.api.Test;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link Win32GUID}, {@link Win32COM.COMCallbackHost}, {@link Win32Libraries}, and {@link Win32Downcalls}.
final class Win32HelpersTest {
    @Test void guidMixedEndianRoundTripAndFieldConsistency() {
        var sample = UUID.fromString("fee7c112-e776-42b5-9bbf-0048524e2bd5");
        try (var arena = Arena.ofConfined()) {
            var encoded = Win32GUID.encode(arena, sample);
            assertEquals(sample, Win32GUID.decode(encoded));
            assertEquals((int) 0xFEE7C112L, encoded.get(JAVA_INT, 0L));

            var byFields = Win32GUID.encode(arena, 0xFEE7C112, 0xE776, 0x42B5,
                    0x9B, 0xBF, 0x00, 0x48, 0x52, 0x4E, 0x2B, 0xD5);
            assertTrue(Win32GUID.matches(encoded, byFields));

            var bytes = Win32GUID.encodeBytes(0xFEE7C112, 0xE776, 0x42B5,
                    0x9B, 0xBF, 0x00, 0x48, 0x52, 0x4E, 0x2B, 0xD5);
            assertTrue(Win32GUID.matches(encoded, MemorySegment.ofArray(bytes)));
            assertFalse(Win32GUID.matches(encoded, Win32GUID.IID_IUNKNOWN));
        }
    }

    @Test void comCallbackHostRefCountAndQueryInterfaceLifecycle() {
        int baseline = Win32COM.COMCallbackHost.liveCount();
        try (var arena = Arena.ofConfined()) {
            var iid = Win32GUID.encode(arena, "c60381b8-83a4-41f8-a3d0-de05076849a9");
            var vtable = arena.allocate(ADDRESS, 4);
            var out = arena.allocate(ADDRESS);
            var host = new Win32COM.COMCallbackHost(vtable, iid, "payload");
            assertEquals(baseline + 1, Win32COM.COMCallbackHost.liveCount());
            assertEquals(1, host.refCount());
            assertSame(host, Win32COM.COMCallbackHost.find(host.object()));

            // Unknown IID returns E_NOINTERFACE and writes NULL without bumping refcount.
            var bogus = Win32GUID.encode(arena, "11111111-2222-3333-4444-555555555555");
            assertEquals(Win32COM.E_NOINTERFACE,
                    Win32COM.COMCallbackHost.queryInterface(host.object(), bogus, out, (s, n) -> s));
            assertEquals(0L, out.get(ADDRESS, 0L).address());
            assertEquals(1, host.refCount());

            // Supported IID and IUnknown increment refcount.
            assertEquals(Win32COM.S_OK,
                    Win32COM.COMCallbackHost.queryInterface(host.object(), iid, out, (s, n) -> s));
            assertEquals(host.object().address(), out.get(ADDRESS, 0L).address());
            assertEquals(2, host.refCount());

            assertEquals(Win32COM.S_OK,
                    Win32COM.COMCallbackHost.queryInterface(host.object(), Win32COM.IID_IUNKNOWN, out, (s, n) -> s));
            assertEquals(3, host.refCount());

            assertEquals(2, Win32COM.COMCallbackHost.release(host.object()));
            assertEquals(1, Win32COM.COMCallbackHost.release(host.object()));
            assertEquals(0, Win32COM.COMCallbackHost.release(host.object()));
            assertNull(Win32COM.COMCallbackHost.find(host.object()));
            assertEquals(baseline, Win32COM.COMCallbackHost.liveCount());
        }
    }

    @Test void comCallbackHostCloseIsIdempotent() {
        int baseline = Win32COM.COMCallbackHost.liveCount();
        try (var arena = java.lang.foreign.Arena.ofConfined()) {
            var iid = Win32GUID.encode(arena, "01234567-89ab-cdef-0123-456789abcdef");
            var vtable = arena.allocate(ADDRESS, 4);
            var host = new Win32COM.COMCallbackHost(vtable, iid, "target");
            assertEquals(1, host.refCount());
            host.addRef();
            assertEquals(2, host.refCount());
            host.close();
            host.close();
            assertEquals(1, host.refCount(), "Repeated close() must decrement the creator refcount only once");
            assertSame(host, Win32COM.COMCallbackHost.find(host.object()));
            assertEquals(0, host.release());
            assertEquals(baseline, Win32COM.COMCallbackHost.liveCount());
        }
    }

    @Test void system32DllPathAndDowncallDescriptor() {
        var path = Win32Libraries.system32Dll("d3d11.dll");
        assertTrue(path.toString().endsWith("d3d11.dll"));
        assertTrue(path.toString().contains("System32"));

        var desc = Win32Downcalls.descriptor("ippp");
        assertEquals(3, desc.argumentLayouts().size());
        assertTrue(desc.returnLayout().isPresent());
        assertTrue(Win32Downcalls.descriptor("vpp").returnLayout().isEmpty());
        var cache = new Win32Downcalls(d -> java.lang.invoke.MethodHandles.empty(d.toMethodType()));
        assertSame(cache.handle("ipp"), cache.handle("IPP"));
    }
}
