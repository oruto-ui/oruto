package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.gpu.GpuTextureFormat;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.ime.ImeEvent;
import org.glavo.oruto.webview.WebViewConfig;
import org.glavo.oruto.webview.spi.*;
import java.lang.foreign.MemorySegment;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Interactive telemetry surface. Only resizing replaces the backing stores.
@NotNullByDefault
final class DemoOsrWebViewEngine extends DocumentEngine implements OsrWebViewEngine {
    /// One provider belongs to one workbench and follows viewport remounts.
    @NotNullByDefault
    static final class Provider implements WebViewEngineProvider {
        private @Nullable DemoOsrWebViewEngine engine;
        @Override public String id() { return "demo-osr"; }
        @Override public WebViewPresentationMode presentationMode() { return WebViewPresentationMode.EXTERNAL_SURFACE_OSR; }
        @Override public int priority() { return 0; }
        @Override public boolean isAvailable(PlatformHost host) { return true; }
        @Override public WebViewEngine create(WebViewConfig config, PlatformHost host, WebViewHostCallbacks callbacks) {
            return engine = new DemoOsrWebViewEngine(callbacks);
        }

        /// Drop the closed viewport, including its frame buffers, when switching modes.
        void detach() { engine = null; }

        void step() { if (engine != null) engine.paint(engine.phase + 12); }
        boolean ripple() { return engine != null && engine.ripple < 34; }
        void tick(boolean animate) {
            if (engine == null) return;
            if (ripple()) engine.ripple++;
            engine.paint(engine.phase + (animate ? 1 : 0));
        }
    }

    private @Nullable ExternalSurfaceChannel channel;
    private int[] pixels = new int[0], background = pixels;
    private MemorySegment buffer = MemorySegment.NULL;
    private int width, height, phase, cursorX, cursorY, clickX, clickY;
    private float scale = 1;
    private boolean hovered;
    private int ripple = 34;

    DemoOsrWebViewEngine(WebViewHostCallbacks host) { super(host); }

    @Override public void attach(ExternalSurfaceChannel channel) { this.channel = channel; }
    @Override protected void display(String url, @Nullable String html) { paint(phase); }

    @Override public void resize(float w, float h, float scale) {
        int x = Math.max(1, Math.round(w * scale)), y = Math.max(1, Math.round(h * scale));
        if (x == width && y == height && this.scale == scale) return;
        this.scale = scale;
        width = x;
        height = y;
        pixels = new int[Math.multiplyExact(x, y)];
        buffer = MemorySegment.ofArray(pixels);
        int grid = Math.max(1, Math.round(24 * scale));
        for (int row = 0; row < height; row++) {
            int color = mix(0xff0c1222, 0xff141e36, (float) row / height);
            Arrays.fill(pixels, row * width, (row + 1) * width, color);
            if (row % grid == 0) for (int col = grid; col < width; col += grid) {
                pixels[row * width + col] = 0xff405071;
            }
        }
        rect(0, 0, width, 30 * scale, 0xff212c43);
        disc(14 * scale, 15 * scale, 3.6f * scale, 0xffff756c);
        disc(26 * scale, 15 * scale, 3.6f * scale, 0xffffc554);
        disc(38 * scale, 15 * scale, 3.6f * scale, 0xff52d6a2);
        rect(width * .25f, 8 * scale, width * .5f, 14 * scale, 0xff10192b);
        disc(width * .25f, 15 * scale, 7 * scale, 0xff10192b);
        disc(width * .75f, 15 * scale, 7 * scale, 0xff10192b);
        for (int i = 0; i < 2; i++) {
            float top = (i == 0 ? .12f : .57f) * height;
            rect(.06f * width, top, .18f * width, 4 * scale, 0xff8da4cb);
            rect(.26f * width, top, .075f * width, 4 * scale, 0xff405574);
            for (int j = 1; j <= 5; j++) {
                rect(.06f * width, top + j * .072f * height, .88f * width, 1, 0xff253350);
            }
        }
        background = pixels.clone();
        paint(phase);
    }

