package org.glavo.oruto.webview.spi;

import org.jetbrains.annotations.*;
import org.glavo.oruto.webview.*;
import java.net.URI;
import java.util.*;
import java.nio.charset.StandardCharsets;

/// Host-driven document history for adapters without browser chrome.
@NotNullByDefault
@SuppressWarnings("exports")
public abstract class DocumentEngine implements WebViewEngine {
    /// Application callbacks.
    protected final WebViewHostCallbacks host;
    /// One URL or inline document.
    @NotNullByDefault
    private record Page(String url, @Nullable String html) {}
    /// Navigation history.
    private final List<Page> history = new ArrayList<>();
    /// Index or -1 when empty.
    private int index = -1;

    /// Associates callbacks with one browser.
    protected DocumentEngine(WebViewHostCallbacks host) { this.host = host; }
    /// Current URL.
    protected String url() { return index < 0 ? "" : history.get(index).url; }
    /// Navigates to a new entry.
    @Override public void loadUrl(String url) { navigate(new Page(url, null)); }
    /// Loads inline markup.
    @Override public void loadHtml(String html, @Nullable String base) {
        navigate(new Page(Objects.requireNonNullElse(base, "about:blank"), html));
    }
    /// Discards forward history on new navigation.
    private void navigate(Page page) {
        history.subList(index + 1, history.size()).clear();
        history.add(page);
        index++;
        reload();
    }
    /// Resolves in-memory documents before delegating to the adapter.
    @Override public void reload() {
        if (index < 0) return;
        var page = history.get(index);
        @Nullable String html = page.html;
        if (html == null) {
            @Nullable var response = host.resolveScheme(new WebResourceRequest(URI.create(page.url)));
            if (response != null) html = new String(response.body(), StandardCharsets.UTF_8);
        }
        display(page.url, html);
        host.onStateChanged(new WebViewState(page.url, page.url, false, 1, index > 0, index + 1 < history.size()));
    }
    /// Displays the resolved entry.
    protected abstract void display(String url, @Nullable String html);
    /// Synchronous adapters have no pending load.
    @Override public void stop() {}
    /// Previous entry.
    @Override public void goBack() { if (index > 0) { index--; reload(); } }
    /// Next entry.
    @Override public void goForward() { if (index + 1 < history.size()) { index++; reload(); } }
    /// Clears retained documents.
    @Override public void close() { history.clear(); index = -1; }
}
