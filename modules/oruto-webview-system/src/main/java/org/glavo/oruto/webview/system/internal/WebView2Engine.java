package org.glavo.oruto.webview.system.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.nativeview.*;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.webview.*;
import org.glavo.oruto.webview.spi.*;
import java.lang.foreign.*;
import java.net.URI;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.webview.system.internal.WebViewSystemMetadata.*;

import java.io.IOException;
import java.nio.file.*;
import java.util.function.Consumer;
import static java.nio.charset.StandardCharsets.UTF_16LE;

/// STA-bound WebView2 controller with asynchronous creation and ordered startup commands.
@NotNullByDefault
@SuppressWarnings("restricted")
public abstract class WebView2Engine implements WebViewEngine {
    /// Windowed controller hosted by a platform child slot.
    @NotNullByDefault
    public static final class Native extends WebView2Engine implements NativeHostWebViewEngine {
        /// Defers startup until the slot is available.
        public Native(WebViewConfig config, WebViewHostCallbacks host) { super(config, host); }

        /// Opens the browser in the native slot.
        @Override public void attach(NativeViewHandle value) { attachSlot(value); }

        /// Detaches before the child window is destroyed.
        @Override public void detach() { close(); }
    }

    /// Application settings.
    private final WebViewConfig config;
    /// UI callback destination.
    final WebViewHostCallbacks host;
    /// Commands waiting for the document-start script.
    private final Deque<Runnable> commands = new ArrayDeque<>();
    /// Unfinished JavaScript results.
    private final Set<CompletableFuture<String>> scripts = new HashSet<>();
    /// Event revocation in reverse registration order.
    private final Deque<Runnable> revoke = new ArrayDeque<>();
    /// COM objects owned by this engine.
    private MemorySegment environment = NULL, controller = NULL, web = NULL;
    /// Child slot.
    private @Nullable NativeViewHandle slot;
    /// Initialization and release flags.
    private boolean initialized, ready, closed;
    /// Latest requested controller client width and height in physical pixels.
    private int physicalWidth, physicalHeight;
    /// Latest requested controller visibility derived from placement and modal occlusion.
    private boolean visible = true;
    /// Whether an explicit placement or resize has been received.
    private boolean hasPlacement;
    /// Last controller bounds committed via put_Bounds, or -1 if unset.
    private int appliedWidth = -1, appliedHeight = -1;
    /// Whether put_IsVisible has been committed to the live controller.
    private boolean visibilityApplied;
    /// Last visibility state committed via put_IsVisible.
    private boolean appliedVisible;
    /// Owned profile only.
    private @Nullable Path temporary;
    /// Per-engine virtual origins for local resources, never backed by a socket.
    private final Map<String, String> origins = new HashMap<>();
    /// Precompiled head tag matcher.
    private static final Pattern HEAD_TAG = Pattern.compile("(?is)<head\\b[^>]*>");
    /// Precompiled doctype tag matcher.
    private static final Pattern DOCTYPE_TAG = Pattern.compile("(?is)<!doctype\\b[^>]*>");
    /// Retain one module reference per loaded runtime version.
    private static final Map<Path, SymbolLookup> RUNTIMES = new ConcurrentHashMap<>();
    /// Memory streams for intercepted responses.
    private static final MemorySegment CREATE_STREAM = symbol(library("shlwapi.dll"), "SHCreateMemStream");
    /// System COM entry points.
    private static final SymbolLookup OLE = library("ole32.dll");

    /// Defers native startup until an HWND exists.
    WebView2Engine(WebViewConfig config, WebViewHostCallbacks host) {
        this.config = config;
        this.host = host;
    }

