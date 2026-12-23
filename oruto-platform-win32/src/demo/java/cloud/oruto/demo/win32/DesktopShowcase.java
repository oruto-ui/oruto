package cloud.oruto.demo.win32;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.color.ColorSpace;
import cloud.oruto.base.geometry.Point;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.base.resource.FontResourceId;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.control.Button;
import cloud.oruto.core.control.RangeSlider;
import cloud.oruto.core.control.TextInput;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.host.PopupSession;
import cloud.oruto.core.host.RenderThreadingMode;
import cloud.oruto.core.host.WindowHostSession;
import cloud.oruto.core.style.PseudoState;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.widgets.Alignment;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.MainAxisAlignment;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.core.widgets.Stack;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.font.FontFace;
import cloud.oruto.font.GlyphOutlineScratch;
import cloud.oruto.font.GlyphOutlineSink;
import cloud.oruto.image.AlphaMode;
import cloud.oruto.image.EncodeOptions;
import cloud.oruto.image.ImageCodecRegistry;
import cloud.oruto.image.ImageFormat;
import cloud.oruto.image.PixelBuffer;
import cloud.oruto.image.PixelFormat;
import cloud.oruto.platform.win32.Win32PlatformHost;
import cloud.oruto.render.cpu.CpuSurfacePresenter;
import cloud.oruto.render.cpu.ImageResourceResolver;
import cloud.oruto.render.cpu.RenderResources;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Gradient;
import cloud.oruto.scene.PathSink;
import cloud.oruto.scene.Shadow;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.spi.resource.ResourceKey;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;
import cloud.oruto.spi.surface.PopupAnchor;
import cloud.oruto.spi.surface.PopupFlipRule;
import cloud.oruto.spi.surface.SoftwarePresentCapability;
import cloud.oruto.spi.surface.WindowSurface;
import cloud.oruto.text.FontEntry;
import cloud.oruto.text.FontFallbackChain;
import cloud.oruto.text.TextAlign;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// An editable selection over a synthetic waveform. All controls are ordinary Oruto widgets.
@NotNullByDefault
final class DesktopShowcase {
    /// Primary text and action ink.
    private static final Color INK = Color.argb8(0xff142645);
    /// Secondary label ink.
    private static final Color MUTED = Color.argb8(0xff546583);
    /// Selected samples against the gradient.
    private static final Brush SELECTED = Brush.solid(Color.argb8(0xff93ffe0));
    /// Unselected samples.
    private static final Brush DIMMED = Brush.solid(Color.argb8(0x60ffffff));
    /// Initial time window in seconds.
    private static final RangeSlider.Range INITIAL = new RangeSlider.Range(12, 45);
    /// Editable caption shared by the card and text field.
    private final Signal<String> title = Signal.of("Night train");
    /// Selected interval in the one-minute preview.
    private final Signal<RangeSlider.Range> range = Signal.of(INITIAL);
    /// The single owned popup, replaced on subsequent requests.
    private @Nullable PopupSession popup;

    /// Starts a fresh editing model.
    private DesktopShowcase() {}