    /// Draws into the same BGRA buffer for every frame at this size.
    void paint(int phase) {
        if (channel == null || width == 0) return;
        this.phase = phase;
        System.arraycopy(background, 0, pixels, 0, pixels.length);
        double t = phase * .042;
        disc(width - 16 * scale, 15 * scale, (float) (3.5 + Math.sin(t)) * scale, 0xff42efac);
        float step = .88f * width / 16;
        for (int i = 0; i < 16; i++) {
            float size = height * (float) (.19 + .08 * Math.sin(t + i * .63) + .055 * Math.cos(1.7 * t - i));
            int color = mix(0xff24e5ff, 0xff9860ff, i / 15f);
            float x = .06f * width + i * step;
            rect(x, .48f * height - size, step * .73f, size, color);
            rect(x, .48f * height - size - 5 * scale, step * .73f, 2 * scale, 0xffc9eeff);
        }
        for (int x = (int) (.06 * width); x < .94 * width; x++) {
            double a = x * 16.0 / width;
            float wave = height * (float) (.716 + .068 * Math.sin(a + t) + .028 * Math.cos(2.7 * a - t));
            int radius = (int) (scale * 5 + 1);
            for (int y = (int) wave - radius; y <= wave + radius; y++) {
                float distance = Math.abs(y - wave) / scale;
                blend(x, y, 0xff59f4d9, Math.max(1.7f - distance, .22f - .045f * distance));
            }
        }
        for (int i = 0; i < 3; i++) {
            float y = (.855f + i * .045f) * height;
            rect(.06f * width, y, .88f * width, 5 * scale, 0xff273853);
            rect(.06f * width, y, width * (float) (.64 - i * .13 + .14 * Math.sin(t + i)), 5 * scale,
                    mix(0xff37decf, 0xff8f75ff, i * .5f));
        }
        if (hovered) glow(cursorX, cursorY, 0, 70 * scale, .34f);
        if (ripple < 34) glow(clickX, clickY, (6 + ripple * 2) * scale, 3 * scale, 1 - ripple / 34f);
        if (ByteOrder.nativeOrder() == ByteOrder.BIG_ENDIAN) {
            for (int i = 0; i < pixels.length; i++) pixels[i] = Integer.reverseBytes(pixels[i]);
        }
        channel.submitPixels(width, height, width * 4, GpuTextureFormat.BGRA8_UNORM, true, buffer, List.of());
    }

    private static int mix(int a, int b, float amount) {
        int k = Math.round(256 * Math.clamp(amount, 0f, 1f));
        int rb = ((a & 0xff00ff) * (256 - k) + (b & 0xff00ff) * k) >>> 8;
        int g = ((a & 0xff00) * (256 - k) + (b & 0xff00) * k) >>> 8;
        return 0xff000000 | (rb & 0xff00ff) | (g & 0xff00);
    }

    private void blend(int x, int y, int color, float alpha) {
        if (x < 0 || y < 0 || x >= width || y >= height || alpha <= 0) return;
        int i = y * width + x;
        pixels[i] = mix(pixels[i], color, alpha);
    }

    private void rect(float x, float y, float w, float h, int color) {
        int l = Math.clamp(Math.round(x), 0, width), r = Math.clamp(Math.round(x + w), l, width);
        for (int j = Math.max(0, Math.round(y)); j < Math.min(height, Math.round(y + h)); j++) {
            Arrays.fill(pixels, j * width + l, j * width + r, color);
        }
    }

    private void disc(float x, float y, float r, int color) {
        for (int j = (int) (y - r); j <= y + r + 1; j++) {
            for (int i = (int) (x - r); i <= x + r + 1; i++) {
                blend(i, j, color, r + .5f - (float) Math.hypot(x - i, y - j));
            }
        }
    }

    private void glow(int cx, int cy, float radius, float blur, float opacity) {
        int span = (int) Math.ceil(radius + blur);
        for (int y = Math.max(0, cy - span); y <= Math.min(height - 1, cy + span); y++) {
            for (int x = Math.max(0, cx - span); x <= Math.min(width - 1, cx + span); x++) {
                float distance = (float) Math.hypot(x - cx, y - cy);
                blend(x, y, 0xff8eefff, opacity * (1 - Math.abs(distance - radius) / blur));
            }
        }
    }

    @Override public void sendPointerEvent(PointerEvent event) {
        cursorX = Math.round(event.x() * scale);
        cursorY = Math.round(event.y() * scale);
        hovered = event.action() != PointerAction.LEAVE && event.action() != PointerAction.CANCEL;
        if (event.action() == PointerAction.DOWN) {
            clickX = cursorX;
            clickY = cursorY;
            ripple = 0;
            host.onMessageFromJs("osr", "click:" + Math.round(event.x()) + "," + Math.round(event.y()));
        }
        paint(phase);
    }

    @Override public CompletableFuture<String> evaluateJs(String script) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException("No JavaScript runtime"));
    }
    @Override public void postMessage(String channel, String payload) {}
    @Override public void setFocused(boolean focused) {}
    @Override public void sendKeyEvent(KeyEvent event) {}
    @Override public void sendImeEvent(ImeEvent event) {}
    @Override public void close() {
        channel = null;
        ripple = 34;
        super.close();
    }
}