    /// Uses an absolute system library path.
    static SymbolLookup library(String name) {
        return SymbolLookup.libraryLookup(org.glavo.oruto.win32.abi.Win32Libraries.system32Dll(name), Arena.global());
    }
    /// Calls a fixed COM method on a borrowed interface.
    static int com(String code, MemorySegment obj, int index, Object... args) {
        if (obj.address() == 0) throw new IllegalStateException("Missing COM interface");
        var table = obj.reinterpret(8).get(ADDRESS, 0).reinterpret((index + 1L) * 8);
        var params = new Object[args.length + 1];
        params[0] = obj;
        System.arraycopy(args, 0, params, 1, args.length);
        @Nullable var result = call(code, table.getAtIndex(ADDRESS, index), params);
        return result == null ? 0 : (int) result;
    }
    /// Rejects failed HRESULTs.
    static void check(int result) {
        if (result < 0) throw new IllegalStateException("WebView2 HRESULT 0x" + Integer.toHexString(result));
    }
    /// Releases an owned interface.
    static void release(MemorySegment obj) { if (obj.address() != 0) com("ip", obj, 2); }
    /// Retrieves an interface or CoTaskMem string.
    static MemorySegment get(MemorySegment obj, int index) {
        try (var a = Arena.ofConfined()) {
            var out = a.allocate(ADDRESS);
            check(com("ipp", obj, index, out));
            return out.get(ADDRESS, 0);
        }
    }
    /// Reads a COM integer property.
    static int number(MemorySegment obj, int index) {
        try (var a = Arena.ofConfined()) {
            var out = a.allocate(JAVA_INT);
            check(com("ipp", obj, index, out));
            return out.get(JAVA_INT, 0);
        }
    }
    /// Decodes a borrowed UTF-16 pointer.
    private static String wide(MemorySegment data) {
        return data.address() == 0 ? "" : data.reinterpret(Integer.MAX_VALUE).getString(0, UTF_16LE);
    }
    /// Reads a string property and releases its allocation.
    private static String string(MemorySegment obj, int index) {
        var data = get(obj, index);
        try { return wide(data); }
        finally { call("vp", symbol(OLE, "CoTaskMemFree"), data); }
    }
    /// Queries a versioned interface.
    static MemorySegment query(MemorySegment obj, String iid) {
        return query(obj, WebView2COM.guid(iid));
    }

    /// Queries a frequently used interface with a pre-encoded identifier.
    static MemorySegment query(MemorySegment obj, MemorySegment iid) {
        try (var a = Arena.ofConfined()) {
            var out = a.allocate(ADDRESS);
            return com("ippp", obj, 0, iid, out) < 0 ? NULL : out.get(ADDRESS, 0);
        }
    }
    /// Executes a creation step or terminates pending work on failure.
    private WebView2COM step(String iid, Consumer<MemorySegment> action) {
        return new WebView2COM(iid, true, (status, result) -> {
            if (closed) return;
            try {
                check((int)status.address());
                action.accept(result);
            } catch (RuntimeException | Error failure) {
                fail(failure);
                close();
                throw failure;
            }
        });
    }

    /// Opens the installed runtime, keeping its module loaded for outstanding COM callbacks.
    final void attachSlot(NativeViewHandle value) {
        if (slot != null || closed) throw new IllegalStateException("Already attached");
        var handle = Objects.requireNonNull(value.queryCapability(NativeHandleCapability.class));
        if (handle.nativeSurfaceKind() != NativeSurfaceKind.WIN32_HWND) throw new IllegalArgumentException("Expected HWND");
        slot = value;
        value.setPlacementListener(this::updatePlacement);
        open(handle.nativeHandle());
    }

    /// Opens an environment against the HWND that owns browser input.
    final void open(long hwnd) {
        if (initialized || closed) throw new IllegalStateException("Already attached");
        if (hwnd == 0) throw new IllegalArgumentException("Missing owner HWND");
        try (var a = Arena.ofConfined()) {
            int hr = (int)call("ipi", symbol(OLE, "CoInitializeEx"), NULL, 2);
            // RPC_E_CHANGED_MODE (0x80010106) means this thread already uses a different COM apartment.
            if (hr != 0x80010106) {
                check(hr);
                initialized = true;
            }
            var path = Objects.requireNonNull(WebView2Locator.locateRuntime());
            var lib = RUNTIMES.computeIfAbsent(path, dll -> SymbolLookup.libraryLookup(dll, Arena.global()));
            Path profile = config.userDataDir() == null || config.incognito()
                    ? (temporary = Files.createTempDirectory("oruto-webview2-")) : config.userDataDir();
            var dir = a.allocateFrom(profile.toAbsolutePath().toString(), UTF_16LE);
            try (var handler = step("4e8a3389-c9d8-4bd2-b6b5-124fee6cc14d",
                    env -> createController(env, MemorySegment.ofAddress(hwnd)))) {
                if (path.endsWith("WebView2Loader.dll"))
                    check((int)call("ipppp", symbol(lib, "CreateCoreWebView2EnvironmentWithOptions"),
                            NULL, dir, NULL, handler.self));
                else check((int)call("ibippp", symbol(lib, "CreateWebViewEnvironmentWithOptionsInternal"),
                        (byte)1, 0, dir, NULL, handler.self));
            }
        } catch (IOException e) { close(); throw new IllegalStateException(e); }
        catch (RuntimeException | Error e) { close(); throw e; }
    }