    /// Uses the system UI font. A preview path keeps the window hidden.
    static void run(@Nullable Path preview) throws IOException {
        var path = Path.of(System.getenv("SystemRoot"), "Fonts", "segoeui.ttf");
        var face = FontFace.parse(MemorySegment.ofArray(Files.readAllBytes(path)));
        var id = new FontResourceId(1);
        var fonts = FontFallbackChain.of(new FontEntry(id, face));
        var env = Environment.empty().with(TextWidget.FONTS, fonts);
        var tracker = new ResourceLifecycleTracker();
        tracker.registerBorrowed(ResourceKey.of(id), () -> {});
        var scratch = new GlyphOutlineScratch();
        var resources = new RenderResources(ImageResourceResolver.EMPTY, (font, glyph, size, sink) ->
                face.emitOutline(glyph, size, true, new Outline(sink), scratch));
        var cpu = new CpuSurfacePresenter(resources);
        try (var host = new Win32PlatformHost()) {
            var window = host.createWindow(new WindowDescriptor("Oruto  /  Clip studio", new Size(736, 540), true, true));
            try (var session = new WindowHostSession(host, window, new UiRuntime(), cpu::present,
                    tracker, RenderThreadingMode.INLINE)) {
                session.setCloseHandler(host.eventLoop()::requestExit);
                session.setBackgroundColor(Color.argb8(0xffedf2fa));
                session.mount(new DesktopShowcase().view(host, session), env);
                if (preview != null) {
                    if (session.presentedCommitVersion() == 0) {
                        throw new IllegalStateException("Preview did not render", session.runtime().lastFailure());
                    }
                    savePreview(window, preview);
                    return;
                }
                window.setVisible(true);
                host.eventLoop().runLoop();
            }
        }
    }

    /// Encodes the pixels retained in the window's last presented DIB.
    private static void savePreview(WindowSurface window, Path path) throws IOException {
        var size = window.metrics().physicalSize();
        var capability = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
        try (var frame = Objects.requireNonNull(capability.acquireFrame(size.width(), size.height()));
             var pixels = PixelBuffer.wrapBorrowed(frame.pixels(), frame.width(), frame.height(),
                     frame.strideBytes(), frame.bgraOrder() ? PixelFormat.BGRA8_UNORM : PixelFormat.RGBA8_UNORM,
                     AlphaMode.OPAQUE, ColorSpace.SRGB);
             var out = Files.newOutputStream(path)) {
            ImageCodecRegistry.withBuiltins().encode(ImageFormat.PNG, pixels, EncodeOptions.defaults(), out);
        }
    }

