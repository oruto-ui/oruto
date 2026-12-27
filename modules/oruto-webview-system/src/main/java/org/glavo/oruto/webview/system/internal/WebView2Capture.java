package org.glavo.oruto.webview.system.internal;

import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.gpu.GpuTextureFormat;
import org.jetbrains.annotations.*;
import java.lang.foreign.*;
import java.util.List;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static org.glavo.oruto.webview.system.internal.WebView2Engine.*;
import static org.glavo.oruto.webview.system.internal.WebViewSystemMetadata.*;

/// Captures only the unparented WebView visual. No desktop, window or occluding pixels are sampled.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class WebView2Capture implements AutoCloseable {
    /// Windows Runtime activation and HSTRING functions.
    private static final SymbolLookup WINRT = library("combase.dll");
    /// Creates a dispatcher on a platform thread that does not have one.
    private static final MemorySegment CREATE_QUEUE = symbol(library("CoreMessaging.dll"), "CreateDispatcherQueueController");
    /// Direct3D device creation and WinRT interop.
    private static final SymbolLookup D3D = library("d3d11.dll");
    /// Graphics capture runtime classes.
    private static final String CAPTURE = "Windows.Graphics.Capture.";
    /// IGraphicsCaptureItemStatics with CreateFromVisual.
    private static final String ITEM = "a87ebea5-457c-5788-ab47-0cf1d3637e74";
    /// Direct3D surface access used by each arriving frame.
    private static final MemorySegment ACCESS = WebView2Com.guid("a9b3d012-3df2-4ee3-b8d1-8695f457d3c1");
    /// ID3D11Texture2D returned by the WinRT surface.
    private static final MemorySegment TEXTURE = WebView2Com.guid("6f15aaf2-d208-4e89-9ab4-489535d34f9c");
    /// IClosable implemented by capture frames and sessions.
    private static final MemorySegment CLOSABLE = WebView2Com.guid("30d5a829-7fa4-4026-83bb-d75bae4ea99e");
    /// DXGI_FORMAT_B8G8R8A8_UNORM.
    private static final int BGRA = 87;
    /// Dispatcher shared by simultaneously mounted browsers on one STA.
    private static final ThreadLocal<Dispatcher> DISPATCHER = ThreadLocal.withInitial(Dispatcher::new);
    /// Frame destination owned by the widget.
    private final ExternalSurfaceChannel channel;
    /// Native composition objects.
    private MemorySegment compositor = NULL, visual = NULL, item = NULL;
    /// Direct3D objects and WinRT wrapper.
    private MemorySegment device = NULL, context = NULL, wrapper = NULL, staging = NULL;
    /// Capture objects, released before their underlying device.
    private MemorySegment pool = NULL, session = NULL;
    /// FrameArrived revocation token.
    private long token;
    /// Whether the event token is valid.
    private boolean listening;
    /// Current physical texture size.
    private int width, height;
    /// Whether resources have been released.
    private boolean closed;

    /// Checks both capture support and the visual factory on this Windows version.
    public static boolean supported() {
        if ((int) call("ii", symbol(WINRT, "RoInitialize"), 0) < 0) return false;
        try {
            release(factory(CAPTURE + "GraphicsCaptureItem", ITEM));
            var statics = factory(CAPTURE + "GraphicsCaptureSession", "2224a540-5974-49aa-b232-0882536f4cb5");
            try { return number(statics, 6) != 0; }
            finally { release(statics); }
        } catch (IllegalStateException unsupported) {
            return false;
        } finally { call("v", symbol(WINRT, "RoUninitialize")); }
    }

    /// Activates a class or obtains one of its static interfaces.
    private static MemorySegment factory(String name, @Nullable String iid) {
        try (var a = Arena.ofConfined()) {
            var out = a.allocate(ADDRESS);
            check((int) call("ipip", symbol(WINRT, "WindowsCreateString"), a.allocateFrom(name, UTF_16LE),
                    name.length(), out));
            var hstring = out.get(ADDRESS, 0);
            try {
                if (iid == null) check((int) call("ipp", symbol(WINRT, "RoActivateInstance"), hstring, out));
                else check((int) call("ippp", symbol(WINRT, "RoGetActivationFactory"), hstring, WebView2Com.guid(iid), out));
                return out.get(ADDRESS, 0);
            } finally { call("ip", symbol(WINRT, "WindowsDeleteString"), hstring); }
        }
    }

    /// Borrows an existing queue or creates one on the Win32 message pump.
    @NotNullByDefault
    private static final class Dispatcher {
        /// Owned queue controller, absent for a host-managed dispatcher.
        private final MemorySegment controller;
        /// Number of active visuals sharing this dispatcher.
        private int users;

        /// Requires a running STA and a platform message pump.
        Dispatcher() {
            var statics = factory("Windows.System.DispatcherQueue", "a96d83d7-9371-4517-9245-d0824ac12c74");
            try (var a = Arena.ofConfined()) {
                var queue = get(statics, 6);
                if (queue.address() != 0) {
                    release(queue);
                    controller = NULL;
                } else {
                    var out = a.allocate(ADDRESS);
                    check((int) call("iqp", CREATE_QUEUE,
                            a.allocateFrom(JAVA_INT, 12, 2, 0), out));
                    controller = out.get(ADDRESS, 0);
                }
            } finally { release(statics); }
        }

        /// Leaves a dispatcher owned by the embedding application intact.
        void detach() {
            if (--users != 0) return;
            DISPATCHER.remove();
            if (controller.address() != 0) {
                try (var a = Arena.ofConfined()) {
                    var action = a.allocate(ADDRESS);
                    if (com("ipp", controller, 7, action) >= 0) release(action.get(ADDRESS, 0));
                } finally { release(controller); }
            }
        }
    }

    /// Creates the visual on the same STA as its composition controller.
    WebView2Capture(ExternalSurfaceChannel channel) {
        this.channel = channel;
        check((int) call("ii", symbol(WINRT, "RoInitialize"), 0));
        try {
            DISPATCHER.get().users++;
        } catch (RuntimeException | Error failure) {
            call("v", symbol(WINRT, "RoUninitialize"));
            throw failure;
        }
        try {
            var instance = factory("Windows.UI.Composition.Compositor", null);
            try { compositor = query(instance, "b403ca50-7f8c-4e83-985f-cc45060036d8"); }
            finally { release(instance); }
            var container = get(compositor, 9);
            try { visual = query(container, "117e202d-a859-4c89-873b-c2aa566788e3"); }
            finally { release(container); }
            createDevice();
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    /// Borrows the visual for RootVisualTarget.
    MemorySegment visual() { return visual; }

    /// Uses hardware where available and WARP on software-only desktops.
    private void createDevice() {
        try (var a = Arena.ofConfined()) {
            var out = a.allocate(ADDRESS);
            var immediate = a.allocate(ADDRESS);
            var create = symbol(D3D, "D3D11CreateDevice");
            int status = (int) call("ipipipiippp", create, NULL, 1, NULL, 32, NULL, 0, 7, out, NULL, immediate);
            if (status < 0) check((int) call("ipipipiippp", create, NULL, 5, NULL, 32, NULL, 0, 7, out, NULL, immediate));
            device = out.get(ADDRESS, 0);
            context = immediate.get(ADDRESS, 0);
            var dxgi = query(device, "54ec77fa-1377-44e6-8c32-88fd5f44c84c");
            try {
                check((int) call("ipp", symbol(D3D, "CreateDirect3D11DeviceFromDXGIDevice"), dxgi, out));
                wrapper = out.get(ADDRESS, 0);
            } finally { release(dxgi); }
        }
    }

    /// Packs a pair of 32-bit coordinates passed by value on Win64.
    static long pair(int x, int y) { return Integer.toUnsignedLong(x) | ((long) y << 32); }

    /// Resizes the visual and discards frames of the previous extent.
    void resize(int w, int h) {
        if (width == w && height == h) return;
        check(com("ipl", visual, 36, pair(Float.floatToRawIntBits(w), Float.floatToRawIntBits(h))));
        try (var a = Arena.ofConfined()) {
            var out = a.allocate(ADDRESS);
            var desc = a.allocateFrom(JAVA_INT, w, h, 1, 1, BGRA, 1, 0, 3, 0, 0x20000, 0);
            check(com("ipppp", device, 5, desc, NULL, out));
            release(staging);
            staging = out.get(ADDRESS, 0);
            width = w;
            height = h;
            if (pool.address() != 0) {
                check(com("ippiil", pool, 6, wrapper, BGRA, 2, pair(w, h)));
                return;
            }
            var items = factory(CAPTURE + "GraphicsCaptureItem", ITEM);
            try { check(com("ippp", items, 6, visual, out)); }
            finally { release(items); }
            item = out.get(ADDRESS, 0);
            var pools = factory(CAPTURE + "Direct3D11CaptureFramePool", "7784056a-67aa-4d53-ae54-1088d5a8ca21");
            try { check(com("ippiilp", pools, 6, wrapper, BGRA, 2, pair(w, h), out)); }
            finally { release(pools); }
            pool = out.get(ADDRESS, 0);
            try (var handler = new WebView2Com("51a947f7-79cf-5a3e-a3a5-1289cfa6dfe8", false, (sender, args) -> frame())) {
                var registration = a.allocate(JAVA_LONG);
                check(com("ippp", pool, 8, handler.self, registration));
                token = registration.get(JAVA_LONG, 0);
                listening = true;
            }
            check(com("ippp", pool, 10, item, out));
            session = out.get(ADDRESS, 0);
            check(com("ip", session, 6));
        }
    }

    /// Dequeues a single frame on the platform dispatcher and returns it to the pool.
    private void frame() {
        if (closed) return;
        var frame = get(pool, 7);
        if (frame.address() == 0) return;
        try (var a = Arena.ofConfined()) {
            var extent = a.allocate(JAVA_LONG);
            check(com("ipp", frame, 8, extent));
            if (extent.get(JAVA_LONG, 0) != pair(width, height)) return;
            var surface = get(frame, 6);
            try {
                var access = query(surface, ACCESS);
                try {
                    var out = a.allocate(ADDRESS);
                    check(com("ippp", access, 3, TEXTURE, out));
                    var texture = out.get(ADDRESS, 0);
                    try { copy(texture, a); }
                    finally { release(texture); }
                } finally { release(access); }
            } finally { release(surface); }
        } finally { dispose(frame); }
    }

    /// Copies padded BGRA rows before returning the staging texture to Direct3D.
    private void copy(MemorySegment texture, Arena arena) {
        var mapped = arena.allocate(16, 8);
        com("vppp", context, 47, staging, texture);
        check(com("ippiiip", context, 14, staging, 0, 1, 0, mapped));
        try {
            int pitch = mapped.get(JAVA_INT, 8);
            var pixels = mapped.get(ADDRESS, 0).reinterpret((long) pitch * height);
            channel.submitPixels(width, height, pitch, GpuTextureFormat.BGRA8_UNORM, true, pixels, List.of());
        } finally { com("vppi", context, 15, staging, 0); }
    }

    /// Closes an owned WinRT object before releasing its final reference.
    private static void dispose(MemorySegment obj) {
        if (obj.address() == 0) return;
        var closeable = query(obj, CLOSABLE);
        if (closeable.address() != 0) {
            com("ip", closeable, 6);
            release(closeable);
        }
        release(obj);
    }

    /// Stops delivery before releasing the controller's visual tree and device.
    @Override public void close() {
        if (closed) return;
        closed = true;
        if (listening) com("ipl", pool, 9, token);
        dispose(session);
        dispose(pool);
        release(item);
        release(staging);
        dispose(wrapper);
        release(context);
        release(device);
        release(visual);
        dispose(compositor);
        try { DISPATCHER.get().detach(); }
        finally { call("v", symbol(WINRT, "RoUninitialize")); }
    }
}