    /// Creates the appropriate windowed or composition controller.
    private void createController(MemorySegment env, MemorySegment child) {
        com("ip", env, 1);
        environment = env;
        boolean offscreen = this instanceof WebView2Offscreen;
        var factory = offscreen ? query(env, "80a22ae3-be7c-4ce2-afe1-5a50056cdeeb") : env;
        String iid = offscreen ? "02fab84b-1428-4fb7-ad45-1b2e64736184" : "6c4819f3-c9b7-4260-8127-c9f5bde7f68c";
        try (var handler = new WebView2COM(iid, true, (status, result) -> {
            if (closed && (int) status.address() < 0) return;
            try {
                check((int) status.address());
                var base = offscreen ? query(result, "4d00c0d1-9434-4eb6-8078-8697a560334f") : result;
                try {
                    if (closed) {
                        com("ip", base, 24);
                        return;
                    }
                    if (this instanceof WebView2Offscreen osr) osr.bind(result);
                    configure(base);
                } finally { if (offscreen) release(base); }
            } catch (RuntimeException | Error failure) {
                fail(failure);
                close();
                throw failure;
            }
        })) {
            check(com("ippp", factory, offscreen ? 9 : 3, child, handler.self));
        } finally { if (offscreen) release(factory); }
    }
    /// Registers an event and retains its token until teardown.
    final void listen(MemorySegment obj, int index, String iid, Consumer<MemorySegment> action) {
        try (var a = Arena.ofConfined(); var handler = new WebView2COM(iid, false, (sender, args) -> {
            if (!closed) action.accept(args);
        })) {
            var token = a.allocate(JAVA_LONG);
            check(com("ippp", obj, index, handler.self, token));
            long id = token.get(JAVA_LONG, 0);
            revoke.push(() -> com("ipl", obj, index + 1, id));
        }
    }
    /// Configures the original ICoreWebView2 vtable before the first navigation.
    private void configure(MemorySegment value) {
        com("ip", value, 1);
        controller = value;
        web = get(value, 25);
        var settings = get(web, 3);
        try (var a = Arena.ofConfined()) {
            check(com("ipi", settings, 12, config.devToolsEnabled() ? 1 : 0));
            if (config.userAgent() != null) {
                var extra = query(settings, "ee9a0f68-f46c-4e32-ac23-ef8cac224d2a");
                try {
                    if (extra.address() != 0) check(com("ipp", extra, 22, a.allocateFrom(config.userAgent(), UTF_16LE)));
                } finally { release(extra); }
            }
            if (config.transparentBackground()) {
                var extra = query(value, "c979903e-d4ca-4228-92eb-47ee3fa96eab");
                try { if (extra.address() != 0) check(com("ipi", extra, 27, 0)); }
                finally { release(extra); }
            }
            check(com("ippi", web, 57, a.allocateFrom("*", UTF_16LE), 0));
        } finally { release(settings); }
        listen(value, 19, "b29c7e28-fa79-41a8-8e44-65811c76dcb2", this::accelerator);
        listen(web, 7, "9adbe429-f36d-432b-9ddc-f8881fbd76e3", args -> state(true));
        listen(web, 15, "d33a35bf-1c49-4f98-93ab-006e0533fe1c", args -> state(false));
        listen(web, 46, "f5f2b923-953e-4042-9f95-f3a118e1afd4", args -> state(loading));
        listen(web, 34, "57213f19-00e6-49fa-8e07-898ea01ecbd2", args -> {
            var msg = WebViewBridgeScripts.decodeMessage(string(args, 5));
            host.onMessageFromJS(msg.channel(), msg.payload());
        });
        listen(web, 44, "d4c185fe-c81c-4989-97af-2d3fa7ab5651", args -> {
            check(com("ipi", args, 6, 1));
            host.onPopupRequested(URI.create(logicalURL(string(args, 3))));
        });
        listen(web, 55, "ab00b74c-15f1-4646-80e8-e76341d25d71", this::resource);
        syncController(true);
        try (var a = Arena.ofConfined(); var handler = step("b99369f3-9b11-47b5-bc6f-8e7895fcea17", ignored -> {
            ready = true;
            syncController(true);
            while (!commands.isEmpty()) commands.remove().run();
        })) {
            check(com("ippp", web, 27, a.allocateFrom(WebViewBridgeScripts.WEBVIEW2_SHIM, UTF_16LE), handler.self));
        }
    }