    /// Places the preview and interactive editing tools in one centered card.
    private Widget view(Win32PlatformHost host, WindowHostSession session) {
        var details = Button.of("Selection details");
        details.onClick(() -> host.eventLoop().post(() -> showPopup(host, session, details)));
        details.style(s -> s.variant(v -> v.bg(INK)).foreground(Color.WHITE)
                .pseudo(PseudoState.HOVERED, h -> h.bg(Color.argb8(0xff3253a1))));
        var reset = Button.of("Reset", () -> {
            title.set("Night train");
            range.set(INITIAL);
        });
        reset.style(s -> s.variant(v -> v.bg(Color.argb8(0xffe9effb))).foreground(INK)
                .pseudo(PseudoState.HOVERED, h -> h.bg(Color.argb8(0xffd7e2fa))));
        var input = TextInput.controlled(title, title::set).onSubmit(() ->
                host.eventLoop().post(() -> showPopup(host, session, details)));
        var tools = Row.create().gap(12).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(FlexItem.grow(1).applyTo(input), reset, details);
        var selection = Row.create().children(
                        FlexItem.grow(1).applyTo(TextWidget.of("Selected range")),
                        FlexItem.grow(1).applyTo(TextWidget.bind(this::rangeLabel).textAlign(TextAlign.END)))
                .style(s -> s.foreground(INK).fontSize(16));
        var content = Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH).gap(14)
                .children(preview(), selection, RangeSlider.controlled(0, 60, 1, range, range::set),
                        TextWidget.of("Clip name").style(s -> s.foreground(MUTED)), tools);
        var card = Box.create().width(624).child(content)
                .style(s -> s.bg(Color.WHITE).rounded(24).paddingInline(26).paddingBlock(26)
                        .shadow(Shadow.outer(0, 9, 28, Color.argb8(0x27142c61))));
        return Stack.create().alignment(Alignment.CENTER).children(card);
    }

    /// Highlights each sample independently as the two slider thumbs move.
    private Widget preview() {
        Widget[] bars = new Widget[60];
        for (int i = 0; i < bars.length; i++) {
            int second = i;
            float height = (float) (8 + 46 * Math.abs(Math.sin(i * 0.32) * Math.cos(i * 0.83)));
            bars[i] = FlexItem.grow(1).applyTo(Box.create().height(height)
                    .style(s -> s.rounded(3).bind(StyleKey.BACKGROUND, () -> {
                        var bounds = range.get();
                        return second >= bounds.lower() && second < bounds.upper() ? SELECTED : DIMMED;
                    })));
        }
        var waveform = Row.create().crossAxisAlignment(CrossAxisAlignment.CENTER).gap(3).children(bars);
        var heading = TextWidget.bind(() -> title.get().isBlank() ? "Untitled" : title.get()).maxLines(1)
                .style(s -> s.fontSize(30).foreground(Color.WHITE));
        var label = TextWidget.of("ORUTO    /    CLIP STUDIO").letterSpacing(2)
                .style(s -> s.fontSize(11).foreground(Color.argb8(0xffb9dafe)));
        return Box.create().height(176).clipContent(true)
                .style(s -> s.bg(Gradient.linearOklab(0, 0, 560, 140,
                        Color.argb8(0xff15244a), Color.argb8(0xff5d47b8)))
                        .rounded(15).paddingBlock(20).paddingInline(22))
                .child(Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .mainAxisAlignment(MainAxisAlignment.SPACE_BETWEEN).children(label, heading, waveform));
    }

    /// Shows a snapshot of the selection anchored to the action button.
    private void showPopup(Win32PlatformHost host, WindowHostSession session, Button owner) {
        if (!owner.isMounted()) return;
        dismiss();
        var bounds = Objects.requireNonNull(owner.layoutGeometry()).snappedLogicalBounds();
        var anchor = new PopupAnchor(bounds, new Point(0, 6), PopupFlipRule.FLIP_BOTH);
        var close = Button.of("Done", () -> host.eventLoop().post(this::dismiss));
        var seconds = (int) (range.peek().upper() - range.peek().lower());
        var content = Column.create().gap(10).children(
                TextWidget.of(rangeLabel()).style(s -> s.fontSize(19).foreground(INK)),
                TextWidget.of(seconds + " seconds selected").style(s -> s.foreground(MUTED)), close);
        popup = session.openPopup(anchor, new Size(228, 136), Box.create().child(content)
                .style(s -> s.bg(Color.WHITE).paddingInline(18).paddingBlock(16)
                        .borderWidth(1).borderColor(Color.argb8(0xffcad5ec))));
    }

    /// Closes the popup outside the input dispatch that requested dismissal.
    private void dismiss() {
        if (popup != null) {
            popup.close();
            popup = null;
        }
    }

    /// Displays both bounds as timestamps.
    private String rangeLabel() {
        var r = range.get();
        return time((int) r.lower()) + "   -   " + time((int) r.upper());
    }

    /// Formats times within the one-minute clip.
    private static String time(int seconds) {
        return seconds == 60 ? "01:00" : seconds < 10 ? "00:0" + seconds : "00:" + seconds;
    }

    /// Sends scaled screen-space contours to the CPU path builder.
    @NotNullByDefault
    private record Outline(PathSink sink) implements GlyphOutlineSink {
        /// Begins a contour.
        @Override
        public void moveTo(float x, float y) {
            sink.moveTo(x, y);
        }

        /// Draws a line.
        @Override
        public void lineTo(float x, float y) {
            sink.lineTo(x, y);
        }

        /// Draws a quadratic segment.
        @Override
        public void quadTo(float cx, float cy, float x, float y) {
            sink.quadTo(cx, cy, x, y);
        }

        /// Draws a cubic segment.
        @Override
        public void cubicTo(float x1, float y1, float x2, float y2, float x, float y) {
            sink.cubicTo(x1, y1, x2, y2, x, y);
        }

        /// Closes the current contour.
        @Override
        public void closePath() {
            sink.closePath();
        }
    }
}
