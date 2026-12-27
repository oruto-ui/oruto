package org.glavo.oruto.webview;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.spi.host.HostEnvironmentInfo;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.ime.ImeAnchor;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.webview.spi.*;
import java.net.URI;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/// UI-thread browser controls. One mounted view per controller.
@NotNullByDefault
@SuppressWarnings("exports")
public final class WebViewController implements AutoCloseable, WebViewHostCallbacks {
    /// Creation preferences.
    final WebViewConfig config;
    /// Explicit engine selection for tests or AOT.
    private final @Nullable WebViewEngineProvider override;
    /// Navigation snapshot.
    private final Signal<WebViewState> state = Signal.of(new WebViewState("", "", false, 0, false, false));
    /// Per-channel receivers.
    private final Map<String, List<Consumer<String>>> messages = new HashMap<>();
    /// Custom protocol handlers.
    private final Map<String, WebResourceHandler> schemes = new HashMap<>();
    /// Popup delegate.
    private @Nullable Consumer<URI> popup;
    /// Current engine.
    private @Nullable WebViewEngine engine;
    /// Selected factory.
    private @Nullable WebViewEngineProvider provider;
    /// Current OSR host.
    @Nullable OsrWebViewHost osr;
    /// Explicit disposal flag.
    private boolean closed;

    /// Automatic engine selection.
    public WebViewController() { this(WebViewConfig.builder().build()); }
    /// Selects an installed provider.
    public WebViewController(WebViewConfig config) { this(config, null); }
    /// Optionally pins the engine factory.
    public WebViewController(WebViewConfig config, @Nullable WebViewEngineProvider provider) {
        this.config = Objects.requireNonNull(config);
        override = provider;
    }

    /// Selects an available engine on the window's platform thread.
    WebViewEngine connect(PlatformHost host) {
        if (closed || engine != null) throw new IllegalStateException("Controller closed or already attached");
        var failure = new UnsupportedOperationException("No available WebView engine");
        for (var choice : candidates(host)) {
            try {
                var created = Objects.requireNonNull(choice.create(config, host, this));
                provider = choice;
                return engine = created;
            } catch (RuntimeException ex) {
                failure.addSuppressed(ex);
            }
        }
        throw failure;
    }

    /// Resolves strict overrides before ordered application or automatic preferences.
    private @Unmodifiable List<WebViewEngineProvider> candidates(PlatformHost host) {
        if (override != null) return List.of(override);
        var available = ServiceLoader.load(WebViewEngineProvider.class).stream()
                .map(ServiceLoader.Provider::get).filter(p -> p.isAvailable(host))
                .sorted(Comparator.comparingInt(WebViewEngineProvider::priority).reversed()).toList();
        @Nullable var selector = config.engineSelector();
        if (selector != null) {
            return selector.select(available, host, HostEnvironmentInfo.current()).stream()
                    .filter(provider -> provider.isAvailable(host)).toList();
        }
        if (!config.engineFallbackOrder().isEmpty()) {
            return config.engineFallbackOrder().stream().distinct()
                    .flatMap(id -> available.stream().filter(p -> id.equals(p.id())).limit(1)).toList();
        }
        String id = config.preferredEngineId();
        return id.equals("auto") ? available : available.stream().filter(p -> id.equals(p.id())).limit(1).toList();
    }

    /// Loads only after the native slot or pixel channel exists.
    void start() {
        if (config.initialHtml() != null) loadHtml(config.initialHtml(), config.baseUrl());
        else if (config.initialUrl() != null) loadUrl(config.initialUrl());
    }

