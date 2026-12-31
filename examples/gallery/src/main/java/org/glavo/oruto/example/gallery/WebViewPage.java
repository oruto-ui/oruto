package org.glavo.oruto.example.gallery;
import org.glavo.oruto.core.toast.ToastRequest;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.webview.*;
import org.glavo.oruto.webview.spi.WebViewEngineProvider;
import org.glavo.oruto.webview.spi.WebViewPresentationMode;
import org.glavo.oruto.widgets.*;
import org.glavo.oruto.widgets.editor.DocumentSnapshot;
import org.glavo.oruto.widgets.editor.HighlightSpan;
import org.glavo.oruto.widgets.editor.TextEditorWidget;
import org.glavo.oruto.theme.*;
import java.util.*;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// A persistent Markdown document with interchangeable native and composited viewports.
@NotNullByDefault
final class WebViewPage {
    private final GalleryState state;
    private final StudioMessages m;
    private final PlatformHost host;
    private final @Nullable WebViewEngineProvider provider;
    /// Browser that produces compositable frames, when available on this host.
    private final @Nullable WebViewEngineProvider offscreen;
    /// Deterministic surface for unsupported or noninteractive hosts.
    private final DemoOSRWebViewEngine.Provider osr = new DemoOSRWebViewEngine.Provider();
    private final Signal<Boolean> nativeMode;
    private final BooleanSignal overlay = Signal.ofBoolean(false);
    private @Nullable MarkdownPreview preview;

    private WebViewPage(GalleryState state, PlatformHost host, WindowHostSession session) {
        this.state = state;
        this.host = host;
        m = state.messages();
        boolean browsers = state.interactive && session.nativeViews() != null;
        provider = browsers ? findProvider(WebViewPresentationMode.NATIVE_VIEW_HOST) : null;
        offscreen = browsers ? findProvider(WebViewPresentationMode.EXTERNAL_SURFACE_OSR) : null;
        nativeMode = Signal.of(provider != null);
    }

    /// Selects engines independently so the native and composited tabs can share a document.
    private @Nullable WebViewEngineProvider findProvider(WebViewPresentationMode mode) {
        return ServiceLoader.load(WebViewEngineProvider.class).stream().map(ServiceLoader.Provider::get)
                .filter(p -> p.presentationMode() == mode && p.isAvailable(host))
                .max(Comparator.comparingInt(WebViewEngineProvider::priority)).orElse(null);
    }

    /// Builds the embedded WebView workbench inside Hybrid & Platform without a duplicate page header.
    static WidgetSpec embed(GalleryState state, PlatformHost host, WindowHostSession session, DemoFonts fonts) {
        return new WebViewPage(state, host, session).workbench(fonts);
    }