    /// Tracks navigation independently of title changes.
    private boolean loading;
    /// Reports current browser history state.
    private void state(boolean busy) {
        loading = busy;
        host.onStateChanged(new WebViewState(logicalURL(string(web, 4)), string(web, 48), busy, busy ? 0 : 1,
                number(web, 38) != 0, number(web, 39) != 0));
    }
    /// Lets the window claim accelerators before Edge handles them.
    private void accelerator(MemorySegment args) {
        int flags = number(args, 5);
        var action = (number(args, 3) & 1) != 0 ? HostKeyAction.UP
                : (flags & 0x40000000) != 0 ? HostKeyAction.REPEAT : HostKeyAction.DOWN;
        int scan = ((flags >>> 16) & 0xFF) | ((flags & 0x01000000) != 0 ? 0x100 : 0);
        int hid = hidUsageFromSet1(scan);
        int mods = (flags >>> 29 & 1) * 4;
        if (slot != null && slot.preempt(new HostKeyEvent(action, number(args, 4), scan,
                null, mods, System.nanoTime(), hid, null, null, false))) check(com("ipi", args, 8, 1));
    }

    /// Maps a Win32 Set-1 scancode (with extended {@code E0} bit at bit 8) to a USB HID usage code.
    private static int hidUsageFromSet1(int scan) {
        boolean ext = (scan & 0x100) != 0;
        int code = scan & 0xFF;
        if (ext) {
            return switch (code) {
                case 0x1C -> 0x58;
                case 0x1D -> 0xE4;
                case 0x35 -> 0x54;
                case 0x37 -> 0x46;
                case 0x38 -> 0xE6;
                case 0x47 -> 0x4A;
                case 0x48 -> 0x52;
                case 0x49 -> 0x4B;
                case 0x4B -> 0x50;
                case 0x4D -> 0x4F;
                case 0x4F -> 0x4D;
                case 0x50 -> 0x51;
                case 0x51 -> 0x4E;
                case 0x52 -> 0x49;
                case 0x53 -> 0x4C;
                case 0x5B -> 0xE3;
                case 0x5C -> 0xE7;
                case 0x5D -> 0x65;
                default -> 0;
            };
        }
        return switch (code) {
            case 0x01 -> 0x29; case 0x02 -> 0x1E; case 0x03 -> 0x1F; case 0x04 -> 0x20;
            case 0x05 -> 0x21; case 0x06 -> 0x22; case 0x07 -> 0x23; case 0x08 -> 0x24;
            case 0x09 -> 0x25; case 0x0A -> 0x26; case 0x0B -> 0x27; case 0x0C -> 0x2D;
            case 0x0D -> 0x2E; case 0x0E -> 0x2A; case 0x0F -> 0x2B;
            case 0x10 -> 0x14; case 0x11 -> 0x1A; case 0x12 -> 0x08; case 0x13 -> 0x15;
            case 0x14 -> 0x17; case 0x15 -> 0x1C; case 0x16 -> 0x18; case 0x17 -> 0x0C;
            case 0x18 -> 0x12; case 0x19 -> 0x13; case 0x1A -> 0x2F; case 0x1B -> 0x30;
            case 0x1C -> 0x28; case 0x1D -> 0xE0;
            case 0x1E -> 0x04; case 0x1F -> 0x16; case 0x20 -> 0x07; case 0x21 -> 0x09;
            case 0x22 -> 0x0A; case 0x23 -> 0x0B; case 0x24 -> 0x0D; case 0x25 -> 0x0E;
            case 0x26 -> 0x0F; case 0x27 -> 0x33; case 0x28 -> 0x34; case 0x29 -> 0x35;
            case 0x2A -> 0xE1; case 0x2B -> 0x31;
            case 0x2C -> 0x1D; case 0x2D -> 0x1B; case 0x2E -> 0x06; case 0x2F -> 0x19;
            case 0x30 -> 0x05; case 0x31 -> 0x11; case 0x32 -> 0x10; case 0x33 -> 0x36;
            case 0x34 -> 0x37; case 0x35 -> 0x38; case 0x36 -> 0xE5; case 0x37 -> 0x55;
            case 0x38 -> 0xE2; case 0x39 -> 0x2C; case 0x3A -> 0x39;
            case 0x3B -> 0x3A; case 0x3C -> 0x3B; case 0x3D -> 0x3C; case 0x3E -> 0x3D;
            case 0x3F -> 0x3E; case 0x40 -> 0x3F; case 0x41 -> 0x40; case 0x42 -> 0x41;
            case 0x43 -> 0x42; case 0x44 -> 0x43; case 0x57 -> 0x44; case 0x58 -> 0x45;
            case 0x64 -> 0x68; case 0x65 -> 0x69; case 0x66 -> 0x6A; case 0x67 -> 0x6B;
            case 0x68 -> 0x6C; case 0x69 -> 0x6D; case 0x6A -> 0x6E; case 0x6B -> 0x6F;
            case 0x6C -> 0x70; case 0x6D -> 0x71; case 0x6E -> 0x72; case 0x76 -> 0x73;
            case 0x45 -> 0x53; case 0x46 -> 0x47; case 0x47 -> 0x5F; case 0x48 -> 0x60;
            case 0x49 -> 0x61; case 0x4A -> 0x56; case 0x4B -> 0x5C; case 0x4C -> 0x5D;
            case 0x4D -> 0x5E; case 0x4E -> 0x57; case 0x4F -> 0x59; case 0x50 -> 0x5A;
            case 0x51 -> 0x5B; case 0x52 -> 0x62; case 0x53 -> 0x63; case 0x56 -> 0x64;
            default -> 0;
        };
    }
    /// Supplies application bytes directly from memory.
    private void resource(MemorySegment args) {
        var request = get(args, 3);
        String uri;
        try { uri = string(request, 3); } finally { release(request); }
        String logical = logicalURL(uri);
        if (logical.equals(uri)) return;
        @Nullable WebResourceResponse response;
        try { response = host.resolveScheme(new WebResourceRequest(URI.create(logical))); }
        catch (RuntimeException failure) { response = new WebResourceResponse(500, "text/plain", new byte[0]); }
        if (response == null) response = new WebResourceResponse(404, "text/plain", new byte[0]);
        try (var a = Arena.ofConfined()) {
            byte[] data = response.body();
            var stream = (MemorySegment)call("ppi", CREATE_STREAM,
                    data.length == 0 ? NULL : a.allocateFrom(JAVA_BYTE, data), data.length);
            var out = a.allocate(ADDRESS);
            try {
                check(com("ippippp", environment, 4, stream, response.status(),
                        a.allocateFrom(response.status() == 200 ? "OK" : "Response", UTF_16LE),
                        a.allocateFrom(WebViewBridgeScripts.headers(response), UTF_16LE), out));
                var result = out.get(ADDRESS, 0);
                try { check(com("ipp", args, 5, result)); } finally { release(result); }
            } finally { release(stream); }
        }
    }

