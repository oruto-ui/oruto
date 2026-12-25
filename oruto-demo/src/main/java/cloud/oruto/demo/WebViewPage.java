package cloud.oruto.demo;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.CornerRadii;
import cloud.oruto.base.reactive.BooleanSignal;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.FrameTicker;
import cloud.oruto.core.component.BuildContext;
import cloud.oruto.core.component.Component;
import cloud.oruto.core.component.EnvironmentProvider;
import cloud.oruto.core.component.Switch;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.host.WindowHostSession;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.Flex;
import cloud.oruto.core.widgets.FlexDirection;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.scene.OpticalGlassSpec;
import cloud.oruto.scene.Shadow;
import cloud.oruto.spi.host.PlatformHost;
import cloud.oruto.text.WritingMode;
import cloud.oruto.webview.WebResourceResponse;
import cloud.oruto.webview.WebViewConfig;
import cloud.oruto.webview.WebViewController;
import cloud.oruto.webview.WebViewWidget;
import cloud.oruto.webview.spi.MockOsrWebViewEngine;
import cloud.oruto.webview.spi.WebViewEngineProvider;
import cloud.oruto.widgets.ActionButton;
import cloud.oruto.widgets.ToggleSwitch;
import cloud.oruto.widgets.theme.ControlSize;
import cloud.oruto.widgets.theme.ControlStyle;
import cloud.oruto.widgets.theme.ControlVariant;
import cloud.oruto.widgets.theme.Theme;
import cloud.oruto.widgets.theme.ThemeAppearance;
import java.util.Comparator;
import java.util.Optional;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Hybrid browser embedding page showcasing system native WebView alongside rounded offscreen OSR composition.
@NotNullByDefault
final class WebViewPage {
    /// Utility container only.
    private WebViewPage() {}

