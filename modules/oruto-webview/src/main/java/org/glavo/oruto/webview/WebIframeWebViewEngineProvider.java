package org.glavo.oruto.webview;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.nativeview.*;
import org.glavo.oruto.webview.spi.*;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/// DOM adapter with explicit postMessage communication across origins.
@NotNullByDefault
@SuppressWarnings("exports")
public final class WebIframeWebViewEngineProvider implements WebViewEngineProvider {
    /// ServiceLoader entry point.
    public WebIframeWebViewEngineProvider() {}
    /// Stable identifier.
    @Override public String id() { return "web-iframe"; }
    /// Native DOM placement.
    @Override public WebViewPresentationMode presentationMode() { return WebViewPresentationMode.NATIVE_VIEW_HOST; }
    /// Built-in priority.
    @Override public int priority() { return 100; }
    /// Browser hosts only.
    @Override public boolean isAvailable(PlatformHost host) {
        return host.name().equals("web") || host.name().equals("wasm");
    }
    /// Allocates an unattached adapter.
    @Override public WebViewEngine create(WebViewConfig config, PlatformHost host, WebViewHostCallbacks callbacks) {
        return new Engine(callbacks);
    }

    /// Slot-bound browser operations.
    @NotNullByDefault
    private static final class Engine extends DocumentEngine implements NativeHostWebViewEngine {
        /// Precompiled head tag matcher.
        private static final Pattern HEAD_TAG = Pattern.compile("(?is)<head\\b[^>]*>");
        /// Precompiled doctype tag matcher.
        private static final Pattern DOCTYPE_TAG = Pattern.compile("(?is)<!doctype\\b[^>]*>");
        /// Focus target.
        private @Nullable NativeViewHandle handle;
        /// DOM transport.
        private @Nullable WebIframeSlotCapability slot;
        /// Captures platform callbacks.
        Engine(WebViewHostCallbacks callbacks) { super(callbacks); }
        /// Attaches to a WEB_DOM slot.
        @Override public void attach(NativeViewHandle value) {
            handle = value;
            slot = Objects.requireNonNull(value.queryCapability(WebIframeSlotCapability.class));
            slot.setMessageListener(host::onMessageFromJs);
        }
        /// Drops message delivery.
        @Override public void detach() {
            if (slot != null) slot.setMessageListener(null);
            slot = null;
            handle = null;
        }
        /// Releases history and slot.
        @Override public void close() { detach(); super.close(); }
        /// Inserts a base tag after any doctype or head opening tag.
        private static String insertBase(String html, String baseTag) {
            var head = HEAD_TAG.matcher(html);
            if (head.find()) return html.substring(0, head.end()) + baseTag + html.substring(head.end());
            var doctype = DOCTYPE_TAG.matcher(html);
            if (doctype.find()) return html.substring(0, doctype.end()) + baseTag + html.substring(doctype.end());
            return baseTag + html;
        }
        /// Resolves inline document links against their explicit base.
        @Override protected void display(String url, @Nullable String html) {
            var frame = Objects.requireNonNull(slot);
            if (html == null) frame.setUrl(url);
            else frame.setHtml(url.equals("about:blank") ? html : insertBase(html, "<base href='" +
                    url.replace("&", "&amp;").replace("'", "&#39;").replace("<", "&lt;") + "'>"));
        }
        /// Browsers isolate scripts in foreign documents.
        @Override public CompletableFuture<String> evaluateJs(String script) {
            return CompletableFuture.failedFuture(new UnsupportedOperationException("Use iframe postMessage"));
        }
        /// Sends an application message.
        @Override public void postMessage(String channel, String payload) {
            Objects.requireNonNull(slot).postMessage(channel, payload);
        }
        /// Requests DOM focus.
        @Override public void setFocused(boolean value) { if (value && handle != null) handle.requestFocus(); }
        /// Placement is committed by the native slot.
        @Override public void resize(float w, float h, float scale) {}
    }
}
