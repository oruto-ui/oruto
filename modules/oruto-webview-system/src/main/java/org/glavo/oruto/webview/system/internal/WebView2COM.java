package org.glavo.oruto.webview.system.internal;

import org.glavo.oruto.win32.abi.Win32COM;
import org.glavo.oruto.win32.abi.Win32GUID;
import org.jetbrains.annotations.*;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandles;
import java.util.function.BiConsumer;
import static org.glavo.oruto.webview.system.internal.WebViewSystemMetadata.*;

/// Reference-counted COM callbacks backed by {@link Win32COM.COMCallbackHost}.
@NotNullByDefault
@SuppressWarnings("restricted")
final class WebView2COM implements AutoCloseable {
    /// Shared vtables for the two Invoke signatures.
    private static final MemorySegment EVENT = table(false), COMPLETION = table(true);
    /// Managed COM callback host keeping this instance reachable until native Release reaches zero.
    private final Win32COM.COMCallbackHost host;
    /// Callback object pointer passed to native APIs.
    final MemorySegment self;
    /// Handler body.
    private final BiConsumer<MemorySegment, MemorySegment> invoke;

    /// Allocates a callback with a single supported interface.
    WebView2COM(String id, boolean completion, BiConsumer<MemorySegment, MemorySegment> action) {
        this.invoke = action;
        this.host = new Win32COM.COMCallbackHost(completion ? COMPLETION : EVENT, Win32GUID.encode(id), this);
        this.self = this.host.object();
    }

    /// Encodes COM mixed-endian GUID fields via {@link Win32GUID}.
    static MemorySegment guid(String text) {
        return Win32GUID.encode(text);
    }

    /// Fixed ABI shared by all callbacks of the same kind.
    private static MemorySegment table(boolean completion) {
        var a = Arena.global();
        var lookup = MethodHandles.lookup();
        var t = a.allocate(32, 8);
        t.set(ValueLayout.ADDRESS, 0, stub("ippp", lookup, "query", a));
        t.set(ValueLayout.ADDRESS, 8, stub("ip", lookup, "retain", a));
        t.set(ValueLayout.ADDRESS, 16, stub("ip", lookup, "release", a));
        t.set(ValueLayout.ADDRESS, 24, completion ? stub("ipip", lookup, "complete", a) : stub("ippp", lookup, "event", a));
        return t;
    }

    /// Only acknowledges IUnknown and the exact callback IID.
    private static int query(MemorySegment ptr, MemorySegment id, MemorySegment out) {
        return Win32COM.COMCallbackHost.queryInterface(ptr, id, out, MemorySegment::reinterpret);
    }
    /// Acquires a native reference.
    private static int retain(MemorySegment ptr) {
        return Win32COM.COMCallbackHost.addRef(ptr);
    }
    /// Retires the Java object on final release.
    private static int release(MemorySegment ptr) {
        return Win32COM.COMCallbackHost.release(ptr);
    }
    /// Preserves the signed HRESULT as the first argument.
    private static int complete(MemorySegment ptr, int status, MemorySegment result) {
        try { return event(ptr, MemorySegment.ofAddress(status), result); }
        catch (Throwable ignored) { return Win32COM.E_FAIL; }
    }
    /// No exceptions may escape a native callback.
    private static int event(MemorySegment ptr, MemorySegment sender, MemorySegment args) {
        try {
            var entry = Win32COM.COMCallbackHost.find(ptr);
            if (entry != null) ((WebView2COM) entry.target()).invoke.accept(sender, args);
            return Win32COM.S_OK;
        } catch (Throwable failure) {
            System.getLogger("Oruto.WebView2").log(System.Logger.Level.WARNING, "Callback failed", failure);
            return Win32COM.E_FAIL;
        }
    }
    /// Releases the Java caller's reference.
    @Override public void close() { host.close(); }
}