    /// Queues commands until initialization is complete.
    final void submit(Runnable command) {
        if (closed) throw new IllegalStateException("WebView closed");
        if (ready) command.run(); else commands.add(command);
    }
    /// Calls a browser string method.
    private void text(int index, String value) {
        submit(() -> {
            try (var a = Arena.ofConfined()) { check(com("ipp", web, index, a.allocateFrom(value, UTF_16LE))); }
        });
    }
    /// Restores application-facing URLs for history and resource callbacks.
    private String logicalURL(String url) {
        for (var pair : origins.entrySet()) {
            if (url.startsWith(pair.getValue())) return pair.getKey() + "/" + url.substring(pair.getValue().length());
        }
        return url;
    }
    /// Maps registered custom-scheme authorities to isolated virtual HTTPS origins.
    private String virtualURL(String url) {
        var uri = URI.create(url);
        @Nullable String scheme = uri.getScheme();
        if (scheme != null) {
            String lowerScheme = scheme.toLowerCase(Locale.ROOT);
            if (host.registeredSchemes().contains(lowerScheme)) {
                if (uri.getRawAuthority() == null) throw new IllegalArgumentException("Expected a scheme authority");
                String prefix = lowerScheme + "://" + uri.getRawAuthority();
                String origin = origins.computeIfAbsent(prefix, key -> "https://" + UUID.randomUUID() + ".invalid/");
                String rawPrefix = scheme + "://" + uri.getRawAuthority();
                String path = url.substring(rawPrefix.length());
                return origin + (path.startsWith("/") ? path.substring(1) : path);
            }
        }
        return url;
    }
    /// Edge only intercepts web origins on older runtimes. Isolate each custom authority.
    @Override public void loadURL(String url) {
        text(5, virtualURL(url));
    }
    /// Inserts a base tag after any doctype or head opening tag.
    private static String insertBase(String html, String baseTag) {
        var head = HEAD_TAG.matcher(html);
        if (head.find()) return html.substring(0, head.end()) + baseTag + html.substring(head.end());
        var doctype = DOCTYPE_TAG.matcher(html);
        if (doctype.find()) return html.substring(0, doctype.end()) + baseTag + html.substring(doctype.end());
        return baseTag + html;
    }
    /// Injects a base for relative resources.
    @Override public void loadHTML(String html, @Nullable String base) {
        if (base == null) {
            text(6, html);
            return;
        }
        String mapped = virtualURL(base);
        text(6, insertBase(html, "<base href=\"" + mapped.replace("&", "&amp;").replace("\"", "&quot;") + "\">"));
    }
    /// Reloads the page.
    @Override public void reload() { submit(() -> check(com("ip", web, 31))); }
    /// Stops navigation.
    @Override public void stop() { submit(() -> check(com("ip", web, 43))); }
    /// Goes back.
    @Override public void goBack() { submit(() -> check(com("ip", web, 40))); }
    /// Goes forward.
    @Override public void goForward() { submit(() -> check(com("ip", web, 41))); }
    /// Evaluates in the main document and returns the JSON result.
    @Override public CompletableFuture<String> evaluateJS(String script) {
        var future = new CompletableFuture<String>();
        if (closed) return CompletableFuture.failedFuture(new IllegalStateException("WebView closed"));
        scripts.add(future);
        submit(() -> {
            try (var a = Arena.ofConfined(); var handler = new WebView2COM("49511172-cc67-4bca-9923-137112f4c4cc", true,
                    (status, result) -> {
                        scripts.remove(future);
                        if ((int)status.address() < 0) future.completeExceptionally(new IllegalStateException("Script failed"));
                        else future.complete(wide(result));
                    })) {
                check(com("ippp", web, 29, a.allocateFrom(script, UTF_16LE), handler.self));
            } catch (RuntimeException failure) { scripts.remove(future); future.completeExceptionally(failure); }
        });
        return future;
    }
    /// Sends a structured application event.
    @Override public void postMessage(String channel, String payload) {
        text(33, WebViewBridgeScripts.encodeMessage(channel, payload));
    }
    /// Delivers input through the local browser protocol without opening a debugging port.
    final void input(String method, String json) {
        if (!ready || closed) return;
        try (var a = Arena.ofConfined()) {
            check(com("ipppp", web, 36, a.allocateFrom(method, UTF_16LE), a.allocateFrom(json, UTF_16LE), NULL));
        }
    }