    /// Builds the WebView & Hybrid Composition exhibition page.
    static Widget build(GalleryState state, PlatformHost host, WindowHostSession session) {
        var m = state.messages();
        @Nullable WebViewEngineProvider systemProvider = findSystemProvider(host);
        boolean canEmbedNative = state.interactive && session.nativeViews() != null && systemProvider != null;

        var statusBadge = GalleryComponents.staticBadge(
                canEmbedNative ? m.wvStatusActive(systemProvider.id())
                        : systemProvider == null ? m.wvStatusUnavailable() : m.wvStatusStandby(),
                canEmbedNative ? GalleryComponents.Tone.POSITIVE
                        : systemProvider == null ? GalleryComponents.Tone.NEUTRAL : GalleryComponents.Tone.INFORMATIVE);

        return Flex.create(FlexDirection.BLOCK).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                GalleryComponents.pageHeader(m.wvTitle(), null, statusBadge),
                nativeWebViewCard(state, systemProvider, canEmbedNative),
                osrWebViewCard(state));
    }

    /// Discovers the highest-priority real platform WebView engine without opening a browser process.
    private static @Nullable WebViewEngineProvider findSystemProvider(PlatformHost host) {
        return ServiceLoader.load(WebViewEngineProvider.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(p -> !"mock-osr".equals(p.id()) && p.isAvailable(host))
                .max(Comparator.comparingInt(WebViewEngineProvider::priority))
                .orElse(null);
    }

    /// Builds the native WebView card gated safely behind interactive desktop sessions.
    private static Widget nativeWebViewCard(GalleryState state, @Nullable WebViewEngineProvider provider,
                                            boolean canEmbed) {
        var m = state.messages();
        var mounted = Signal.of(canEmbed);
        var lastMessage = Signal.of("—");

        var body = Switch.of(mounted, active -> {
            if (!active || provider == null) {
                return GalleryComponents.subtlePanel(
                        Flex.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                                GalleryComponents.text(m.wvStandbyBody(), 13f, 400, true).maxLines(3),
                                canEmbed ? ActionButton.of(m.wvMountBtn(), () -> mounted.set(true))
                                        .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL)
                                        : Box.create()));
            }
            return new NativeWebViewHost(state, provider, lastMessage, () -> mounted.set(false));
        });

        return GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.wvNativeTitle(), null,
                                GalleryComponents.badge(() -> m.wvLastMsg(lastMessage.get()), GalleryComponents.Tone.NEUTRAL)),
                        new EnvironmentProvider(Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB),
                                body)));
    }

    /// Builds the always-available offscreen OSR composition card with rounded clipping and glass overlay.
    private static Widget osrWebViewCard(GalleryState state) {
        var m = state.messages();
        var provider = new MockOsrWebViewEngine.Provider();
        var animating = Signal.ofBoolean(false);
        int[] frame = {0};

        var osrView = new WebViewWidget(WebViewConfig.builder()
                .initialHtml("<title>Oruto OSR</title>").build(), provider);

        var glassPill = Box.create().style(s -> s
                .set(StyleKey.CORNER_RADII, CornerRadii.all(999f))
                .set(StyleKey.OPTICAL_GLASS, Optional.of(OpticalGlassSpec.liquid(
                        2.0f, 22.0f, 2.8f, 0.90f, Color.argb8(0x300d1528))))
                .set(StyleKey.SHADOW, Shadow.outer(0f, 10f, 24f, -2f, Color.argb8(0x52050a18)))
                .paddingInline(20f).paddingBlock(10f))
                .child(TextWidget.of(m.wvOsrPill()).maxLines(1)
                        .style(s -> s.fontSize(13f).fontWeight(600).foreground(Color.WHITE)));

        var stage = Box.create().height(176f).clipContent(true)
                .child(new OsrOverlayStage(osrView, glassPill));
        stage.style(s -> s.rounded(16f).borderWidth(1f)
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(stage.environment()).palette().border()));

        var stepBtn = ActionButton.of(m.wvOsrStep(), () -> {
            provider.engine().paint(++frame[0] * 18);
            state.statusMessage.set(m.wvOsrFrame(frame[0]));
        }).size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE);

        var toggle = ToggleSwitch.controlled(m.wvOsrAnimate(), animating, animating::set);
        var ticker = new OsrTicker(animating, provider);

        return GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.wvOsrTitle(), null,
                                Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                                        .children(toggle, stepBtn, ticker)),
                        new EnvironmentProvider(Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB),
                                stage)));
    }

    /// Manages a mounted native system WebView controller, in-memory scheme handler, and JS bridge toolbar.
    @NotNullByDefault
    private static final class NativeWebViewHost extends Component {
        /// Shared gallery state.
        private final GalleryState state;
        /// Selected native WebView engine provider.
        private final WebViewEngineProvider provider;
        /// Signal receiving Java/JS bridge responses.
        private final Signal<String> lastMessage;
        /// Callback unmounting the native view.
        private final Runnable onUnmountRequest;

        /// Configures the native WebView container.
        NativeWebViewHost(GalleryState state, WebViewEngineProvider provider, Signal<String> lastMessage,
                          Runnable onUnmountRequest) {
            this.state = state;
            this.provider = provider;
            this.lastMessage = lastMessage;
            this.onUnmountRequest = onUnmountRequest;
        }

        /// Builds the interactive toolbar and live native browser frame.
        @Override
        protected Widget build(BuildContext cx) {
            var m = state.messages();
            var controller = new WebViewController(
                    WebViewConfig.builder().initialUrl("oruto://gallery/index.html").build(), provider);
            controller.registerSchemeHandler("oruto", request -> WebResourceResponse.html(buildBridgeHtml(
                    state.theme.peek().appearance() == ThemeAppearance.DARK)));
            var unsubscribe = controller.onMessage("gallery", payload -> {
                lastMessage.set(payload);
                state.notifyUser(m.wvLastMsg(payload));
            });
            cx.scope().onDispose(() -> {
                unsubscribe.run();
                controller.close();
            });

            var ui = cx.environment().get(Environment.UI_EXECUTOR);
            var toolbar = Flex.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                    GalleryComponents.staticBadge("oruto://gallery/index.html", GalleryComponents.Tone.INFORMATIVE),
                    ActionButton.of(m.wvReload(), controller::reload)
                            .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                    ActionButton.of(m.wvSyncTheme(), () -> {
                        boolean dark = state.theme.peek().appearance() == ThemeAppearance.DARK;
                        controller.postMessage("theme", dark ? "dark" : "light");
                    }).size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                    ActionButton.of(m.wvPingJs(), () -> controller.evaluateJs("1 + 1")
                            .whenComplete((result, failure) -> ui.execute(() -> {
                                if (!cx.scope().isDisposed()) {
                                    lastMessage.set(failure == null ? "eval(1+1) = " + result : "eval error");
                                }
                            })))
                            .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.OUTLINE),
                    FlexItem.grow(1).applyTo(Box.create()),
                    ActionButton.of(m.wvUnmountBtn(), onUnmountRequest)
                            .size(ControlSize.S).variant(ControlVariant.NEGATIVE).controlStyle(ControlStyle.QUIET));

            var webView = new WebViewWidget(controller);
            var frame = Box.create().height(296f).clipContent(true).child(webView);
            frame.style(s -> s.rounded(10f).borderWidth(1f)
                    .bind(StyleKey.BORDER_COLOR, () -> Theme.from(frame.environment()).palette().border()));

            return Flex.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(toolbar, frame);
        }

        /// Returns a self-contained zero-network HTML/CSS/JS diagnostic page styled to match Spectrum 2.
        private static String buildBridgeHtml(boolean dark) {
            String bg = dark ? "#1d2026" : "#f5f6f9";
            String card = dark ? "#2a2e37" : "#ffffff";
            String text = dark ? "#f3f5f8" : "#1c222e";
            String muted = dark ? "#adb5c4" : "#535d6e";
            String border = dark ? "#3f4654" : "#d8dee8";
            return """
                    <!doctype html>
                    <html>
                    <head>
                    <meta charset="utf-8">
                    <style>
                    :root { --bg: %s; --card: %s; --fg: %s; --muted: %s; --border: %s; }
                    body.dark { --bg: #1d2026; --card: #2a2e37; --fg: #f3f5f8; --muted: #adb5c4; --border: #3f4654; }
                    body.light { --bg: #f5f6f9; --card: #ffffff; --fg: #1c222e; --muted: #535d6e; --border: #d8dee8; }
                    body { margin: 0; padding: 24px; font-family: system-ui, sans-serif; background: var(--bg); color: var(--fg); }
                    .card { background: var(--card); border: 1px solid var(--border); border-radius: 12px; padding: 20px; }
                    h2 { margin: 0 0 6px; font-size: 18px; }
                    p { margin: 0 0 16px; color: var(--muted); font-size: 13px; }
                    button { background: #185bc9; color: #fff; border: 0; border-radius: 8px; padding: 8px 14px; font-size: 13px; cursor: pointer; margin-right: 8px; }
                    #log { margin-top: 14px; font-size: 12px; color: var(--muted); }
                    </style>
                    </head>
                    <body>
                    <div class="card">
                      <h2>In-Memory oruto:// Bridge</h2>
                      <p>Served directly from Java memory with zero local HTTP ports or bundled browser binaries.</p>
                      <button onclick="send('Hello from JavaScript')">Post to Java</button>
                      <button onclick="send('Timestamp ' + new Date().toLocaleTimeString())">Send Timestamp</button>
                      <div id="log">Waiting for Java theme sync or message...</div>
                    </div>
                    <script>
                    function send(msg) {
                      if (window.oruto) window.oruto.postMessage('gallery', msg);
                      document.getElementById('log').textContent = 'Sent: ' + msg;
                    }
                    window.addEventListener('oruto:message', e => {
                      const d = e.detail;
                      if (d.channel === 'theme') {
                        document.body.className = d.payload;
                        document.getElementById('log').textContent = 'Theme synced: ' + d.payload;
                      }
                    });
                    </script>
                    </body>
                    </html>
                    """.formatted(bg, card, text, muted, border);
        }
    }

    /// Stretches the OSR WebView surface tightly to fill the stage while centering the glass overlay pill.
    @NotNullByDefault
    private static final class OsrOverlayStage extends cloud.oruto.core.component.ContainerWidget {
        /// Underlying offscreen browser surface widget.
        private final Widget surface;
        /// Centered floating optical glass pill.
        private final Widget overlay;

        /// Places overlay above surface.
        OsrOverlayStage(Widget surface, Widget overlay) {
            this.surface = surface;
            this.overlay = overlay;
            children(surface, overlay);
        }

        /// Allocates tight bounds to the OSR view and centers the overlay pill.
        @Override
        public cloud.oruto.core.layout.LayoutMetrics measure(cloud.oruto.core.layout.LayoutContext cx,
                                                             cloud.oruto.core.layout.BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 640f;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 176f;
            cx.layout(surface, cloud.oruto.core.layout.BoxConstraints.tightFor(w, h), false);
            cx.place(surface, 0f, 0f);
            var ov = cx.layout(overlay, cloud.oruto.core.layout.BoxConstraints.loose(
                    new cloud.oruto.base.geometry.Size(w, h)), false);
            cx.place(overlay, (w - ov.width()) / 2f, (h - ov.height()) / 2f);
            return cloud.oruto.core.layout.LayoutMetrics.of(w, h);
        }
    }

    /// Lightweight ticker advancing the mock OSR WebView animation frames while toggled on.
    @NotNullByDefault
    private static final class OsrTicker extends Widget implements FrameTicker {
        /// Toggle flag enabling continuous stepping.
        private final BooleanSignal animating;
        /// Offscreen WebView fixture provider.
        private final MockOsrWebViewEngine.Provider provider;

        /// Configures the OSR ticker.
        OsrTicker(BooleanSignal animating, MockOsrWebViewEngine.Provider provider) {
            this.animating = animating;
            this.provider = provider;
            focusable(false);
        }

        /// Registers the ticker for the mount lifetime.
        @Override
        protected void onMount() {
            super.onMount();
            runtime().addTicker(mountScope(), this);
            watchPaint(animating::get);
        }

        /// Active only while continuous OSR playback is enabled.
        @Override
        public boolean isActive() {
            return animating.peek();
        }

        /// Repaints the offscreen pixel mailbox with a smooth horizontal sweep.
        @Override
        public void tick(long nanos) {
            if (!animating.peek()) return;
            provider.engine().paint((int) (nanos / 14_000_000L));
        }
    }
}
