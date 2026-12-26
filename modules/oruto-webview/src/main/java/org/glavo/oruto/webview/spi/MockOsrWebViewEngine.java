package org.glavo.oruto.webview.spi;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.gpu.GpuTextureFormat;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.ime.*;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.webview.*;
import java.lang.foreign.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/// Deterministic OSR fixture. Supports document queries and message echo without executing JavaScript.
@NotNullByDefault
@SuppressWarnings("exports")
public final class MockOsrWebViewEngine extends DocumentEngine implements OsrWebViewEngine {
    /// Explicit selection only.
    @NotNullByDefault
    public static final class Provider implements WebViewEngineProvider {
        /// Last created fixture.
        private @Nullable MockOsrWebViewEngine instance;
        /// Creates an empty fixture factory.
        public Provider() {}
        /// Test access to the attached engine.
        public MockOsrWebViewEngine engine() { return Objects.requireNonNull(instance); }
        /// Engine ID.
        @Override public String id() { return "mock-osr"; }
        /// Offscreen rendering.
        @Override public WebViewPresentationMode presentationMode() { return WebViewPresentationMode.EXTERNAL_SURFACE_OSR; }
        /// Explicit test priority.
        @Override public int priority() { return 0; }
        /// Works without a platform browser.
        @Override public boolean isAvailable(PlatformHost host) { return true; }
        /// Creates a fresh test browser.
        @Override public WebViewEngine create(WebViewConfig config, PlatformHost host, WebViewHostCallbacks callbacks) {
            return instance = new MockOsrWebViewEngine(callbacks);
        }
    }

    /// Active producer endpoint.
    private @Nullable ExternalSurfaceChannel channel;
    /// Current document.
    private String content = "";
    /// Physical viewport.
    private int width, height;
    /// Backing rows.
    private MemorySegment pixels = MemorySegment.NULL;
    /// Last key for deterministic assertions.
    private @Nullable KeyEvent key;
    /// Last composition event.
    private @Nullable ImeEvent ime;
    /// Keyboard focus state.
    private boolean focused;
    /// Last pointer position.
    private @Nullable PointerEvent pointer;

    /// Creates a deterministic page.
    public MockOsrWebViewEngine(WebViewHostCallbacks callbacks) { super(callbacks); }
    /// Current mailbox.
    public ExternalSurfaceChannel channel() { return Objects.requireNonNull(channel); }
    /// Most recent input.
    public @Nullable KeyEvent lastKey() { return key; }
    /// Most recent pointer event.
    public @Nullable PointerEvent lastPointer() { return pointer; }
    /// Most recent composition.
    public @Nullable ImeEvent lastIme() { return ime; }
    /// Input focus flag.
    public boolean focused() { return focused; }
    /// Binds the producer endpoint.
    @Override public void attach(ExternalSurfaceChannel channel) { this.channel = channel; }
    /// Updates the page.
    @Override protected void display(String url, @Nullable String html) {
        content = Objects.requireNonNullElse(html, url);
        if (width > 0) paint(0);
    }
    /// Rebuilds backing storage on viewport changes.
    @Override public void resize(float w, float h, float scale) {
        width = Math.max(1, Math.round(w * scale));
        height = Math.max(1, Math.round(h * scale));
        pixels = MemorySegment.ofArray(new int[Math.multiplyExact(width, height)]);
        paint(0);
    }
    /// Paints a moving highlight over an opaque page.
    public void paint(int phase) {
        if (width == 0 || channel == null) return;
        int start = phase == 0 ? 0 : height / 3;
        int end = phase == 0 ? height : Math.max(start + 1, height * 2 / 3);
        for (int y = start; y < end; y++) for (int x = 0; x < width; x++) {
            int stripe = (x + phase) & 255;
            int color = 0xff000000 | (60 + 130 * y / height) << 16 | (50 + stripe / 2) << 8 | (225 - stripe / 3);
            pixels.setAtIndex(ValueLayout.JAVA_INT, y * width + x, color);
        }
        channel.submitPixels(width, height, width * 4, GpuTextureFormat.RGBA8_UNORM, true, pixels,
                phase == 0 ? List.of() : List.of(new IntRect(0, start, width, end - start)));
    }
    /// Shows or hides a simulated selection menu.
    public void popup(boolean visible) {
        if (!visible) channel().clearPopup();
        else channel().submitPopupPixels(new Rect(8, 32, 120, 48), 1, 1, 4, GpuTextureFormat.RGBA8_UNORM,
                true, MemorySegment.ofArray(new int[]{0xffebe5ff}));
    }
    /// Deterministic document expressions.
    @Override public CompletableFuture<String> evaluateJs(String script) {
        return CompletableFuture.completedFuture(switch (script) {
            case "location.href", "document.URL" -> url();
            case "document.body.innerHTML" -> content;
            case "1+1", "1 + 1" -> "2";
            default -> script;
        });
    }
    /// Echoes on the originating channel.
    @Override public void postMessage(String channel, String payload) { host.onMessageFromJs(channel, payload); }
    /// Updates edit focus.
    @Override public void setFocused(boolean value) { focused = value; }
    /// Clicking opens the simulated menu.
    @Override public void sendPointerEvent(PointerEvent event) {
        pointer = event;
        host.onCursorChanged(CursorShape.TEXT);
        if (event.action() == PointerAction.DOWN) popup(true);
    }
    /// Stores key transitions.
    @Override public void sendKeyEvent(KeyEvent event) { key = event; }
    /// Publishes a deterministic insertion point.
    @Override public void sendImeEvent(ImeEvent event) {
        ime = event;
        var rect = new Rect(12 + event.text().length() * 8, 10, 1, 18);
        host.onImeAnchorChanged(new ImeAnchor(rect, rect, ImeTextOrientation.HORIZONTAL));
    }
    /// Forgets borrowed endpoints.
    @Override public void close() { channel = null; pixels = MemorySegment.NULL; super.close(); }
}