    private WidgetSpec workbench(DemoFonts fonts) {
        var progress = Signal.computed(() -> {
            state.markdownRevision.get();
            return tasks(state.markdownDocument.snapshot());
        });
        var badges = row().children(
                Switch.of(progress, value -> GalleryComponents.staticBadge(
                        m.wvTaskProgress(value.done(), value.total()), value.done() == value.total() && value.total() > 0
                                ? GalleryComponents.Tone.POSITIVE : GalleryComponents.Tone.INFORMATIVE)),
                GalleryComponents.badge(() -> nativeMode.get() && provider != null
                        ? m.wvStatusActive(provider.id())
                        : offscreen != null ? m.wvStatusActive(offscreen.id()) : m.wvModeOsr(), GalleryComponents.Tone.NEUTRAL));
        var viewport = Switch.of(nativeMode, nativeView -> {
            if (nativeView && provider != null) {
                var p = new MarkdownPreview(provider);
                preview = p;
                return () -> p;
            }
            var p = offscreen == null ? null : new MarkdownPreview(offscreen);
            preview = p;
            return framed(() -> new OSRViewport(p));
        });
        WidgetSpec editor = () -> new MarkdownEditor(fonts);
        var split = SplitPane.of(SplitOrientation.HORIZONTAL, List.of(
                new SplitPaneItem(editor, 240, Float.POSITIVE_INFINITY, .44f, false),
                new SplitPaneItem(viewport, 280, Float.POSITIVE_INFINITY, .56f, false)));
        var horizontal = EnvironmentScope.with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB, split);
        var modeRow = row().children(
                new GalleryComponents.FilterChip(nativeMode, m.wvModeNative(), () -> selectMode(true)),
                new GalleryComponents.FilterChip(Signal.computed(() -> !nativeMode.get()), m.wvModeOsr(),
                        () -> selectMode(false)),
                Flex.grow(1f, Box.create()),
                badges);
        var body = Flex.block(modeRow, actionRow(), Flex.grow(1f, horizontal))
                .gap(10)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
        var content = Box.of(body).paddingBlock(10);
        return () -> new LensOverlayStage(content.materialize(), state.webViewLensVisible);
    }

    private static Flex row() {
        return Flex.inline().gap(8).crossAxisAlignment(CrossAxisAlignment.CENTER);
    }

    private WidgetSpec framed(WidgetSpec content) {
        return Box.of(content)
                .clipContent(true)
                .cornerRadius(14)
                .borderWidth(BorderWidth.dp(1))
                .background(Signal.computed(() -> Brush.solid(state.theme.get().palette().surface())))
                .borderColor(Signal.computed(() -> state.theme.get().palette().border()));
    }

    private static ActionButton action(String label, Runnable run) {
        return ActionButton.of(label, run).size(ControlSize.S).variant(ControlVariant.SECONDARY)
                .controlStyle(ControlStyle.OUTLINE);
    }

    private void selectMode(boolean nativeView) {
        if (nativeView && provider == null) {
            state.notifyUser(m.wvStandbyBody());
            return;
        }
        nativeMode.set(nativeView);
        if (state.webViewLensVisible.peek()) lensHint();
    }

    private void lensHint() {
        state.statusMessage.set(nativeMode.peek() ? m.wvLensNativeHint() : m.wvLensOsrHint());
    }

    private WidgetSpec actionRow() {
        var context = Switch.of(nativeMode, nativeView -> {
            var reload = action(m.wvReload(), () -> { if (preview != null) preview.reload(); });
            if (nativeView) return reload;
            var card = ToggleSwitch.controlled(m.wvOsrOverlay(), overlay, overlay::set);
            if (offscreen != null) return row().children(reload, card);
            return row().children(ToggleSwitch.controlled(m.wvOsrAnimate(), state.webViewOsrAnimating,
                    state.webViewOsrAnimating::set), action(m.wvOsrStep(), osr::step), card);
        });
        var lens = ToggleSwitch.controlled(m.wvSummonLens(), state.webViewLensVisible, on -> {
            state.webViewLensVisible.set(on);
            if (on) lensHint();
            else state.statusMessage.set("");
        });
        return row().children(action(m.wvResetMd(), state::resetMarkdownSample), context,
                Flex.grow(1f, Box.create()), lens);
    }

    @NotNullByDefault
    private record Progress(int done, int total) {}

    private static boolean task(String line) {
        return line.startsWith("- [ ] ") || line.startsWith("- [x] ") || line.startsWith("- [X] ");
    }

    /// Fenced example checklists are not interactive tasks.
    private static Progress tasks(DocumentSnapshot snapshot) {
        int done = 0, total = 0;
        boolean fenced = false;
        for (int i = 0; i < snapshot.lineCount(); i++) {
            var line = snapshot.lineText(i);
            if (line.startsWith("```")) fenced = !fenced;
            else if (!fenced && task(line)) {
                total++;
                if (line.charAt(3) != ' ') done++;
            }
        }
        return new Progress(done, total);
    }

    @NotNullByDefault
    private final class MarkdownEditor extends Component {
        private final DemoFonts fonts;
        MarkdownEditor(DemoFonts fonts) { this.fonts = fonts; }

        @Override protected Widget build(BuildContext cx) {
            var editor = new TextEditorWidget(state.markdownDocument).showLineNumbers(true);
            editor.highlighter((snapshot, index) -> highlightMarkdownLine(snapshot.lineText(index),
                    Theme.from(editor.environment()).palette()));
            editor.monospace(fonts.editorChain(state.locale.peek(), state.editorFontFamily.peek()));
            cx.scope().effect(() -> {
                state.fontCatalogRevision.get();
                var chain = fonts.editorChain(state.locale.get(), state.editorFontFamily.get());
                cx.runtime().scheduleAfterCommit(() -> {
                    if (editor.isMounted()) editor.monospace(chain);
                });
            });
            return framed(() -> editor).materialize();
        }
    }

    private static final Pattern INLINE = Pattern.compile("`[^`]+`|\\*\\*[^*]+\\*\\*|\\[[^]]+\\]\\([^)]+\\)");

    private static @Unmodifiable List<HighlightSpan> highlightMarkdownLine(String line, ThemePalette p) {
        if (line.startsWith("# ") || line.startsWith("## ") || line.startsWith("### ")) {
            return List.of(new HighlightSpan(0, line.length(), p.accent(), true, false));
        }
        if (line.startsWith("```")) return List.of(new HighlightSpan(0, line.length(), p.informative(), false, false));
        if (line.startsWith("> ")) return List.of(new HighlightSpan(0, line.length(), p.textSecondary(), false, true));
        var spans = new ArrayList<HighlightSpan>();
        if (task(line)) spans.add(new HighlightSpan(0, 5, line.charAt(3) == ' ' ? p.notice() : p.positive(), true, false));
        var matcher = INLINE.matcher(line).region(spans.isEmpty() ? 0 : 5, line.length());
        while (matcher.find()) {
            char token = line.charAt(matcher.start());
            var color = token == '[' ? p.accent() : token == '*' ? p.textPrimary() : p.informative();
            spans.add(new HighlightSpan(matcher.start(), matcher.end(), color, token == '*', false));
        }
        return List.copyOf(spans);
    }

    /// Sends the latest snapshot only after the current document has installed its bridge.
    @NotNullByDefault
    private final class MarkdownPreview extends Component {
        private final WebViewController controller;
        private boolean ready, disposed;

        MarkdownPreview(WebViewEngineProvider engine) {
            controller = new WebViewController(WebViewConfig.builder()
                    .initialURL("oruto://markdown/index.html").build(), engine);
        }

        @Override protected Widget build(BuildContext cx) {
            controller.registerSchemeHandler("oruto", request -> WebResourceResponse.html(HTML));
            var unsubscribe = controller.onMessage("md", this::receive);
            cx.scope().onDispose(() -> {
                disposed = true;
                ready = false;
                unsubscribe.run();
                controller.close();
            });
            cx.scope().effect(() -> {
                state.markdownRevision.get();
                sync(state.theme.get().appearance());
            });
            return new WebViewWidget(controller);
        }

        void reload() {
            if (disposed) return;
            ready = false;
            controller.reload();
        }

        private void sync(ThemeAppearance appearance) {
            if (!ready || disposed) return;
            controller.postMessage("theme", switch (appearance) {
                case LIGHT -> "light";
                case DARK -> "dark";
                case HIGH_CONTRAST -> "high-contrast";
            });
            controller.postMessage("markdown", state.markdownDocument.snapshot().fullText());
        }

        private void receive(String payload) {
            if (disposed) return;
            if (payload.equals("ready")) {
                ready = true;
                sync(state.theme.peek().appearance());
            } else if (ready && payload.startsWith("toggle:")) {
                int line;
                try { line = Integer.parseInt(payload.substring(7)); }
                catch (NumberFormatException ignored) { return; }
                var doc = state.markdownDocument.snapshot();
                if (line < 0 || line >= doc.lineCount()) return;
                String text = doc.lineText(line);
                if (!task(text)) return;
                int start = doc.lineStartOffset(line) + 3;
                state.markdownDocument.replace(start, start + 1, text.charAt(3) == ' ' ? "x" : " ");
            } else if (ready && payload.startsWith("copy:")) {
                var clipboard = host.queryCapability(ClipboardCapability.class);
                if (clipboard == null) {
                    state.toasts.show(ToastRequest.warning(m.wvNoClipboard()));
                    return;
                }
                try {
                    clipboard.write(DataTransfer.ofText(payload.substring(5)));
                    state.toasts.show(ToastRequest.success(m.wvCopied()));
                } catch (RuntimeException failure) {
                    state.toasts.show(ToastRequest.warning(m.wvNoClipboard()));
                }
            } else if (ready && payload.startsWith("action:")) {
                switch (payload.substring(7)) {
                    case "page/overview" -> state.page.set(GalleryState.PAGE_OVERVIEW);
                    case "page/catalog" -> state.page.set(GalleryState.PAGE_CATALOG);
                    case "page/controls", "page/design" -> state.openRoomAndTab(GalleryState.PAGE_DESIGN, GalleryState.DESIGN_TAB_FORM);
                    case "page/typography" -> state.page.set(GalleryState.PAGE_TYPOGRAPHY);
                    case "page/collections", "page/data" -> state.openRoomAndTab(GalleryState.PAGE_DATA, GalleryState.DATA_TAB_EXPLORER);
                    case "page/editor" -> state.openRoomAndTab(GalleryState.PAGE_DATA, GalleryState.DATA_TAB_EDITOR);
                    case "page/graphics" -> state.page.set(GalleryState.PAGE_GRAPHICS);
                    case "page/desktop" -> state.openRoomAndTab(GalleryState.PAGE_PLATFORM, GalleryState.PLATFORM_TAB_DESKTOP);
                    case "page/charts" -> state.openRoomAndTab(GalleryState.PAGE_DATA, GalleryState.DATA_TAB_CHARTS);
                    case "toast" -> state.toasts.show(ToastRequest.info(m.wvBridgeToast()));
                }
            }
        }
    }

    /// Places ordinary scene widgets over the captured page or the fallback animation.
    @NotNullByDefault
    private final class OSRViewport extends ContainerWidget implements FrameTicker {
        /// Only the synthetic fallback requires a separate controller and a ticker.
        private final @Nullable WebViewController fallback;
        /// Browser or fallback beneath the card.
        private final Widget surface;
        /// Optional overlay that intercepts its own pointer input.
        private final Widget card;

        /// Mounts one content source at a time.
        OSRViewport(@Nullable MarkdownPreview browser) {
            if (browser == null) {
                fallback = new WebViewController(WebViewConfig.builder().initialHTML("<title>Telemetry</title>").build(), osr);
                surface = new WebViewWidget(fallback);
            } else {
                fallback = null;
                surface = browser;
            }
            card = SwitchWidget.of(Signal.computed(overlay::get), on -> on ? buildOverlayPanel() : BoxWidget.create());
            children(surface, card);
        }

        private Widget buildOverlayPanel() {
            var title = row().children(
                    Flex.grow(1f, GalleryComponents.text(state.theme, m.wvOsrOverlayTitle(), 14, 700, false)),
                    action("×", () -> overlay.set(false)));
            var panel = Box.of(Flex.block(title,
                    GalleryComponents.text(state.theme, m.wvOsrOverlayBody(), 13, 400, true))
                    .gap(8)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH))
                    .cornerRadius(12)
                    .padding(16, 14)
                    .shadow(Signal.computed(() -> state.theme.get().metrics().elevationMd()))
                    .background(Signal.computed(() -> Brush.solid(state.theme.get().palette().surfaceElevated())))
                    .materialize();
            panel.hitTestPolicy(HitTestPolicy.OPAQUE);
            return panel;
        }

        @Override protected void onMount() {
            super.onMount();
            watchLayout(overlay::get);
            @Nullable var controller = fallback;
            if (controller == null) return;
            runtime().addTicker(mountScope(), this);
            watchPaint(state.webViewOsrAnimating::get);
            var unsubscribe = controller.onMessage("osr", message -> {
                int comma = message.indexOf(',');
                if (message.startsWith("click:") && comma > 6) {
                    state.statusMessage.set(m.wvOsrClick(Integer.parseInt(message.substring(6, comma)),
                            Integer.parseInt(message.substring(comma + 1))));
                }
            });
            mountScope().onDispose(() -> {
                unsubscribe.run();
                controller.close();
                osr.detach();
            });
        }

        @Override public boolean isActive() { return state.webViewOsrAnimating.peek() || osr.ripple(); }
        @Override public void tick(long nanos) { osr.tick(state.webViewOsrAnimating.peek()); }

        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = limits.maxWidth(), h = limits.maxHeight();
            cx.layout(surface, BoxConstraints.tightFor(w, h), false);
            cx.place(surface, 0, 0);
            var size = cx.layout(card, BoxConstraints.loose(new Size(Math.clamp(w - 36, 0, 300),
                    Math.max(0, h - 36))), false);
            cx.place(card, (w - size.width()) / 2, (h - size.height()) / 2);
            return LayoutMetrics.of(w, h);
        }
    }

    /// Only the glass child participates in dragging. All other hits reach the workbench.
    @NotNullByDefault
    private static final class LensOverlayStage extends ContainerWidget {
        private final Widget content;
        private final BooleanSignal visible;
        private final BoxWidget lens = BoxWidget.create().size(216, 96);
        private int pointer = -1;
        private float fracX = .46f, fracY = .52f, grabX, grabY;

        LensOverlayStage(Widget content, BooleanSignal visible) {
            this.content = content;
            this.visible = visible;
            lens.style(s -> s.rounded(48).borderWidth(1).borderColor(Color.argb8(0x78ffffff))
                    .set(StyleKey.OPTICAL_GLASS, Optional.of(OpticalGlassSpec.liquid(
                            3.5f, 22f, 3.6f, .86f, Color.argb8(0x1cffffff))))
                    .shadow(Shadow.outer(0, 10, 24, -2, Color.argb8(0x38050a18)))
                    .cursor(CursorShape.GRAB));
            lens.onPointer(EventPhase.AT_TARGET, this::drag);
            lens.touchSlopEnabled(false);
            children(content, lens);
        }

        @Override protected void onMount() {
            super.onMount();
            watchLayout(visible::get);
        }

        @Override protected void onUnmount() {
            pointer = -1;
            super.onUnmount();
        }

        private void drag(RoutedEventContext<PointerEvent> cx) {
            var ev = cx.event();
            var dispatcher = runtime().inputDispatcher();
            if (ev.pointerId() == pointer && (ev.action() == PointerAction.UP || ev.action() == PointerAction.CANCEL)) {
                dispatcher.releasePointerCapture(pointer);
                pointer = -1;
            } else {
                var hits = runtime().lastHitTestSnapshot();
                var stage = hits == null ? null : hits.entry(this, null);
                var glass = hits == null ? null : hits.entry(lens, null);
                if (stage == null || glass == null || !visible.peek()) return;
                var box = glass.worldBounds();
                if (ev.action() == PointerAction.DOWN && ev.button() <= 1 && pointer < 0) {
                    pointer = ev.pointerId();
                    grabX = ev.x() - box.centerX();
                    grabY = ev.y() - box.centerY();
                    dispatcher.setPointerCapture(pointer, lens, null);
                } else if (ev.action() == PointerAction.MOVE && pointer == ev.pointerId()) {
                    var b = stage.worldBounds();
                    fracX = fraction(ev.x() - grabX - b.x(), b.width(), box.width());
                    fracY = fraction(ev.y() - grabY - b.y(), b.height(), box.height());
                    markDirty(DirtyDomain.LAYOUT);
                } else return;
            }
            cx.preventDefault();
            cx.stopPropagation();
        }

        /// Preserve a reachable center even when a captured drag ends beyond the stage.
        private static float fraction(float center, float extent, float size) {
            float inset = size / 2 + 8;
            return extent <= inset * 2 ? .5f : Math.clamp(center, inset, extent - inset) / extent;
        }

        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = limits.maxWidth(), h = limits.maxHeight();
            cx.layout(content, BoxConstraints.tightFor(w, h), false);
            cx.place(content, 0, 0);
            float lw = visible.peek() ? Math.clamp(w - 16, 0, 216) : 0;
            float lh = visible.peek() ? Math.clamp(h - 16, 0, 96) : 0;
            cx.layout(lens, BoxConstraints.tightFor(lw, lh), false);
            float x = Math.clamp(w * fracX - lw / 2, 8f, Math.max(8, w - lw - 8));
            float y = Math.clamp(h * fracY - lh / 2, 8f, Math.max(8, h - lh - 8));
            cx.place(lens, visible.peek() ? x : 0, visible.peek() ? y : 0);
            return LayoutMetrics.of(w, h);
        }
    }
    /// All document content is inserted as text nodes. Only local bridge actions are executable.
    private static final String HTML = """
            <!doctype html>
            <html><head><meta charset="utf-8">
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'">
            <style>
            body { --paper:#fff; --ink:#202532; --muted:#57657a; --line:#dce2ea; --tint:#f1f5fc; --accent:#135ec7;
              margin:0; padding:24px; background:var(--paper); color:var(--ink); font:14px/1.55 system-ui,sans-serif;
              overflow-wrap:anywhere; accent-color:var(--accent); overflow-anchor:none }
            body.dark { color-scheme:dark; --paper:#1c2028; --ink:#f1f4fc; --muted:#abb9d1; --line:#384154;
              --tint:#252d3a; --accent:#8dc4ff }
            body.high-contrast { --paper:black; --ink:white; --muted:white; --line:white; --tint:black; --accent:yellow }
            h1,h2,h3 { line-height:1.25; margin:1.25em 0 .55em } h1 { font-size:23px; margin-top:0 }
            h2 { font-size:18px } h3 { font-size:16px } p,ul { margin:.55em 0 } ul { padding-left:20px }
            label { display:flex; gap:8px; align-items:baseline; cursor:pointer; padding:4px 0 }
            input:checked+span { color:var(--muted); text-decoration:line-through }
            table { border-collapse:collapse; width:100%; font-size:13px }
            th,td { border:1px solid var(--line); text-align:left; padding:6px 8px } th { background:var(--tint) }
            code,section { background:var(--tint); border-radius:5px; padding:2px 4px }
            section { border:1px solid var(--line); margin-top:16px; padding:12px; color:var(--muted) }
            pre { overflow:auto; color:var(--ink); margin:10px 0 0; font:13px/1.6 monospace }
            blockquote { margin:16px 0; padding-left:12px; border-left:3px solid var(--accent); color:var(--muted) }
            button,a { font:inherit; color:var(--accent) }
            button { cursor:pointer; background:var(--paper); padding:2px 10px; border:1px solid var(--line);
              border-radius:16px; margin:2px 0 } section button { float:right; font-size:12px }
            button:hover { border-color:var(--accent) }
            </style></head><body><main></main><script>
            const frameId = Number(window.name);
            const send = msg => window.oruto ? window.oruto.postMessage('md', msg)
              : parent.postMessage({id:frameId, channel:'md', payload:msg}, '*');
            function add(parent, tag, text) {
              const node = document.createElement(tag);
              if (text !== undefined) node.textContent = text;
              parent.append(node);
              return node;
            }
            function inline(node, value) {
              const tokens = /`([^`]+)`|\\*\\*([^*]+)\\*\\*|\\*([^*]+)\\*|~~([^~]+)~~|\\[([^\\]]+)\\]\\(([^)]+)\\)/g;
              let offset = 0;
              for (const match of value.matchAll(tokens)) {
                node.append(value.slice(offset, match.index));
                const [raw,code,bold,italic,strike,label,url] = match;
                if (label) {
                  if (url.startsWith('oruto://action/')) {
                    add(node,'button',label).onclick = () => send('action:' + url.slice('oruto://action/'.length));
                  } else {
                    const link = add(node,'a',label);
                    link.title = url;
                    if (url.startsWith('#')) link.href = url;
                  }
                } else add(node, code ? 'code' : bold ? 'strong' : italic ? 'em' : 'del', code || bold || italic || strike);
                offset = match.index + raw.length;
              }
              node.append(value.slice(offset));
            }
            function render(source) {
              const y = window.scrollY, root = document.createDocumentFragment();
              const lines = source.split(/\\r?\\n/);
              const cells = line => line.trim().replace(/^\\||\\|$/g,'').split('|').map(s => s.trim());
              for (let i = 0; i < lines.length; i++) {
                const line = lines[i];
                if (!line.trim()) continue;
                const heading = /^(#{1,3}) (.*)/.exec(line);
                if (line.startsWith('```')) {
                  const section = add(root,'section'), copy = add(section,'button','Copy');
                  add(section,'strong',line.slice(3).trim() || 'text');
                  const start = ++i;
                  while (i < lines.length && !lines[i].startsWith('```')) i++;
                  const code = lines.slice(start,i).join('\\n');
                  add(section,'pre',code);
                  copy.onclick = () => send('copy:' + code);
                } else if (heading) {
                  const title = add(root,'h'+heading[1].length);
                  inline(title,heading[2]);
                  title.id = title.textContent.trim().toLowerCase().replaceAll(' ', '-');
                }
                else if (/^- \\[[ xX]\\] /.test(line)) {
                  const label = add(root,'label'), input = add(label,'input');
                  input.type = 'checkbox'; input.checked = line[3] !== ' '; input.dataset.line = i;
                  input.onchange = () => send('toggle:' + input.dataset.line);
                  inline(add(label,'span'),line.slice(6));
                } else if (line.includes('|') && lines[i+1] && cells(lines[i+1]).every(s => /^:?-{3,}:?$/.test(s))) {
                  const table = add(root,'table');
                  const row = (s,tag) => {
                    const tr = add(table,'tr');
                    for (const cell of cells(s)) inline(add(tr,tag),cell);
                  };
                  row(line,'th'); i++;
                  while (lines[i+1]?.includes('|')) row(lines[++i],'td');
                } else if (line.startsWith('> ')) inline(add(root,'blockquote'),line.slice(2));
                else if (/^[-*] /.test(line)) {
                  const list = root.lastElementChild?.tagName === 'UL' ? root.lastElementChild : add(root,'ul');
                  inline(add(list,'li'),line.slice(2));
                } else inline(add(root,'p'),line);
              }
              document.querySelector('main').replaceChildren(root);
              window.scrollTo(0,y);
            }
            function receive({channel,payload}) {
              if (typeof payload !== 'string') return;
              if (channel === 'theme') document.body.className = payload;
              if (channel === 'markdown') render(payload);
            }
            if (window.oruto) window.addEventListener('oruto:message', event => receive(event.detail));
            else window.addEventListener('message', event => {
              if (event.source === parent && event.data?.id === frameId) receive(event.data);
            });
            send('ready');
            </script></body></html>
            """;
}