    /// Releases the engine on unmount.
    void disconnect() {
        @Nullable var previous = engine;
        osr = null;
        engine = null;
        provider = null;
        if (previous != null) previous.close();
    }
    /// Requires a mounted engine.
    private WebViewEngine engine() {
        if (engine == null) throw new IllegalStateException("WebView not attached");
        return engine;
    }
    /// Reactive navigation snapshot.
    public ReadableSignal<WebViewState> state() { return state; }
    /// Selected engine or empty before mounting.
    public String activeEngineId() { return provider == null ? "" : provider.id(); }
    /// Presentation of the mounted view.
    public WebViewPresentationMode presentationMode() {
        if (provider == null) throw new IllegalStateException("WebView not attached");
        return provider.presentationMode();
    }
    /// Navigates the current view.
    public void loadUrl(String url) { engine().loadUrl(url); }
    /// Loads an inline document.
    public void loadHtml(String html, @Nullable String baseUrl) { engine().loadHtml(html, baseUrl); }
    /// Refreshes the current entry.
    public void reload() { engine().reload(); }
    /// Cancels loading.
    public void stop() { engine().stop(); }
    /// Visits the preceding entry.
    public void goBack() { engine().goBack(); }
    /// Visits the following entry.
    public void goForward() { engine().goForward(); }
    /// Returns a serialized result when supported.
    public CompletableFuture<String> evaluateJs(String script) { return engine().evaluateJs(script); }
    /// Sends an application message.
    public void postMessage(String channel, String payload) { engine().postMessage(channel, payload); }

    /// Subscribes until the returned action runs.
    public Runnable onMessage(String channel, Consumer<String> listener) {
        var list = messages.computeIfAbsent(channel, key -> new ArrayList<>());
        list.add(listener);
        return () -> {
            list.remove(listener);
            if (list.isEmpty()) messages.remove(channel, list);
        };
    }
    /// Registers an application-owned protocol.
    public void registerSchemeHandler(String scheme, WebResourceHandler handler) {
        var key = scheme.toLowerCase(Locale.ROOT);
        if (!key.matches("[a-z][a-z0-9+.-]*") || Set.of("http","https","file","javascript","data",
                "blob","about","ws","wss","ftp","mailto").contains(key)) throw new IllegalArgumentException("Reserved scheme");
        schemes.put(key, Objects.requireNonNull(handler));
    }
    /// Replaces the delegate for DELEGATE_CALLBACK.
    public void setPopupHandler(@Nullable Consumer<URI> handler) { popup = handler; }
    /// Resolves registered resources without opening a port.
    @Override public @Nullable WebResourceResponse resolveScheme(WebResourceRequest request) {
        @Nullable var handler = schemes.get(Objects.toString(request.uri().getScheme(), "").toLowerCase(Locale.ROOT));
        return handler == null ? null : handler.handle(request);
    }
    /// Publishes navigation changes.
    @Override public void onStateChanged(WebViewState value) { if (!closed) state.set(value); }
    /// Allows removal during dispatch.
    @Override public void onMessageFromJs(String channel, String payload) {
        for (var listener : List.copyOf(messages.getOrDefault(channel, List.of()))) listener.accept(payload);
    }
    /// Enforces the configured disposition.
    @Override public void onPopupRequested(URI uri) {
        switch (config.popupPolicy()) {
            case BLOCK -> {}
            case OPEN_IN_SAME_VIEW -> loadUrl(uri.toString());
            case DELEGATE_CALLBACK -> { if (popup != null) popup.accept(uri); }
        }
    }
    /// Routes pointer feedback.
    @Override public void onCursorChanged(CursorShape shape) { if (osr != null) osr.cursorShape(shape); }
    /// Routes IME placement.
    @Override public void onImeAnchorChanged(ImeAnchor value) { if (osr != null) osr.anchor = value; }
    /// Disposes the engine and application callbacks.
    @Override public void close() {
        closed = true;
        messages.clear();
        schemes.clear();
        popup = null;
        disconnect();
    }

    /// Snapshots custom schemes for engines requiring registration before creation.
    @Override public @Unmodifiable Set<String> registeredSchemes() { return Set.copyOf(schemes.keySet()); }
}
