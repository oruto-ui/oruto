package cloud.oruto.demo;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.color.ColorSpace;
import cloud.oruto.base.geometry.Point;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.control.Button;
import cloud.oruto.core.control.RangeSlider;
import cloud.oruto.core.control.TextInput;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.host.PopupSession;
import cloud.oruto.core.host.RenderThreadingMode;
import cloud.oruto.core.host.WindowHostSession;
import cloud.oruto.core.input.KeyEvent;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.widgets.Alignment;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.MainAxisAlignment;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.core.widgets.ScrollView;
import cloud.oruto.core.widgets.Stack;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.devtools.DevToolsSession;
import cloud.oruto.image.AlphaMode;
import cloud.oruto.image.EncodeOptions;
import cloud.oruto.image.ImageCodecRegistry;
import cloud.oruto.image.ImageFormat;
import cloud.oruto.image.PixelBuffer;
import cloud.oruto.image.PixelFormat;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Gradient;
import cloud.oruto.scene.Shadow;
import cloud.oruto.scene.TriangleMesh;
import cloud.oruto.scene.OpticalGlassSpec;
import cloud.oruto.spi.surface.WindowBackdrop;
import cloud.oruto.spi.surface.WindowBackdropCapability;
import cloud.oruto.spi.host.PlatformHost;
import cloud.oruto.spi.host.RemoteEndpointCapability;
import cloud.oruto.spi.surface.FramePacingConfig;
import cloud.oruto.spi.surface.FramePacingMode;
import cloud.oruto.spi.surface.RemoteGpuCapability;
import cloud.oruto.spi.surface.SurfaceLifecycleState;
import cloud.oruto.spi.host.ColorScheme;
import cloud.oruto.spi.host.SystemAppearance;
import cloud.oruto.spi.surface.HibernationCapability;
import cloud.oruto.spi.surface.HostKeyAction;
import cloud.oruto.spi.surface.HostKeyEvent;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;
import cloud.oruto.spi.surface.NativeHandleCapability;
import cloud.oruto.spi.surface.PopupAnchor;
import cloud.oruto.spi.surface.PopupFlipRule;
import cloud.oruto.spi.surface.SoftwarePresentCapability;
import cloud.oruto.spi.surface.TitlebarCapability;
import cloud.oruto.spi.surface.TitlebarMode;
import cloud.oruto.spi.surface.WindowSurface;
import cloud.oruto.text.TextAlign;
import cloud.oruto.widgets.*;
import cloud.oruto.widgets.collection.*;
import cloud.oruto.widgets.editor.*;
import cloud.oruto.widgets.icon.StandardIcon;
import cloud.oruto.widgets.theme.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// An editable selection over a synthetic waveform. All controls are ordinary Oruto widgets.
@NotNullByDefault
final class OrutoShowcase {
    /// Selected samples against the gradient.
    private static final Brush SELECTED = Brush.solid(Color.argb8(0xff93ffe0));
    /// Unselected samples.
    private static final Brush DIMMED = Brush.solid(Color.argb8(0x60ffffff));
    /// Initial time window in seconds.
    private static final RangeSlider.Range INITIAL = new RangeSlider.Range(12, 45);
    /// A shared live theme for titlebar, editor and modal content.
    private final Signal<Theme> theme = Signal.of(Themes.light());
    /// Manual selection overrides the system palette until Follow OS is selected again.
    private boolean followSystem = true;
    /// Editable caption shared by the card and text field.
    private final Signal<String> title = Signal.of("Night train  \u591c\u8f66  \uD83D\uDE03", "clip.title");
    /// Lower and upper weights control the preview label and title.
    private final Signal<RangeSlider.Range> weights = Signal.of(new RangeSlider.Range(300, 600), "clip.weights");
    /// Selected interval in the one-minute preview.
    private final Signal<RangeSlider.Range> range = Signal.of(INITIAL, "clip.range");
    /// The single owned popup, replaced on subsequent requests.
    private @Nullable PopupSession popup;

    /// Desktop tools shared across tabs.
    private final CaptureUtility utility;
    /// Visible while observers or controllers are attached.
    private final Signal<String> mirrorStatus = Signal.of("");
    /// Whether to reserve the header indicator.
    private boolean mirroring;
    /// Shared across tab switches and hot remounts.
    private OrutoShowcase(CaptureUtility utility) { this.utility = utility; }

