package org.glavo.oruto.webview.system.internal;

import org.jetbrains.annotations.*;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandles;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.webview.system.internal.WebViewSystemMetadata.*;

/// Reference-counted COM callbacks. The native outstanding reference owns the callback storage.
@NotNullByDefault
@SuppressWarnings("restricted")
final class WebView2Com implements AutoCloseable {
    /// Stable callable addresses outlive asynchronous controller shutdown.
    private static final Map<Long, WebView2Com> LIVE = new ConcurrentHashMap<>();
    /// Shared vtables for the two Invoke signatures.
    private static final MemorySegment EVENT = table(false), COMPLETION = table(true);
    /// IUnknown identity.
    private static final MemorySegment UNKNOWN = guid("00000000-0000-0000-c000-000000000046");
    /// Callback memory is reclaimed after the last COM Release.
    final MemorySegment self = Arena.ofAuto().allocate(ADDRESS);
    /// Supported interface.
    private final MemorySegment iid;
    /// Includes the initial Java caller reference.
    private final AtomicInteger refs = new AtomicInteger(1);
    /// Handler body.
    private final BiConsumer<MemorySegment, MemorySegment> invoke;

    /// Allocates a callback with a single supported interface.
    WebView2Com(String id, boolean completion, BiConsumer<MemorySegment, MemorySegment> action) {
        iid = guid(id);
        invoke = action;
        self.set(ADDRESS, 0, completion ? COMPLETION : EVENT);
        LIVE.put(self.address(), this);
    }

    /// Encodes COM mixed-endian GUID fields.
    static MemorySegment guid(String text) {
        var id = UUID.fromString(text);
        var data = Arena.ofAuto().allocate(16, 8);
        long high = id.getMostSignificantBits();
        data.set(JAVA_INT, 0, (int)(high >>> 32));
        data.set(JAVA_SHORT, 4, (short)(high >>> 16));
        data.set(JAVA_SHORT, 6, (short)high);
        data.set(JAVA_LONG, 8, Long.reverseBytes(id.getLeastSignificantBits()));
        return data;
    }

    /// Fixed ABI shared by all callbacks of the same kind.
    private static MemorySegment table(boolean completion) {
        var a = Arena.global();
        var lookup = MethodHandles.lookup();
        var t = a.allocate(32, 8);
        t.set(ADDRESS, 0, stub("ippp", lookup, "query", a));
        t.set(ADDRESS, 8, stub("ip", lookup, "retain", a));
        t.set(ADDRESS, 16, stub("ip", lookup, "release", a));
        t.set(ADDRESS, 24, completion ? stub("ipip", lookup, "complete", a) : stub("ippp", lookup, "event", a));
        return t;
    }

    /// Only acknowledges IUnknown and the exact callback IID.
    private static int query(MemorySegment ptr, MemorySegment id, MemorySegment out) {
        try {
            var target = LIVE.get(ptr.address());
            var value = id.reinterpret(16);
            var dst = out.reinterpret(8);
            dst.set(ADDRESS, 0, NULL);
            if (value.mismatch(UNKNOWN) != -1 && value.mismatch(target.iid) != -1) return 0x80004002;
            target.refs.incrementAndGet();
            dst.set(ADDRESS, 0, ptr);
            return 0;
        } catch (Throwable ignored) { return 0x80004003; }
    }
    /// Acquires a native reference.
    private static int retain(MemorySegment ptr) {
        try { return LIVE.get(ptr.address()).refs.incrementAndGet(); }
        catch (Throwable ignored) { return 0; }
    }
    /// Retires the Java object on final release.
    private static int release(MemorySegment ptr) {
        try {
            var key = ptr.address();
            int count = LIVE.get(key).refs.decrementAndGet();
            if (count == 0) LIVE.remove(key);
            return count;
        } catch (Throwable ignored) { return 0; }
    }
    /// Preserves the signed HRESULT as the first argument.
    private static int complete(MemorySegment ptr, int status, MemorySegment result) {
        try { return event(ptr, MemorySegment.ofAddress(status), result); }
        catch (Throwable ignored) { return 0x80004005; }
    }
    /// No exceptions may escape a native callback.
    private static int event(MemorySegment ptr, MemorySegment sender, MemorySegment args) {
        try { LIVE.get(ptr.address()).invoke.accept(sender, args); return 0; }
        catch (Throwable failure) {
            System.getLogger("Oruto.WebView2").log(System.Logger.Level.WARNING, "Callback failed", failure);
            return 0x80004005;
        }
    }
    /// Releases the Java caller's reference.
    @Override public void close() { release(self); }
}
