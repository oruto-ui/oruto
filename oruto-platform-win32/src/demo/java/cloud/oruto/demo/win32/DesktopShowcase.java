package cloud.oruto.demo.win32;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.color.ColorSpace;
import cloud.oruto.base.geometry.Point;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.control.Button;
import cloud.oruto.core.control.RangeSlider;
import cloud.oruto.core.control.TextInput;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.host.PopupSession;
import cloud.oruto.core.host.RenderThreadingMode;
import cloud.oruto.core.host.WindowHostSession;
import cloud.oruto.spi.surface.TitlebarCapability;
import cloud.oruto.spi.surface.TitlebarMode;
import cloud.oruto.widgets.*;
import cloud.oruto.widgets.icon.StandardIcon;
import cloud.oruto.widgets.theme.*;
import java.util.List;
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
import cloud.oruto.image.AlphaMode;
import cloud.oruto.image.EncodeOptions;
import cloud.oruto.image.ImageCodecRegistry;
import cloud.oruto.image.ImageFormat;
import cloud.oruto.image.PixelBuffer;
import cloud.oruto.image.PixelFormat;
import cloud.oruto.platform.win32.Win32PlatformHost;
import cloud.oruto.render.cpu.ImageResourceResolver;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Gradient;
import cloud.oruto.scene.Shadow;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;
import cloud.oruto.spi.surface.PopupAnchor;
import cloud.oruto.spi.surface.PopupFlipRule;
import cloud.oruto.spi.surface.SoftwarePresentCapability;
import cloud.oruto.spi.surface.WindowSurface;
import cloud.oruto.text.TextAlign;
import java.io.IOException;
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
    /// A shared live theme for titlebar, editor and modal content.
    private final Signal<Theme> theme = Signal.of(Themes.light());
    /// Editable caption shared by the card and text field.
    private final Signal<String> title = Signal.of("Night train  \u591c\u8f66  \uD83D\uDE03");
    /// Selected interval in the one-minute preview.
    private final Signal<RangeSlider.Range> range = Signal.of(INITIAL);
    /// The single owned popup, replaced on subsequent requests.
    private @Nullable PopupSession popup;

    /// Starts a fresh editing model.
    private DesktopShowcase() {}

    /// Uses the system UI font. A preview path keeps the window hidden.
    static void run(@Nullable Path preview, boolean d3d11) throws IOException {
        show(preview, d3d11, false);
    }

    /// Exercises the complete showcase without opening an interactive window.
    static void smoke(boolean d3d11) throws IOException {
        show(null, d3d11, true);
    }

    /// Owns one showcase window, presenter and font lifetime.
    private static void show(@Nullable Path preview, boolean d3d11, boolean smoke) throws IOException {
        var tracker = new ResourceLifecycleTracker();
        var fonts = new DemoFonts(tracker);
        var env = Environment.empty().with(TextWidget.FONTS, fonts.chain);
        var resources = fonts.resources(ImageResourceResolver.EMPTY);
        try (var host = new Win32PlatformHost()) {
            var window = host.createWindow(new WindowDescriptor("Oruto  /  Clip studio", new Size(880, 704), true, true));
            @Nullable var frame = window.queryCapability(TitlebarCapability.class);
            if (frame != null) frame.setTitlebarMode(TitlebarMode.MERGED);
            var presenter = new DemoPresenter(window, resources, d3d11);
            try (var session = new WindowHostSession(host, window, new UiRuntime(), presenter,
                    tracker, RenderThreadingMode.INLINE); presenter) {
                session.setCloseHandler(host.eventLoop()::requestExit);
                session.setBackgroundColor(Color.argb8(0xffedf2fa));
                var app = new DesktopShowcase();
                session.mount(app.view(host, session, window), env.with(Theme.KEY, Theme.dynamic(app.theme)));
                if (smoke) {
                    long first = session.presentedCommitVersion();
                    session.runtime().runEventBatch(() -> app.theme.set(Themes.dark().withDensity(Density.COMPACT)));
                    session.commit();
                    if (d3d11 && !presenter.usingGpu()) throw new IllegalStateException("Showcase fell back to CPU");
                    if (first == 0 || session.presentedCommitVersion() <= first || session.runtime().lastFailure() != null) {
                        throw new IllegalStateException("Showcase did not update", session.runtime().lastFailure());
                    }
                    return;
                }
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

    /// A single editing model persists across density and theme switches.
    private Widget view(Win32PlatformHost host, WindowHostSession session, WindowSurface window) {
        var dark = ToggleSwitch.of("Dark").onChange(value -> theme.set(theme.peek()
                .withAppearance(value ? ThemeAppearance.DARK : ThemeAppearance.LIGHT)));
        var compact = ToggleSwitch.of("Compact").onChange(value -> theme.set(theme.peek()
                .withDensity(value ? Density.COMPACT : Density.COMFORTABLE)));
        var caption = Titlebar.of("Oruto    /    Clip studio")
                .bind(window.queryCapability(TitlebarCapability.class))
                .trailing(Row.create().gap(18).children(dark, compact, Box.create().width(2)))
                .onClose(host.eventLoop()::requestExit);
        var confirm = Dialog.of("Reset this clip?", TextWidget.of("Discard the edited title and restore the original range."))
                .actions("Reset", "Keep editing").onConfirm(() -> {
                    title.set("Night train  \u591c\u8f66  \uD83D\uDE03");
                    range.set(INITIAL);
                });
        var details = ActionButton.of("Selection details").variant(ControlVariant.SECONDARY)
                .controlStyle(ControlStyle.OUTLINE).leadingIcon(StandardIcon.INFO);
        details.onClick(() -> host.eventLoop().post(() -> showPopup(host, session, details)));
        var reset = ActionButton.of("Reset", confirm::open).variant(ControlVariant.NEGATIVE)
                .controlStyle(ControlStyle.QUIET);
        var input = TextInput.controlled(title, title::set).onSubmit(() ->
                host.eventLoop().post(() -> showPopup(host, session, details)));
        input.style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(theme.get().palette().surfaceSubtle()))
                .bind(StyleKey.FOREGROUND, () -> theme.get().palette().textPrimary()));
        var tools = Row.create().gap(12).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(FlexItem.grow(1).applyTo(input), reset, details);
        var selection = Row.create().children(
                        FlexItem.grow(1).applyTo(TextWidget.of("Selected range")),
                        FlexItem.grow(1).applyTo(TextWidget.bind(this::rangeLabel).textAlign(TextAlign.END)))
                .style(s -> s.fontSize(16));
        var format = Signal.of("WAV");
        var quality = Signal.of("Studio");
        var normalize = Signal.of(CheckState.CHECKED);
        var tabs = Tabs.of(List.of(TabItem.of(0, "Output", () -> Box.create().style(s -> s.paddingBlock(10))
                        .child(Row.create().gap(24).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                ComboBox.controlled(List.of("WAV", "FLAC", "MP3"), v -> v, format, format::set),
                                RadioGroup.controlled(List.of(new RadioOption<>("Studio", "Studio", false),
                                        new RadioOption<>("Standard", "Standard", false)), quality, quality::set),
                                Checkbox.controlled("Normalize", normalize, normalize::set)))),
                TabItem.of(1, "Source", () -> Box.create().style(s -> s.paddingBlock(10))
                        .child(TextWidget.of("Stereo    /    48 kHz    /    24 bit")))), 0);
        var summary = TextWidget.bind(() -> title.get() + "\n" + rangeLabel() + "\n"
                + format.get() + "    /    " + quality.get()
                + (normalize.get() == CheckState.CHECKED ? "    /    Normalized" : ""));
        var review = Dialog.of("Clip summary", summary).actions("Done", "Back");
        var actions = Row.create().gap(10).mainAxisAlignment(MainAxisAlignment.END).children(
                ActionButton.of("Select all", () -> range.set(new RangeSlider.Range(0, 60))).variant(ControlVariant.PRIMARY),
                ActionButton.of("Review clip", review::open).variant(ControlVariant.ACCENT).leadingIcon(StandardIcon.CHECK));
        var content = Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH).gap(13)
                .children(preview(), selection, RangeSlider.controlled(0, 60, 1, range, range::set),
                        TextWidget.of("Clip name"), tools, tabs, actions);
        var card = Box.create().width(704).child(content)
                .style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(theme.get().palette().surface()))
                        .bind(StyleKey.FOREGROUND, () -> theme.get().palette().textPrimary())
                        .rounded(20).paddingInline(26).paddingBlock(24).shadow(Themes.light().metrics().elevationMd()));
        var page = Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(caption, FlexItem.grow(1).applyTo(Stack.create().alignment(Alignment.CENTER).children(card)));
        var background = Box.create().child(page)
                .style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(theme.get().palette().canvas())));
        return Stack.create().children(background, confirm, review);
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
    private void showPopup(Win32PlatformHost host, WindowHostSession session, Widget owner) {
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

}