    /// Moves keyboard focus into the browser.
    @Override public void setFocused(boolean value) {
        submit(() -> { if (value) check(com("ipi", controller, 12, 0)); });
    }
    /// Records physical slot bounds and visibility without queuing duplicate commands behind initialization.
    private void updatePlacement(NativeViewPlacement placement) {
        if (closed) return;
        var bounds = placement.physicalBounds();
        var clip = bounds.intersect(placement.physicalClip());
        if (bounds.width() > 0 && bounds.height() > 0) {
            physicalWidth = bounds.width();
            physicalHeight = bounds.height();
        }
        visible = placement.visible() && !placement.occludedByModal() && !clip.isEmpty();
        hasPlacement = true;
        if (controller.address() != 0) syncController(true);
    }
    /// Positions the controller in physical client pixels.
    @Override public void resize(float width, float height, float scale) {
        if (closed) throw new IllegalStateException("WebView closed");
        physicalWidth = Math.max(0, Math.round(width * scale));
        physicalHeight = Math.max(0, Math.round(height * scale));
        hasPlacement = true;
        if (controller.address() != 0) syncController(true);
    }
    /// Applies committed bounds before visibility and notifies Edge when host position changes.
    private void syncController(boolean notifyPosition) {
        if (closed || controller.address() == 0) return;
        boolean show = !hasPlacement || visible;
        boolean hasSize = physicalWidth > 0 && physicalHeight > 0;
        boolean boundsChanged = hasSize && (physicalWidth != appliedWidth || physicalHeight != appliedHeight);
        boolean becameVisible = show && (!visibilityApplied || !appliedVisible);
        if (hasSize && (boundsChanged || becameVisible)) {
            try (var a = Arena.ofConfined()) {
                var rect = a.allocateFrom(JAVA_INT, 0, 0, physicalWidth, physicalHeight);
                check(com("ipr", controller, 6, rect));
            }
            if (this instanceof WebView2Offscreen osr) osr.resizeVisual(physicalWidth, physicalHeight);
            appliedWidth = physicalWidth;
            appliedHeight = physicalHeight;
        }
        if (!visibilityApplied || appliedVisible != show) {
            check(com("ipi", controller, 4, show ? 1 : 0));
            visibilityApplied = true;
            appliedVisible = show;
        }
        if (show && (notifyPosition || boundsChanged || becameVisible)) {
            check(com("ip", controller, 23));
        }
    }
    /// Fails pending calls without retaining their scripts.
    private void fail(Throwable cause) {
        commands.clear();
        for (var future : List.copyOf(scripts)) future.completeExceptionally(cause);
        scripts.clear();
    }
    /// Revokes native callbacks and deletes only profiles owned by this engine.
    @Override public void close() {
        if (closed) return;
        closed = true;
        if (slot != null) slot.setPlacementListener(null);
        slot = null;
        fail(new CancellationException("WebView closed"));
        while (!revoke.isEmpty()) revoke.pop().run();
        if (this instanceof WebView2Offscreen osr) osr.unbind();
        if (controller.address() != 0) com("ip", controller, 24);
        appliedWidth = appliedHeight = -1;
        visibilityApplied = false;
        release(web);
        release(controller);
        release(environment);
        if (initialized) call("v", symbol(OLE, "CoUninitialize"));
        if (temporary != null) cleanup(temporary);
    }
    /// Retries briefly while Edge exits and unlocks its profile without blocking JVM shutdown.
    private static void cleanup(Path path) {
        Thread.ofPlatform().daemon(true).name("Oruto-WebView2-cleanup").start(() -> {
            for (int attempt = 0; attempt < 60; attempt++) {
                try {
                    List<Path> entries;
                    try (var files = Files.walk(path)) {
                        entries = files.sorted(Comparator.reverseOrder()).toList();
                    }
                    for (var file : entries) Files.deleteIfExists(file);
                    return;
                } catch (IOException | java.io.UncheckedIOException busy) {
                    try { Thread.sleep(200); } catch (InterruptedException stop) { return; }
                }
            }
        });
    }
}