    /// Selected showcase page.
    private final Signal<Integer> page = Signal.of(0);
    /// Preserve notes and undo history across page changes.
    private final PieceTableDocument notes = new PieceTableDocument(
            "# Night train\n\n00:12   Fade in the platform ambience.\n00:45   End on the last bell.\n");

    /// Owns one showcase window, presenter and font lifetime.
    static void show(PlatformHost host, @Nullable Path preview, String backend, String webMode,
                     boolean smoke, boolean devtools, @Nullable cloud.oruto.platform.web.WebMirrorConfig mirrorConfig) throws IOException {
        var tracker = new ResourceLifecycleTracker();
        var fonts = new DemoFonts(tracker);
        var env = Environment.empty().with(TextWidget.FONTS, fonts.chain());
        var window = host.createWindow(new WindowDescriptor("Oruto  /  Clip studio", new Size(1040, 804), true, true));
        @Nullable var frame = window.queryCapability(TitlebarCapability.class);
        if (frame != null) frame.setTitlebarMode(TitlebarMode.MERGED);
        var hal = OrutoDemoMain.gpu(preview == null ? backend : "cpu",
                window.queryCapability(NativeHandleCapability.class) != null);
        @Nullable var endpoint = host.queryCapability(RemoteEndpointCapability.class);
        boolean browser = endpoint != null && preview == null;
        boolean accelerate = browser && !webMode.equals("raster") && !backend.equals("cpu");
        @Nullable var remote = accelerate ? window.queryCapability(RemoteGpuCapability.class) : null;
        var utility = new CaptureUtility(host,window,fonts,tracker,!smoke && preview == null);
        var presenter = new DemoPresenter(window, fonts.resources(utility), hal, remote);
        var mode = browser ? RenderThreadingMode.DEDICATED_RENDER_THREAD : RenderThreadingMode.INLINE;
        var runtime = new UiRuntime();
        var app = new OrutoShowcase(utility);
        var owner = new AtomicReference<@Nullable WindowHostSession>();
        var jobs = Executors.newVirtualThreadPerTaskExecutor();
        @Nullable var tools = devtools || (!smoke && preview == null)
                ? DevToolsSession.attach(runtime, presenter,
                        () -> app.view(host, Objects.requireNonNull(owner.get()), window, jobs)) : null;
        var primary = tools == null ? presenter : tools.presenter();
        app.mirroring = mirrorConfig != null;
        try (presenter; jobs; tools; utility;
             @Nullable var mirror = mirrorConfig == null ? null : new NativeMirror(mirrorConfig, host, window, primary,
                     tracker, fonts, utility, text -> runtime.runEventBatch(() -> app.mirrorStatus.set(text)));
             var session = new WindowHostSession(host, window, runtime,
                     mirror == null ? primary : mirror, tracker, mode)) {
            presenter.session = session;
            if (mirror != null) mirror.attach(session);
            owner.set(session);
            utility.attach(session,jobs,() -> app.page.set(4));
            if (browser) System.out.println("Browser renderer: Raster PNG" +
                    (remote == null ? "" : " (awaiting WebGPU negotiation)"));
            if (remote != null) {
                remote.setRemoteGpuStateListener(() -> {
                    window.setFramePacing(remote.isRemoteGpuReady()
                            ? new FramePacingConfig(FramePacingMode.CAPPED, 120, 2) : FramePacingConfig.DEFAULT);
                    session.runtime().requestCommit(DirtyDomain.PAINT);
                    window.requestWakeup();
                });
            }
            session.setCloseHandler(host.eventLoop()::requestExit);
            session.setBackgroundColor(app.theme.peek().palette().canvas());
            var root = tools == null ? app.view(host, session, window, jobs) : tools.rootWidget();
            if (tools != null) {
                tools.setHibernateAction(() -> host.eventLoop().post(() -> {
                    @Nullable var lifecycle = window.queryCapability(HibernationCapability.class);
                    if (lifecycle != null && root.isMounted()) {
                        lifecycle.hibernate();
                        lifecycle.resume();
                    }
                }));
                tools.setOpen(devtools);
            }
            session.mount(root, env.with(Theme.KEY, Theme.dynamic(app.theme)).with(Environment.HIGH_CONTRAST, false));
            var lastBg = new Color[]{app.theme.peek().palette().canvas()};
            root.mountScope().effect(() -> {
                var next = app.theme.get().palette().canvas();
                if (!next.equals(lastBg[0])) {
                    lastBg[0] = next;
                    session.runtime().scheduleAfterCommit(() -> session.setBackgroundColor(next));
                }
            });
            if (tools != null) {
                var registry = tools.reload().registry();
                registry.register(root.mountScope(), "title", app.title::peek, app.title::set);
                registry.register(root.mountScope(), "range", app.range::peek, app.range::set);
            }
            if (smoke) {
                if (browser) WebDemoProbe.awaitPresentation(session);
                long first = session.presentedCommitVersion();
                if (tools != null) {
                    if (!tools.isOpen()) throw new IllegalStateException("Inspector did not open");
                    session.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 123, 0, null, 0, host.nanoTime()));
                    session.commit();
                    if (tools.isOpen()) throw new IllegalStateException("F12 did not close inspector");
                    session.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 'D', 0, null,
                            KeyEvent.ALT | KeyEvent.SHIFT, host.nanoTime()));
                    session.commit();
                    if (!tools.isOpen()) throw new IllegalStateException("Alt+Shift+D did not open inspector");
                    tools.triggerHotRemount();
                    session.commit();
                    if (tools.reload().reloadCount() != 1) throw new IllegalStateException("Remount failed");
                }
                session.runtime().runEventBatch(() -> app.theme.set(Themes.dark().withDensity(Density.COMPACT)));
                session.commit();
                utility.checkPreview();
                for (int tab : List.of(1, 2, 3, 4, 0)) {
                    session.runtime().runEventBatch(() -> app.page.set(tab));
                    session.commit();
                    if (session.runtime().lastFailure() != null) {
                        throw new IllegalStateException("Cannot open tab " + tab, session.runtime().lastFailure());
                    }
                }
                boolean gpu = presenter.usingGpu();
                var lifecycle = Objects.requireNonNull(window.queryCapability(HibernationCapability.class));
                lifecycle.hibernate();
                if (presenter.usingGpu()) throw new IllegalStateException("GPU retained during hibernation");
                lifecycle.resume();
                session.commit();
                if (browser) WebDemoProbe.awaitPresentation(session);
                if (session.presentedCommitVersion() != session.runtime().commitVersion()) {
                    throw new IllegalStateException("Missing presentation after resume");
                }
                if (gpu && !presenter.usingGpu()) throw new IllegalStateException("GPU did not resume");
                if (hal != null && !backend.equals("auto") && !presenter.usingGpu()) {
                    throw new IllegalStateException("Showcase fell back to CPU");
                }
                if (first == 0 || session.presentedCommitVersion() <= first || session.runtime().lastFailure() != null) {
                    throw new IllegalStateException("Showcase did not update", session.runtime().lastFailure());
                }
                if (mirror != null) mirror.smoke(host, Objects.requireNonNull(mirrorConfig).webGpuEnabled());
                if (endpoint != null && endpoint.endpointUri() != null) {
                    runBrowser(session, remote, () ->
                            WebDemoProbe.run(host, Objects.requireNonNull(endpoint.endpointUri()), accelerate));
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
            if (browser) runBrowser(session, remote, host.eventLoop()::runLoop);
            else host.eventLoop().runLoop();
        }
    }

    /// The shared presenter must drain on its owner thread before the demo releases it.
    private static void runBrowser(WindowHostSession session,
                                   @Nullable RemoteGpuCapability remote, Runnable loop) {
        try {
            loop.run();
        } finally {
            if (remote != null) remote.setRemoteGpuStateListener(null);
            session.onLifecycleChanged(SurfaceLifecycleState.HIBERNATED);
        }
    }

    /// Encodes the pixels retained in the window's last software frame.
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

    /// Preserves the selected density across OS preference changes.
    private void applySystemTheme(SystemAppearance value) {
        if (followSystem) {
            var appearance = value.highContrast() ? ThemeAppearance.HIGH_CONTRAST
                    : value.colorScheme() == ColorScheme.DARK ? ThemeAppearance.DARK : ThemeAppearance.LIGHT;
            theme.set(theme.peek().withAppearance(appearance));
        }
    }

    /// A single editing model persists across density and theme switches.
    private Widget view(PlatformHost host, WindowHostSession session, WindowSurface window, ExecutorService jobs) {
        applySystemTheme(session.systemAppearance());
        session.setAppearanceListener(this::applySystemTheme);
        var files = new NoteFiles(host, window, session, notes, page, jobs);
        session.setDropHandler(files::drop);
        String choiceLabel = followSystem ? "Follow OS" : switch (theme.peek().appearance()) {
            case LIGHT -> "Light";
            case DARK -> "Dark";
            case HIGH_CONTRAST -> "High contrast";
        };
        var appearance = ComboBox.of(List.of("Follow OS", "Light", "Dark", "High contrast"), choiceLabel)
                .onChange(choice -> {
                    followSystem = choice.equals("Follow OS");
                    if (followSystem) applySystemTheme(session.systemAppearance());
                    else theme.set(theme.peek().withAppearance(switch (choice) {
                        case "Dark" -> ThemeAppearance.DARK;
                        case "Light" -> ThemeAppearance.LIGHT;
                        default -> ThemeAppearance.HIGH_CONTRAST;
                    }));
                });
        var density = ComboBox.of(List.of(Density.values()), d -> switch (d) {
            case COMPACT -> "Compact";
            case COMFORTABLE -> "Comfortable";
            case TOUCH -> "Touch";
        }, theme.peek().density()).onChange(d -> theme.set(theme.peek().withDensity(d)));
        var switches = mirroring ? Row.create().gap(12).children(
                TextWidget.bind(mirrorStatus::get).style(s -> s.foreground(Color.argb8(0xffe04b38))),
                appearance, density) : Row.create().gap(12).children(appearance, density);
        @Nullable var capability = window.queryCapability(TitlebarCapability.class);
        var captionLabel = TextWidget.of("Oruto    /    Clip studio");
        captionLabel.style(s -> s.fontSize(18).bind(StyleKey.FOREGROUND,
                () -> Theme.from(captionLabel.environment()).palette().textPrimary()));
        Widget caption = capability == null
                ? Box.create().style(s -> s.paddingBlock(12).paddingInline(24)).child(
                        Row.create().gap(12).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                FlexItem.grow(1).applyTo(captionLabel), switches))
                : Titlebar.of("Oruto    /    Clip studio").bind(capability).trailing(switches)
                        .onClose(host.eventLoop()::requestExit);
        var confirm = Dialog.of("Reset this clip?", TextWidget.of("Discard the edited title and restore the original range."))
                .actions("Reset", "Keep editing").onConfirm(() -> {
                    title.set("Night train  \u591c\u8f66  \uD83D\uDE03");
                    range.set(INITIAL);
                });
        var format = Signal.of("WAV");
        var quality = Signal.of("Studio");
        var normalize = Signal.of(CheckState.INDETERMINATE);
        var summary = TextWidget.bind(() -> title.get() + "\n" + rangeLabel() + "\n"
                + format.get() + "    /    " + quality.get()
                + (normalize.get() == CheckState.CHECKED ? "    /    Normalized" : ""));
        var review = Dialog.of("Clip summary", summary).actions("Done", "Back");
        var sections = Tabs.controlled(List.of(TabItem.of(0, "Clip studio", () -> {
            var details = ActionButton.of("Selection details").variant(ControlVariant.SECONDARY)
                    .controlStyle(ControlStyle.OUTLINE).leadingIcon(StandardIcon.INFO);
            details.onClick(() -> host.eventLoop().post(() -> showPopup(host, session, details)));
            var reset = ActionButton.of("Reset", confirm::open).variant(ControlVariant.NEGATIVE)
                    .controlStyle(ControlStyle.QUIET);
            var input = TextInput.controlled(title, title::set)
                    .inputMode(cloud.oruto.spi.ime.ImeInputMode.SEARCH).autocorrect(false).onSubmit(() ->
                    host.eventLoop().post(() -> showPopup(host, session, details)));
            input.testTag("clip.title");
            input.style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(input.environment()).palette().surfaceSubtle()))
                    .bind(StyleKey.FOREGROUND, () -> Theme.from(input.environment()).palette().textPrimary()));
            var tools = Row.create().gap(12).crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(FlexItem.grow(1).applyTo(input), reset, details);
            var selection = Row.create().gap(12).children(
                            FlexItem.grow(1).applyTo(TextWidget.of("Selected range")),
                            FlexItem.grow(1).applyTo(TextWidget.bind(this::rangeLabel).textAlign(TextAlign.END)))
                    .style(s -> s.fontSize(16));
            var tabs = Tabs.of(List.of(TabItem.of(0, "Output", () -> Box.create().style(s -> s.paddingBlock(10))
                            .child(Row.create().gap(24).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                    ComboBox.controlled(List.of("WAV", "FLAC", "MP3"), v -> v, format, format::set),
                                    RadioGroup.controlled(List.of(new RadioOption<>("Studio", "Studio", false),
                                            new RadioOption<>("Standard", "Standard", false)), quality, quality::set),
                                    Checkbox.controlled("Normalize", normalize, normalize::set)))),
                    TabItem.of(1, "Sharing", () -> {
                        var passwordInput = TextInput.create().passwordMode(true).fixedSize(144, 32);
                        passwordInput.style(s -> s
                                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(passwordInput.environment()).palette().surfaceSubtle()))
                                .bind(StyleKey.FOREGROUND, () -> Theme.from(passwordInput.environment()).palette().textPrimary()));
                        return Box.create().style(s -> s.paddingBlock(10))
                                .child(Row.create().gap(12).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                        ToggleSwitch.of("Private link"), TextWidget.of("Password"),
                                        passwordInput,
                                        ProgressBar.of(0.6f), Spinner.create()));
                    })), 0);
            var actions = Row.create().gap(10).mainAxisAlignment(MainAxisAlignment.END).children(
                    ActionButton.of("Select all", () -> range.set(new RangeSlider.Range(0, 60))).variant(ControlVariant.PRIMARY),
                    ActionButton.of("Review clip", review::open).variant(ControlVariant.ACCENT).leadingIcon(StandardIcon.CHECK));
            var content = Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH).gap(13)
                    .children(preview(), Row.create().gap(16).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                            TextWidget.bind(() -> "Font weight  " + (int) weights.get().lower() + " / "
                                    + (int) weights.get().upper()),
                            FlexItem.grow(1).applyTo(RangeSlider.controlled(100, 900, 1, weights, weights::set))),
                            selection, RangeSlider.controlled(0, 60, 1, range, range::set),
                            TextWidget.of("Clip name"), tools, tabs, actions);
            return Box.create().width(740).child(content).style(s -> s.paddingBlock(14));
        }), TabItem.of(1, "Library", this::collections), TabItem.of(2, "Session notes", () -> editor(files)),
                TabItem.of(3, "Visual Effects", () -> effects(window)),
                TabItem.of(4, "Capture & Utility", utility::card)),
                page, page::set);
        var card = Box.create().width(792).child(sections);
        card.style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(card.environment()).palette().surface()))
                        .bind(StyleKey.FOREGROUND, () -> Theme.from(card.environment()).palette().textPrimary())
                        .bind(StyleKey.SHADOW, () -> Theme.from(card.environment()).metrics().elevationMd())
                        .borderWidth(1)
                        .bind(StyleKey.BORDER_COLOR, () -> {
                            var current = Theme.from(card.environment());
                            return current.appearance() == ThemeAppearance.HIGH_CONTRAST
                                    ? current.palette().border() : current.palette().borderSubtle();
                        })
                        .rounded(20).paddingInline(26).paddingBlock(24));
        var scrollable = ScrollView.of(Box.create().style(s -> s.paddingInline(16).paddingBlock(24))
                .child(Stack.create().alignment(Alignment.CENTER).children(card))).fitWidth(true);
        var body = Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(caption, FlexItem.grow(1).applyTo(scrollable),
                        utility.promptBar());
        var background = Box.create().child(body);
        background.style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(background.environment()).palette().canvas())));
        return Stack.create().children(background, confirm, review);
    }

    /// A bounded lattice whose outer edges stay pinned while the interior moves.
    private static TriangleMesh fluid(double phase) {
        int cols = 9, rows = 5;
        float[] xy = new float[cols*rows*2];
        int[] rgba = new int[cols*rows], indices = new int[(cols-1)*(rows-1)*6];
        int next = 0;
        for (int y = 0; y < rows; y++) for (int x = 0; x < cols; x++) {
            int p = y*cols+x;
            double angle = x*1.2+y*1.7;
            xy[p*2] = x*80 + (x == 0 || x == cols-1 ? 0 : (float)Math.sin(phase+angle)*26);
            xy[p*2+1] = y*60 + (y == 0 || y == rows-1 ? 0 : (float)Math.cos(phase-angle)*18);
            rgba[p] = switch ((x+2*y)%6) {
                case 0 -> 0xff802518;
                case 1 -> 0xffee5015;
                case 2 -> 0xffeed72a;
                case 3 -> 0xfff054b9;
                case 4 -> 0xff6c55ff;
                default -> 0xff3ea8ff;
            };
            if (x == 0 || y == 0) continue;
            indices[next++] = p-cols-1;
            indices[next++] = p-cols;
            indices[next++] = p;
            indices[next++] = p-cols-1;
            indices[next++] = p;
            indices[next++] = p-1;
        }
        return TriangleMesh.of(xy, null, rgba, indices, null, cloud.oruto.scene.ImageSampling.LINEAR,
                cloud.oruto.scene.BlendMode.SRC_OVER, 1);
    }

    /// Requests animation frames only while mounted and enabled.
    @NotNullByDefault
    private static final class Fluid extends cloud.oruto.core.widgets.MeshWidget implements cloud.oruto.core.FrameTicker {
        /// Off by default for deterministic previews.
        private boolean active;
        /// In-window OSR preview sharing the mesh animation switch.
        final cloud.oruto.webview.spi.MockOsrWebViewEngine.Provider preview =
                new cloud.oruto.webview.spi.MockOsrWebViewEngine.Provider();
        /// Snapshot published by the ticker without mutating the mounted widget tree.
        private TriangleMesh current = fluid(0);
        /// Initial still.
        Fluid() { super(fluid(0)); }
        /// Attaches the tick source to this mount.
        @Override protected void onMount() { runtime().addTicker(mountScope(), this); }
        /// Idle while disabled.
        @Override public boolean isActive() { return active; }
        /// Updates the moving vertices.
        @Override public void tick(long nanos) {
            if (active) {
                current = fluid(nanos * 1.5e-9);
                preview.engine().paint((int) (nanos / 12_000_000L));
                runtime().scheduleAfterCommit(() -> markDirty(DirtyDomain.PAINT));
            }
        }
        /// Records this frame's geometry during projection.
        @Override public void paintOverlay(cloud.oruto.scene.Canvas canvas, cloud.oruto.base.geometry.Rect area) {
            canvas.drawTriangleMesh(current);
        }
    }

    /// Live glass parameters and an independent native material selector.
    private Widget effects(WindowSurface window) {
        var mesh = new Fluid();
        var blur = Signal.of(8f);
        var bend = Signal.of(14f);
        var dispersion = Signal.of(2f);
        var glass = Box.create().size(392, 80).style(s -> s
                .set(StyleKey.CORNER_RADII, cloud.oruto.base.geometry.CornerRadii.all(40))
                .bind(StyleKey.OPTICAL_GLASS, () -> java.util.Optional.of(OpticalGlassSpec.liquid(
                        blur.get(), bend.get(), dispersion.get(), 0.7f, Color.argb8(0x38ffffff)))))
                .child(Stack.create().alignment(Alignment.CENTER).children(TextWidget.of("Optical Glass")
                        .style(s -> s.fontSize(24).foreground(Color.WHITE))));
        var embedded = Box.create().size(496, 136).clipContent(true).style(s -> s.rounded(26))
                .child(new cloud.oruto.webview.WebViewWidget(cloud.oruto.webview.WebViewConfig.builder()
                        .initialHtml("<title>Offscreen preview</title>").build(), mesh.preview));
        var canvas = Stack.create().alignment(Alignment.CENTER).children(mesh, embedded,
                TextWidget.of("ORUTO   /   FLUID").style(s -> s.fontSize(66).foreground(Color.argb8(0x99ffffff))), glass);
        @Nullable var backdrop = window.queryCapability(WindowBackdropCapability.class);
        var status = Signal.of(backdrop == null ? "Window backdrop unavailable" : "Window backdrop");
        var selector = ComboBox.of(List.of(WindowBackdrop.values()), value -> switch (value) {
            case NONE -> "None";
            case MICA -> "Mica";
            case MICA_ALT -> "Mica Alt";
            case ACRYLIC -> "Acrylic";
            case LIQUID_GLASS -> "Liquid Glass";
        }, backdrop == null ? WindowBackdrop.NONE : backdrop.backdrop()).onChange(value ->
                status.set(backdrop != null && backdrop.setBackdrop(value) ? "Window backdrop" : "Material unavailable"));
        selector.disabled(backdrop == null || !backdrop.isBackdropSupported(WindowBackdrop.ACRYLIC));
        return Box.create().style(s -> s.paddingBlock(14)).child(Column.create().gap(12).children(canvas,
                Row.create().gap(16).crossAxisAlignment(CrossAxisAlignment.CENTER).children(ToggleSwitch.of("Animate Mesh").onChange(enabled -> {
                    mesh.active = enabled;
                    mesh.markDirty(DirtyDomain.PAINT);
                }), TextWidget.bind(status::get), selector),
                parameter("Blur", blur, 32), parameter("Refraction", bend, 40), parameter("Dispersion", dispersion, 10)));
    }

    /// The highlighted interval sets the strength of an optical parameter.
    private static Widget parameter(String name, Signal<Float> value, int max) {
        return Row.create().gap(12).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(Box.create().width(160).child(TextWidget.bind(() -> name+"  "+value.get())),
                FlexItem.grow(1).applyTo(RangeSlider.of(0, max, 0.5, 0, value.peek())
                        .onChange(range -> value.set((float)(range.upper()-range.lower())))));
    }

    /// Sortable catalogue, folders and a multi-select grid over the same sample library.
    private Widget collections() {
        var clips = Signal.of(IntStream.rangeClosed(1, 5000).boxed().toList());
        var table = new VirtualTable<>(clips, id -> id, List.of(
                new TableColumn<Integer>("take", "Take", 210, 80, 300, true, Comparator.naturalOrder(),
                        (id, index) -> TextWidget.bind(() -> "Recording " + id.get())),
                new TableColumn<Integer>("duration", "Length", 145, 80, 240, true,
                        Comparator.comparingInt(id -> id % 60),
                        (id, index) -> TextWidget.bind(() -> time(id.get() % 60))),
                new TableColumn<Integer>("tempo", "Tempo", 145, 80, 240, true,
                        Comparator.comparingInt(id -> id % 90),
                        (id, index) -> TextWidget.bind(() -> (70 + id.get() % 90) + " BPM"))));
        var grid = new VirtualGrid<>(clips, id -> id, (id, index) -> {
                var tile = Box.create().child(TextWidget.bind(() -> "Take " + id.get()));
                tile.style(s -> s.paddingBlock(10).paddingInline(10).rounded(8)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(tile.environment()).palette().surfaceSubtle())));
                return tile;
        }, 110, 46, 10, 10, 0, 0, 48, new SelectionModel<>(SelectionMode.MULTIPLE));
        return Box.create().style(s -> s.paddingBlock(14)).child(Column.create().gap(16).children(TextWidget.of("5,000 recordings"),
                Row.create().gap(20).children(new VirtualTree<>(new Folders()).fixedSize(200, 260),
                        table.fixedSize(500, 260)), TextWidget.of("Select takes"), grid.fixedSize(720, 190)));
    }

    /// Sample folder hierarchy.
    @NotNullByDefault
    private static final class Folders implements TreeDataSource<String> {
        /// Top-level sound categories.
        @Override public @Unmodifiable List<String> roots() { return List.of("Field", "Studio", "Live"); }
        /// Folder paths are unique.
        @Override public String keyOf(String item) { return item; }
        /// Only categories have children.
        @Override public boolean hasChildren(String item) { return roots().contains(item); }
        /// Each category has two takes.
        @Override public @Unmodifiable List<String> childrenOf(String item) {
            return List.of(item + " A", item + " B");
        }
    }

    /// Editable production notes and an independently selectable reference.
    private Widget editor(NoteFiles files) {
        var holder = new TextEditor[1];
        var editor = new TextEditor(notes).showLineNumbers(true).highlighter((snapshot, index) -> {
            var line = snapshot.lineText(index);
            return line.startsWith("#") ? List.of(new HighlightSpan(0, line.length(),
                    Theme.from(holder[0].environment()).palette().accent(), true, false)) : List.of();
        });
        holder[0] = editor;
        return Box.create().style(s -> s.paddingBlock(14)).child(Column.create().gap(16).children(
                Row.create().gap(10).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        ActionButton.of("Open...", () -> files.choose(false)),
                        ActionButton.of("Save...", () -> files.choose(true)),
                        ActionButton.of("Undo", editor::undo), ActionButton.of("Redo", editor::redo),
                        FlexItem.grow(1).applyTo(TextWidget.bind(files::status).maxLines(1))),
                editor.fixedSize(720, 320), TextWidget.of("Session reference"),
                new SelectionRegion(Column.create().gap(6).children(
                        TextWidget.of("Night train  /  Platform 3"),
                        TextWidget.of("Stereo    /    48 kHz    /    24 bit"),
                        TextWidget.of("Select across these lines to copy session details.")))));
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
                .style(s -> s.fontSize(30).foreground(Color.WHITE)
                        .bind(StyleKey.FONT_WEIGHT, () -> (float) weights.get().upper())
                        .transition(StyleKey.FONT_WEIGHT, new cloud.oruto.core.style.TweenTransition(
                                120_000_000L, cloud.oruto.core.animation.Easing.LINEAR)));
        var label = TextWidget.of("ORUTO    /    CLIP STUDIO").letterSpacing(2)
                .style(s -> s.fontSize(11).foreground(Color.argb8(0xffb9dafe))
                        .bind(StyleKey.FONT_WEIGHT, () -> (float) weights.get().lower()));
        return Box.create().height(176).clipContent(true)
                .style(s -> s.bg(Gradient.linearOklab(0, 0, 560, 140,
                        Color.argb8(0xff15244a), Color.argb8(0xff5d47b8)))
                        .rounded(15).paddingBlock(20).paddingInline(22))
                .child(Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .mainAxisAlignment(MainAxisAlignment.SPACE_BETWEEN).children(label, heading, waveform));
    }

    /// Shows a snapshot of the selection anchored to the action button in window coordinates.
    private void showPopup(PlatformHost host, WindowHostSession session, Widget owner) {
        if (!owner.isMounted()) return;
        dismiss();
        @Nullable var hits = session.runtime().lastHitTestSnapshot();
        @Nullable var hitEntry = hits == null ? null : hits.entry(owner, null);
        var bounds = hitEntry != null ? hitEntry.worldBounds()
                : Objects.requireNonNull(owner.layoutGeometry()).snappedLogicalBounds();
        var anchor = new PopupAnchor(bounds, new Point(0, 6), PopupFlipRule.FLIP_BOTH);
        var close = Button.of("Done", () -> host.eventLoop().post(this::dismiss));
        var seconds = (int) (range.peek().upper() - range.peek().lower());
        var rate = Signal.of(48);
        var rates = ComboBox.controlled(List.of(24, 48, 96), khz -> khz + " kHz", rate, rate::set);
        var rangeText = TextWidget.of(rangeLabel());
        rangeText.style(s -> s.fontSize(19)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(rangeText.environment()).palette().textPrimary()));
        var secondsText = TextWidget.of(seconds + " seconds selected");
        secondsText.style(s -> s
                .bind(StyleKey.FOREGROUND, () -> Theme.from(secondsText.environment()).palette().textSecondary()));
        var sampleText = TextWidget.bind(() -> (rate.get() * 1000 * seconds) + " samples");
        sampleText.style(s -> s
                .bind(StyleKey.FOREGROUND, () -> Theme.from(sampleText.environment()).palette().textPrimary()));
        var content = Column.create().gap(12).children(rangeText, secondsText, rates, sampleText, close);
        var popupBox = Box.create().child(content);
        popupBox.style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(popupBox.environment()).palette().surfaceElevated()))
                .paddingInline(18).paddingBlock(16).borderWidth(1)
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(popupBox.environment()).palette().border()));
        popup = session.openPopup(anchor, new Size(248, 264), popupBox);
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
