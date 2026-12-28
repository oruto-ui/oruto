package org.glavo.oruto.webview.system.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.nativeview.*;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.webview.*;
import org.glavo.oruto.webview.spi.*;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandles;
import java.net.URI;
import java.util.*;
import java.util.concurrent.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.webview.system.internal.WebViewSystemMetadata.*;

import java.util.concurrent.atomic.AtomicLong;

/// AppKit main-thread WKWebView adapter with an owned native delegate.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class WkWebViewEngine implements NativeHostWebViewEngine {
    /// System frameworks retained for the lifetime of registered Objective-C classes.
    private static final SymbolLookup LIB = libraries();
    /// Dynamic Objective-C dispatch.
    private static final MemorySegment SEND = LIB.find("objc_msgSend").orElse(NULL);
    /// Delegate to engine routing on the main thread.
    private static final Map<Long, WkWebViewEngine> LIVE = new ConcurrentHashMap<>();
    /// Unique block context numbers.
    private static final AtomicLong IDS = new AtomicLong();
    /// Defers callback registration until the first view attaches, after class and selector caches exist.
    @NotNullByDefault
    private static final class Callbacks {
        /// Shared stack block descriptor.
        static final MemorySegment DESCRIPTOR = Arena.global().allocateFrom(JAVA_LONG, 0L, 48L);
        /// Completion trampoline.
        static final MemorySegment COMPLETE = completionStub();
        /// Delegate shared by navigation, resource, message and popup protocols.
        static final MemorySegment DELEGATE = register();
    }

    /// Resolves the callback in the class that declares it.
    private static MemorySegment completionStub() {
        return stub("vppp", MethodHandles.lookup(), "completion", Arena.global());
    }
    /// Application configuration.
    private final WebViewConfig config;
    /// UI callbacks.
    private final WebViewHostCallbacks host;
    /// Owned Cocoa objects.
    private MemorySegment web = NULL, delegate = NULL, manager = NULL;
    /// Slot and pending scripts.
    private @Nullable NativeViewHandle slot;
    /// Result futures indexed by block context.
    private final Map<Long, CompletableFuture<String>> scripts = new HashMap<>();
    /// Lifetime flag.
    private boolean closed;

    /// Creates an unattached view.
    public WkWebViewEngine(WebViewConfig config, WebViewHostCallbacks host) {
        if (!isAvailable()) throw new UnsupportedOperationException("WKWebView unavailable");
        if (config.incognito() && !supportsPrivateBrowsing())
            throw new UnsupportedOperationException("Private WKWebView sessions unavailable");
        this.config = config;
        this.host = host;
    }

    /// A legacy WebKit installation may lack the modern framework or its Objective-C classes.
    private static SymbolLookup libraries() {
        if (ADDRESS.byteSize() == 8 && System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("mac")) {
            try {
                return SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib", Arena.global())
                        .or(framework("Foundation")).or(framework("AppKit")).or(framework("WebKit"))
                        .or(Linker.nativeLinker().defaultLookup());
            } catch (IllegalArgumentException | IllegalCallerException | UnsatisfiedLinkError unavailable) {
                // Continue provider discovery without WebKit.
            }
        }
        return name -> Optional.empty();
    }

    /// Requires modern WebKit without creating views or registering callbacks.
    public static boolean isAvailable() {
        return SEND.address() != 0 && cls("WKWebView").address() != 0 && cls("WKWebViewConfiguration").address() != 0;
    }

    /// Private browsing must never silently use a persistent data store.
    public static boolean supportsPrivateBrowsing() {
        return isAvailable() && responds(cls("WKWebsiteDataStore"), "nonPersistentDataStore")
                && configurationSupports("setWebsiteDataStore:");
    }

    /// Scheme support requires both the registration and built-in scheme checks.
    public static boolean supportsCustomSchemes() {
        return isAvailable() && responds(cls("WKWebView"), "handlesURLScheme:")
                && configurationSupports("setURLSchemeHandler:forURLScheme:");
    }

    /// Tests a configuration method before allocating the view.
    private static boolean configurationSupports(String selector) {
        return (byte)call("bppp", SEND, cls("WKWebViewConfiguration"), sel("instancesRespondToSelector:"), sel(selector)) != 0;
    }

    /// Missing classes and optional selectors are unavailable.
    private static boolean responds(MemorySegment receiver, String selector) {
        return receiver.address() != 0 && (byte)call("bppp", SEND, receiver, sel("respondsToSelector:"), sel(selector)) != 0;
    }

    /// Loads a system framework.
    private static SymbolLookup framework(String name) {
        return SymbolLookup.libraryLookup("/System/Library/Frameworks/" + name + ".framework/" + name, Arena.global());
    }
    /// Resolves a selector or class by name.
    private static MemorySegment lookup(String function, String name) {
        try (var a = Arena.ofConfined()) { return (MemorySegment)call("pp", symbol(LIB, function), a.allocateFrom(name)); }
    }
    /// Cached Objective-C selector handles.
    private static final Map<String, MemorySegment> SELECTORS = new ConcurrentHashMap<>();
    /// Cached Objective-C class handles.
    private static final Map<String, MemorySegment> CLASSES = new ConcurrentHashMap<>();
    /// Borrows a cached selector.
    private static MemorySegment sel(String name) { return SELECTORS.computeIfAbsent(name, n -> lookup("sel_registerName", n)); }
    /// Borrows a cached class.
    private static MemorySegment cls(String name) { return CLASSES.computeIfAbsent(name, n -> lookup("objc_getClass", n)); }
    /// Sends an object-returning message.
    private static MemorySegment ptr(MemorySegment obj, String name) {
        return (MemorySegment)call("ppp", SEND, obj, sel(name));
    }
    /// Sends an object-returning message with one argument.
    private static MemorySegment ptr(MemorySegment obj, String name, MemorySegment arg) {
        return (MemorySegment)call("pppp", SEND, obj, sel(name), arg);
    }
    /// Sends a one-object setter.
    private static void set(MemorySegment obj, String name, MemorySegment arg) {
        call("vppp", SEND, obj, sel(name), arg);
    }
    /// Sends a command.
    private static void send(MemorySegment obj, String name) { call("vpp", SEND, obj, sel(name)); }
    /// Reads a Boolean property.
    private static boolean flag(MemorySegment obj, String name) { return (byte)call("bpp", SEND, obj, sel(name)) != 0; }
    /// Returns an autoreleased NSString.
    private static MemorySegment str(String text) {
        try (var a = Arena.ofConfined()) { return ptr(cls("NSString"), "stringWithUTF8String:", a.allocateFrom(text)); }
    }
    /// Copies a borrowed NSString.
    private static String text(MemorySegment obj) { return utf8(ptr(obj, "UTF8String")); }
    /// Creates an NSURL.
    private static MemorySegment url(String value) { return ptr(cls("NSURL"), "URLWithString:", str(value)); }
    /// Adds one protocol method.
    private static void method(MemorySegment cls, String name, MemorySegment code, String encoding) {
        try (var a = Arena.ofConfined()) {
            if ((byte)call("bpppp", symbol(LIB, "class_addMethod"), cls, sel(name), code, a.allocateFrom(encoding)) == 0)
                throw new IllegalStateException(name);
        }
    }
    /// Registers the four protocol entry points on one retained delegate.
    private static MemorySegment register() {
        try (var a = Arena.ofConfined()) {
            var cls = (MemorySegment)call("pppl", symbol(LIB, "objc_allocateClassPair"), cls("NSObject"),
                    a.allocateFrom("OrutoWebKitDelegate"), 0L);
            if (cls.address() == 0) throw new IllegalStateException("Cannot allocate WebKit delegate");
            var callback = stub("vpppp", MethodHandles.lookup(), "event", Arena.global());
            for (String method : List.of("webView:didStartProvisionalNavigation:", "webView:didFinishNavigation:",
                    "userContentController:didReceiveScriptMessage:", "webView:startURLSchemeTask:", "webView:stopURLSchemeTask:"))
                method(cls, method, callback, "v@:@@");
            var failed = stub("vppppp", MethodHandles.lookup(), "failed", Arena.global());
            for (String method : List.of("webView:didFailNavigation:withError:", "webView:didFailProvisionalNavigation:withError:"))
                method(cls, method, failed, "v@:@@@");
            method(cls, "webView:createWebViewWithConfiguration:forNavigationAction:windowFeatures:",
                    stub("ppppppp", MethodHandles.lookup(), "popup", Arena.global()), "@@:@@@@");
            call("vp", symbol(LIB, "objc_registerClassPair"), cls);
            return cls;
        }
    }
    /// Suppresses unmanaged windows and delegates popup policy.
    private static MemorySegment popup(MemorySegment self, MemorySegment cmd, MemorySegment view,
                                       MemorySegment config, MemorySegment action, MemorySegment features) {
        try {
            var owner = LIVE.get(self.address());
            if (owner != null && !owner.closed) {
                var raw = text(ptr(ptr(ptr(action, "request"), "URL"), "absoluteString"));
                if (!raw.isEmpty()) owner.host.onPopupRequested(URI.create(raw));
            }
        } catch (Throwable ignored) { }
        return NULL;
    }
    /// Reports navigation failures while preserving the live UI state.
    private static void failed(MemorySegment self, MemorySegment cmd, MemorySegment sender,
                               MemorySegment navigation, MemorySegment error) {
        try {
            var owner = LIVE.get(self.address());
            if (owner == null || owner.closed || sender.address() == 0) return;
            var urlObj = ptr(sender, "URL");
            String urlStr = urlObj.address() == 0 ? "" : text(ptr(urlObj, "absoluteString"));
            String titleStr = text(ptr(sender, "title"));
            owner.host.onStateChanged(new WebViewState(urlStr, titleStr, false, 1,
                    flag(sender, "canGoBack"), flag(sender, "canGoForward")));
        } catch (Throwable ignored) { }
    }
    /// Dispatches only to a live main-thread engine.
    private static void event(MemorySegment self, MemorySegment cmd, MemorySegment sender, MemorySegment arg) {
        try {
            var owner = LIVE.get(self.address());
            if (owner == null || owner.closed || sender.address() == 0) return;
            if (cmd.equals(sel("webView:startURLSchemeTask:"))) owner.resource(arg);
            else if (cmd.equals(sel("userContentController:didReceiveScriptMessage:"))) {
                var msg = WebViewBridgeScripts.decodeMessage(text(ptr(arg, "body")));
                owner.host.onMessageFromJs(msg.channel(), msg.payload());
            } else if (!cmd.equals(sel("webView:stopURLSchemeTask:"))) {
                boolean loading = cmd.equals(sel("webView:didStartProvisionalNavigation:"));
                var urlObj = ptr(sender, "URL");
                String urlStr = urlObj.address() == 0 ? "" : text(ptr(urlObj, "absoluteString"));
                owner.host.onStateChanged(new WebViewState(urlStr,
                        text(ptr(sender, "title")), loading, loading ? 0 : 1, flag(sender, "canGoBack"), flag(sender, "canGoForward")));
            }
        } catch (Throwable ignored) { }
    }
    /// Completes a scheme task synchronously on the main thread.
    private void resource(MemorySegment task) {
        var uri = ptr(ptr(task, "request"), "URL");
        WebResourceResponse response;
        try {
            @Nullable var resolved = host.resolveScheme(new WebResourceRequest(URI.create(text(ptr(uri, "absoluteString")))));
            response = resolved != null ? resolved : new WebResourceResponse(404, "text/plain", new byte[0]);
        } catch (RuntimeException failure) {
            response = new WebResourceResponse(500, "text/plain", new byte[0]);
        }
        try (var a = Arena.ofConfined()) {
            var body = response.body();
            var data = (MemorySegment)call("ppppl", SEND, cls("NSData"), sel("dataWithBytes:length:"),
                    body.length == 0 ? NULL : a.allocateFrom(JAVA_BYTE, body), (long)body.length);
            var headers = (MemorySegment)call("ppppp", SEND, cls("NSDictionary"), sel("dictionaryWithObject:forKey:"),
                    str(response.mimeType()), str("Content-Type"));
            var result = (MemorySegment)call("pppplpp", SEND, ptr(cls("NSHTTPURLResponse"), "alloc"),
                    sel("initWithURL:statusCode:HTTPVersion:headerFields:"), uri, (long)response.status(), str("HTTP/1.1"), headers);
            try {
                set(task, "didReceiveResponse:", result);
                set(task, "didReceiveData:", data);
                send(task, "didFinish");
            } finally { send(result, "release"); }
        }
    }

    /// Constructs the configuration before creating a WKWebView.
    @Override public void attach(NativeViewHandle value) {
        if (closed || slot != null) throw new IllegalStateException("Already attached");
        slot = value;
        var parent = MemorySegment.ofAddress(Objects.requireNonNull(value.queryCapability(NativeHandleCapability.class)).nativeHandle());
        var cfg = ptr(cls("WKWebViewConfiguration"), "new");
        try (var a = Arena.ofConfined()) {
            delegate = ptr(Callbacks.DELEGATE, "new");
            LIVE.put(delegate.address(), this);
            manager = ptr(cls("WKUserContentController"), "new");
            boolean customSchemes = responds(cls("WKWebView"), "handlesURLScheme:")
                    && responds(cfg, "setURLSchemeHandler:forURLScheme:");
            var bridge = customSchemes ? WebViewBridgeScripts.WKWEBVIEW_SHIM : WebViewBridgeScripts.LEGACY_WKWEBVIEW_SHIM;
            var script = (MemorySegment)call("pppplb", SEND, ptr(cls("WKUserScript"), "alloc"),
                    sel("initWithSource:injectionTime:forMainFrameOnly:"), str(bridge), 0L, (byte)1);
            set(manager, "addUserScript:", script);
            send(script, "release");
            call("vpppp", SEND, manager, sel("addScriptMessageHandler:name:"), delegate, str("oruto"));
            set(cfg, "setUserContentController:", manager);
            if (config.incognito()) {
                var store = ptr(cls("WKWebsiteDataStore"), "nonPersistentDataStore");
                if (store.address() == 0) throw new UnsupportedOperationException("Private data store unavailable");
                set(cfg, "setWebsiteDataStore:", store);
            }
            if (customSchemes) {
                var schemes = new HashSet<>(host.registeredSchemes());
                schemes.add("oruto");
                for (var scheme : schemes) {
                    if ((byte)call("bppp", SEND, cls("WKWebView"), sel("handlesURLScheme:"), str(scheme)) == 0)
                        call("vpppp", SEND, cfg, sel("setURLSchemeHandler:forURLScheme:"), delegate, str(scheme));
                }
            }
            web = (MemorySegment)call("pppRp", SEND, ptr(cls("WKWebView"), "alloc"), sel("initWithFrame:configuration:"),
                    a.allocate(32, 8), cfg);
            call("vppl", SEND, web, sel("setAutoresizingMask:"), 18L);
            set(web, "setNavigationDelegate:", delegate);
            set(web, "setUIDelegate:", delegate);
            if (config.userAgent() != null && responds(web, "setCustomUserAgent:"))
                set(web, "setCustomUserAgent:", str(config.userAgent()));
            if (config.transparentBackground() && (responds(web, "setDrawsBackground:") || responds(web, "_setDrawsBackground:")))
                call("vpppp", SEND, web, sel("setValue:forKey:"), call("pppb", SEND, cls("NSNumber"),
                        sel("numberWithBool:"), (byte)0), str("drawsBackground"));
            if (config.devToolsEnabled() && responds(web, "setInspectable:"))
                call("vppb", SEND, web, sel("setInspectable:"), (byte)1);
            set(parent, "addSubview:", web);
            value.setPlacementListener(p -> resize(p.physicalBounds().width()/p.scaleFactor(),
                    p.physicalBounds().height()/p.scaleFactor(), p.scaleFactor()));
        } catch (RuntimeException | Error failure) { close(); throw failure; }
        finally { send(cfg, "release"); }
    }

    /// Loads a request.
    @Override public void loadUrl(String value) {
        if (closed || web.address() == 0) return;
        ptr(web, "loadRequest:", ptr(cls("NSURLRequest"), "requestWithURL:", url(value)));
    }
    /// Loads HTML with a document base.
    @Override public void loadHtml(String html, @Nullable String base) {
        if (closed || web.address() == 0) return;
        call("ppppp", SEND, web, sel("loadHTMLString:baseURL:"), str(html), base == null ? NULL : url(base));
    }
    /// Reloads the document.
    @Override public void reload() { if (!closed && web.address() != 0) ptr(web, "reload"); }
    /// Cancels navigation.
    @Override public void stop() { if (!closed && web.address() != 0) send(web, "stopLoading"); }
    /// Navigates back.
    @Override public void goBack() { if (!closed && web.address() != 0) ptr(web, "goBack"); }
    /// Navigates forward.
    @Override public void goForward() { if (!closed && web.address() != 0) ptr(web, "goForward"); }
    /// Releases a pending result even when the browser returns an error, serializing basic values as JSON.
    private static void completion(MemorySegment block, MemorySegment result, MemorySegment error) {
        try {
            var data = block.reinterpret(48);
            var owner = LIVE.get(data.get(JAVA_LONG, 32));
            if (owner == null || owner.closed) return;
            var future = owner.scripts.remove(data.get(JAVA_LONG, 40));
            if (future == null) return;
            if (error.address() != 0) future.completeExceptionally(new IllegalStateException(text(ptr(error, "localizedDescription"))));
            else future.complete(toJson(result));
        } catch (Throwable ignored) { }
    }
    /// Formats Objective-C JavaScript evaluation results as JSON literals.
    private static String toJson(MemorySegment result) {
        if (result.address() == 0
                || (byte)call("bppp", SEND, result, sel("isKindOfClass:"), cls("NSNull")) != 0) return "null";
        if ((byte)call("bppp", SEND, result, sel("isKindOfClass:"), cls("NSString")) != 0) {
            return quoteJson(text(result));
        }
        if ((byte)call("bppp", SEND, result, sel("isKindOfClass:"), cls("NSNumber")) != 0) {
            String objcType = utf8(ptr(result, "objCType"));
            if ("c".equals(objcType) || "B".equals(objcType)) {
                return (byte)call("bpp", SEND, result, sel("boolValue")) != 0 ? "true" : "false";
            }
            return text(ptr(result, "stringValue"));
        }
        if ((byte)call("bppp", SEND, cls("NSJSONSerialization"), sel("isValidJSONObject:"), result) != 0) {
            var jsonData = (MemorySegment)call("pppplp", SEND, cls("NSJSONSerialization"),
                    sel("dataWithJSONObject:options:error:"), result, 0L, NULL);
            if (jsonData.address() != 0) {
                var jsonText = (MemorySegment)call("ppppl", SEND, ptr(cls("NSString"), "alloc"),
                        sel("initWithData:encoding:"), jsonData, 4L);
                if (jsonText.address() != 0) {
                    try { return text(jsonText); }
                    finally { send(jsonText, "release"); }
                }
            }
        }
        return quoteJson(text(ptr(result, "description")));
    }
    /// Escapes a string as a JSON literal without reflection or external codecs.
    private static String quoteJson(String value) {
        var out = new StringBuilder(value.length() + 2).append('"');
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (ch < 0x20) out.append(String.format(Locale.ROOT, "\\u%04x", (int) ch));
                    else out.append(ch);
                }
            }
        }
        return out.append('"').toString();
    }
    /// Uses a copied block with only numeric captures.
    @Override public CompletableFuture<String> evaluateJs(String script) {
        if (closed || web.address() == 0) return CompletableFuture.failedFuture(new IllegalStateException("WebView closed"));
        long id = IDS.incrementAndGet();
        var future = new CompletableFuture<String>();
        scripts.put(id, future);
        try (var a = Arena.ofConfined()) {
            var block = a.allocate(48, 8);
            block.set(ADDRESS, 0, symbol(LIB, "_NSConcreteStackBlock"));
            block.set(ADDRESS, 16, Callbacks.COMPLETE);
            block.set(ADDRESS, 24, Callbacks.DESCRIPTOR);
            block.set(JAVA_LONG, 32, delegate.address());
            block.set(JAVA_LONG, 40, id);
            call("vpppp", SEND, web, sel("evaluateJavaScript:completionHandler:"), str(script), block);
        }
        return future;
    }
    /// Sends a page message.
    @Override public void postMessage(String channel, String payload) { evaluateJs(WebViewBridgeScripts.dispatch(channel, payload)); }
    /// Requests AppKit focus.
    @Override public void setFocused(boolean value) {
        if (closed || web.address() == 0) return;
        if (value) call("bppp", SEND, ptr(web, "window"), sel("makeFirstResponder:"), web);
    }
    /// Sizes the browser in logical points.
    @Override public void resize(float width, float height, float scale) {
        if (closed || web.address() == 0) return;
        try (var a = Arena.ofConfined()) {
            call("vppR", SEND, web, sel("setFrame:"), a.allocateFrom(JAVA_DOUBLE, 0.0, 0.0, width, height));
        }
    }
    /// Disconnects the child.
    @Override public void detach() { close(); }
    /// Removes message handlers before releasing the delegate.
    @Override public void close() {
        if (closed) return;
        closed = true;
        if (slot != null) slot.setPlacementListener(null);
        slot = null;
        LIVE.remove(delegate.address());
        for (var future : scripts.values()) future.cancel(false);
        scripts.clear();
        if (web.address() != 0) {
            set(web, "setNavigationDelegate:", NULL);
            set(web, "setUIDelegate:", NULL);
            send(web, "stopLoading");
            send(web, "removeFromSuperview");
            send(web, "release");
            web = NULL;
        }
        if (manager.address() != 0) {
            set(manager, "removeScriptMessageHandlerForName:", str("oruto"));
            send(manager, "release");
            manager = NULL;
        }
        if (delegate.address() != 0) {
            send(delegate, "release");
            delegate = NULL;
        }
    }
}
