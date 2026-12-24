package cloud.oruto.demo;
import cloud.oruto.text.WritingMode;
import cloud.oruto.core.component.EnvironmentProvider;
import cloud.oruto.core.widgets.Flex;
import cloud.oruto.core.widgets.FlexDirection;
import java.util.Locale;
import cloud.oruto.text.TextDirection;
import cloud.oruto.widgets.MenuBar;
import cloud.oruto.widgets.MenuItem;
import cloud.oruto.widgets.MenuBarMenu;
import cloud.oruto.widgets.ToastHost;

import cloud.oruto.core.focus.FocusOrigin;
import cloud.oruto.core.focus.FocusTarget;
import org.jetbrains.annotations.Unmodifiable;
import cloud.oruto.spi.font.SystemFontProvider;
import cloud.oruto.base.color.Color;
import cloud.oruto.base.color.ColorSpace;
import cloud.oruto.base.geometry.CornerRadii;
import cloud.oruto.base.geometry.Point;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.RoundedRect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.ReadableSignal;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.component.BuildContext;
import cloud.oruto.core.component.Component;
import cloud.oruto.core.component.Switch;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.control.Button;
import cloud.oruto.core.control.ControlSkin;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.host.PopupSession;
import cloud.oruto.core.host.RenderThreadingMode;
import cloud.oruto.core.host.WindowHostSession;
import cloud.oruto.core.input.KeyEvent;
import cloud.oruto.core.layout.BoxConstraints;
import cloud.oruto.core.layout.IntrinsicKind;
import cloud.oruto.core.layout.LayoutContext;
import cloud.oruto.core.layout.LayoutMetrics;
import cloud.oruto.core.style.PseudoState;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.FlexItem;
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
import cloud.oruto.platform.web.WebMirrorConfig;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import cloud.oruto.text.TextAlign;
import cloud.oruto.text.TextLayoutConstraints;
import cloud.oruto.text.TextLayoutEngine;
import cloud.oruto.text.TextLayoutResult;
import cloud.oruto.text.TextParagraph;
import cloud.oruto.text.TextStyle;
import cloud.oruto.spi.host.ColorScheme;
import cloud.oruto.spi.host.PlatformHost;
import cloud.oruto.spi.host.RemoteEndpointCapability;
import cloud.oruto.spi.host.SystemAppearance;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;
import cloud.oruto.spi.surface.FramePacingConfig;
import cloud.oruto.spi.surface.FramePacingMode;
import cloud.oruto.spi.surface.HibernationCapability;
import cloud.oruto.spi.surface.HostKeyAction;
import cloud.oruto.spi.surface.HostKeyEvent;
import cloud.oruto.spi.surface.HostPointerAction;
import cloud.oruto.spi.surface.HostPointerEvent;
import cloud.oruto.spi.surface.HostPointerKind;
import cloud.oruto.spi.surface.NativeHandleCapability;
import cloud.oruto.spi.surface.PopupAnchor;
import cloud.oruto.spi.surface.PopupFlipRule;
import cloud.oruto.spi.surface.RemoteGpuCapability;
import cloud.oruto.spi.surface.SoftwarePresentCapability;
import cloud.oruto.spi.surface.SurfaceLifecycleState;
import cloud.oruto.spi.surface.TitlebarCapability;
import cloud.oruto.spi.surface.TitlebarMode;
import cloud.oruto.spi.surface.WindowSurface;
import cloud.oruto.widgets.ActionButton;
import cloud.oruto.widgets.ComboBox;
import cloud.oruto.widgets.Dialog;
import cloud.oruto.widgets.Titlebar;
import cloud.oruto.widgets.theme.ControlSize;
import cloud.oruto.widgets.theme.ControlStyle;
import cloud.oruto.widgets.theme.ControlVariant;
import cloud.oruto.widgets.theme.Density;
import cloud.oruto.widgets.theme.Theme;
import cloud.oruto.widgets.theme.ThemeAppearance;
import cloud.oruto.widgets.theme.Themes;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Multi-pane native desktop showcase shell for Oruto Studio.
@NotNullByDefault
final class OrutoShowcase {
    /// Persistent studio state surviving page switches, theme updates, and hot remounts.
    private final StudioState state;
    /// Desktop capture, pin, tray, shortcut, and live host services.
    private final CaptureUtility utility;
    /// Active anchored details popup, replaced on subsequent invocations.
    private @Nullable PopupSession popup;

    /// Device owner shared with the session.
    private final DemoPresenter presenter;
    /// Available choices remain stable across hot remounts.
    private final @Unmodifiable List<BackendOption> options;

    /// Keeps the status label and controlled selection in agreement.
    private void reflectBackend(BackendOption option) {
        state.backendId.set(option.id());
    }

    /// Localizes presentation names without using them as selection keys.
    private String backendLabel(BackendOption option) {
        return switch (option.id()) {
            case "cpu" -> state.messages().software();
            case "raster" -> state.messages().raster();
            default -> option.label();
        };
    }

    /// Keeps native failure details available in diagnostics.
    private void reportSwitch(BackendOption requested, BackendSwitchResult result) {
        reflectBackend(result.active());
        if (result.message() == null) return;
        if (!result.switched()) System.err.println(result.message());
        state.notifyUser(result.switched() ? state.messages().switched(backendLabel(result.active()))
                : state.messages().switchFailed(backendLabel(requested)));
    }

    /// Defers the handoff until the selection popup and its event batch have closed.
    private Widget backendControl(PlatformHost host, WindowHostSession session) {
        if (options.size() == 1) {
            return StudioComponents.badge(() -> backendLabel(options.getFirst()), StudioComponents.BadgeTone.INFORMATIVE);
        }
        var selected = Signal.computed(() -> {
            String id = state.backendId.get();
            for (var option : options) if (option.id().equals(id)) return option;
            return options.getLast();
        });
        var previous = new AtomicReference<@Nullable FocusTarget>();
        var control = ComboBox.controlled(options, this::backendLabel, selected, option -> {
            var focus = session.runtime().focusManager();
            var trigger = focus.currentFocus();
            var restore = previous.getAndSet(null);
            host.eventLoop().post(() -> {
                if (session.runtime().isClosed()) return;
                var result = switchTo(session, option.id());
                session.runtime().runEventBatch(() -> {
                    reportSwitch(option, result);
                    if (restore != null && restore.widget().isMounted() && Objects.equals(trigger, focus.currentFocus())) {
                        focus.requestFocus(restore, FocusOrigin.PROGRAMMATIC);
                    }
                });
            });
        });
        control.onFocus(event -> {
            if (event.origin() == FocusOrigin.POINTER) previous.set(event.relatedTarget());
        });
        control.onBlur(event -> previous.set(null));
        return control;
    }

    /// Changes only the presenter generation, retaining the live widget tree.
    private BackendSwitchResult switchTo(WindowHostSession session, String id) {
        var result = new AtomicReference<BackendSwitchResult>();
        session.runOnPresentBarrier(() -> result.set(presenter.switchBackend(id)));
        return result.get();
    }

    /// Constructs the shell over a caller-owned desktop utility instance.
    private OrutoShowcase(StudioState state, CaptureUtility utility, DemoPresenter presenter, @Unmodifiable List<BackendOption> options) {
        this.state = state;
        this.presenter = presenter;
        this.options = options;
        this.utility = utility;
        utility.notifications = state.toasts;
    }

    /// Launches one showcase window, presenter, font lifetime, and optional DevTools or mirror session.
    static void show(PlatformHost host, @Nullable Path preview, String backend, String webMode,
                     boolean smoke, boolean devtools, @Nullable WebMirrorConfig mirrorConfig) throws IOException {
        var tracker = new ResourceLifecycleTracker();
        try (var fonts = new DemoFonts(tracker, host.queryCapability(SystemFontProvider.class))) {
            showWindow(host, preview, backend, webMode, smoke, devtools, mirrorConfig, tracker, fonts);
        }
    }

    /// Keeps mapped fonts available until all asynchronous presenters have stopped.
    private static void showWindow(PlatformHost host, @Nullable Path preview, String backend, String webMode,
                                   boolean smoke, boolean devtools, @Nullable WebMirrorConfig mirrorConfig,
                                   ResourceLifecycleTracker tracker, DemoFonts fonts) throws IOException {
        var window = host.createWindow(new WindowDescriptor("Oruto Studio", new Size(1180, 780), true, true));
        @Nullable var frame = window.queryCapability(TitlebarCapability.class);
        if (frame != null) frame.setTitlebarMode(TitlebarMode.MERGED);
        var hal = OrutoDemoMain.gpu(preview == null ? backend : "cpu",
                window.queryCapability(NativeHandleCapability.class) != null);
        @Nullable var endpoint = host.queryCapability(RemoteEndpointCapability.class);
        boolean browser = endpoint != null && preview == null;
        boolean accelerate = browser && !webMode.equals("raster") && !backend.equals("cpu");
        @Nullable var remote = accelerate ? window.queryCapability(RemoteGpuCapability.class) : null;
        var state = new StudioState();
        var utility = new CaptureUtility(host, window, fonts, tracker, !smoke && preview == null, state);
        var presenter = new DemoPresenter(window, fonts.resources(utility), hal, remote);
        var mode = browser ? RenderThreadingMode.DEDICATED_RENDER_THREAD : RenderThreadingMode.INLINE;
        var runtime = new UiRuntime();
        var app = new OrutoShowcase(state, utility, presenter, browser && remote == null
                ? List.of(BackendOption.of("raster"))
                : OrutoDemoMain.availableBackends(preview == null &&
                        window.queryCapability(NativeHandleCapability.class) != null, remote));
        var initial = app.state.messages();
        var env = Environment.empty().with(TextWidget.FONTS, fonts.chain(initial.locale()))
                .with(Environment.FONT_MANAGER, fonts.manager()).with(Environment.LOCALE, initial.locale())
                .with(Environment.WRITING_MODE, state.vertical() ? WritingMode.VERTICAL_LR : WritingMode.HORIZONTAL_TB)
                .with(Environment.TEXT_DIRECTION, initial.isRightToLeft() ? TextDirection.RTL : TextDirection.LTR);
        var owner = new AtomicReference<@Nullable WindowHostSession>();
        var toolsRef = new AtomicReference<@Nullable DevToolsSession>();
        var jobs = Executors.newVirtualThreadPerTaskExecutor();
        @Nullable var tools = devtools || (!smoke && preview == null)
                ? DevToolsSession.attach(runtime, presenter,
                        () -> app.view(host, Objects.requireNonNull(owner.get()), window, jobs, toolsRef.get())) : null;
        toolsRef.set(tools);
        var primary = tools == null ? presenter : tools.presenter();
        app.state.mirroring = mirrorConfig != null;
        app.reflectBackend(browser ? BackendOption.of("raster") : presenter.activeBackendOption());
        try (presenter; jobs; tools; utility;
             @Nullable var mirror = mirrorConfig == null ? null : new NativeMirror(mirrorConfig, host, window, primary,
                     tracker, fonts, utility, (viewers, controllers) -> runtime.runEventBatch(() -> {
                         state.viewers.set(viewers);
                         state.controllers.set(controllers);
                     }));
             var session = new WindowHostSession(host, window, runtime,
                     mirror == null ? primary : mirror, tracker, mode)) {
            presenter.session = session;
            if (mirror != null) mirror.attach(session);
            owner.set(session);
            utility.attach(session, jobs, () -> app.state.page.set(StudioState.PAGE_DESKTOP));
            if (browser) {
                System.out.println("Browser renderer: Raster PNG"
                        + (remote == null ? "" : " (awaiting WebGPU negotiation)"));
            }
            if (remote != null) {
                remote.setRemoteGpuStateListener(() -> {
                    session.runtime().requestCommit(DirtyDomain.PAINT);
                    window.requestWakeup();
                });
            }
            session.setCloseHandler(host.eventLoop()::requestExit);
            var root = tools == null ? app.view(host, session, window, jobs, null) : tools.rootWidget();
            app.state.refreshText = () -> host.eventLoop().post(() -> {
                if (!root.isMounted()) return;
                boolean lcd = app.state.lcd.peek(), hinting = app.state.hinting.peek();
                session.runOnPresentBarrier(() -> presenter.configureText(lcd, hinting));
            });
            presenter.setBackendChangeListener(option -> host.eventLoop().post(() -> {
                if (root.isMounted() && presenter.activeBackendOption().equals(option)) {
                    if (remote != null) {
                        window.setFramePacing(option.gpu()
                                ? new FramePacingConfig(FramePacingMode.CAPPED, 120, 2) : FramePacingConfig.DEFAULT);
                    }
                    runtime.runEventBatch(() -> app.reflectBackend(option));
                }
            }));
            session.setBackgroundColor(app.state.theme.peek().palette().canvas());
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
            session.mount(root, env.with(Theme.KEY, Theme.dynamic(app.state.theme))
                    .with(Environment.HIGH_CONTRAST, false));
            var focused = new boolean[]{session.isWindowFocused()};
            root.mountScope().effect(() -> {
                boolean active = root.environment().get(Environment.WINDOW_FOCUSED);
                if (active && !focused[0]) session.runtime().scheduleAfterCommit(app.state::refreshLanguage);
                focused[0] = active;
            });
            var applied = new StudioMessages[]{initial};
            root.mountScope().effect(() -> {
                var messages = app.state.messages();
                if (messages == applied[0]) return;
                applied[0] = messages;
                session.runtime().scheduleAfterCommit(() -> {
                    if (!root.isMounted()) return;
                    var language = messages.locale();
                    var chain = fonts.chain(language);
                    app.dismiss();
                    session.setLocale(language, messages.isRightToLeft() ? TextDirection.RTL : TextDirection.LTR,
                            state.vertical() ? WritingMode.VERTICAL_LR : WritingMode.HORIZONTAL_TB, chain);
                });
            });
            var lastBg = new Color[]{app.state.theme.peek().palette().canvas()};
            root.mountScope().effect(() -> {
                var next = app.state.theme.get().palette().canvas();
                if (!next.equals(lastBg[0])) {
                    lastBg[0] = next;
                    session.runtime().scheduleAfterCommit(() -> session.setBackgroundColor(next));
                }
            });
            if (tools != null) {
                app.state.registerReloadState(tools.reload().registry(), root.mountScope());
            }
            if (smoke && Boolean.getBoolean("oruto.i18nSmoke")) {
                app.checkLanguages(session);
                return;
            }
            if (smoke && Boolean.getBoolean("oruto.switchSmoke")) {
                app.checkSwitching(host, session);
                return;
            }
            if (smoke && Boolean.getBoolean("oruto.profilePlayback")) {
                profilePlayback(host, session, presenter, app.state);
                return;
            }
            if (smoke) {
                runSmoke(host, window, session, presenter, tools, app, browser, accelerate, remote, hal, backend,
                        mirror, mirrorConfig, endpoint);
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

    /// Executes automated smoke verification across inspector hot remount, all six pages, and hibernation.
    private static void runSmoke(PlatformHost host, WindowSurface window, WindowHostSession session,
                                 DemoPresenter presenter, @Nullable DevToolsSession tools, OrutoShowcase app,
                                 boolean browser, boolean accelerate, @Nullable RemoteGpuCapability remote,
                                 @Nullable cloud.oruto.spi.gpu.GpuHal hal, String backend,
                                 @Nullable NativeMirror mirror, @Nullable WebMirrorConfig mirrorConfig,
                                 @Nullable RemoteEndpointCapability endpoint) {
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
        session.runtime().runEventBatch(() -> app.state.theme.set(Themes.dark().withDensity(Density.COMPACT)));
        session.commit();
        app.utility.checkPreview();
        for (int tab : List.of(1, 2, 3, 4, 5, 0)) {
            session.runtime().runEventBatch(() -> app.state.page.set(tab));
            session.commit();
            if (session.runtime().lastFailure() != null) {
                throw new IllegalStateException("Cannot open page " + tab, session.runtime().lastFailure());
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
                    WebDemoProbe.run(host, Objects.requireNonNull(endpoint.endpointUri()), accelerate,
                            id -> host.eventLoop().post(() -> {
                                var result = app.switchTo(session, id);
                                if (!result.switched()) throw new AssertionError(result);
                            })));
        }
        if (!browser && tools == null) app.checkPlayback(host, session);
    }

    /// Exercises the mounted workspace with a deterministic playback clock across device generations.
    private void checkSwitching(PlatformHost host, WindowHostSession session) {
        var ui = session.runtime();
        var clock = new java.util.concurrent.atomic.AtomicLong(host.nanoTime());
        ui.setFrameClock(ignored -> clock.addAndGet(16_666_667L));
        ui.runEventBatch(() -> state.title.set("Edited clip"));
        session.commit();
        clickPlayback(host, session);
        var scroll = Objects.requireNonNull(ui.lastHitTestSnapshot()).entries().stream()
                .map(e -> e.widget()).filter(w -> w instanceof ScrollView).map(w -> (ScrollView) w)
                .findFirst().orElseThrow();
        scroll.scrollBy(0, 12);
        session.commit();
        var focus = Objects.requireNonNull(ui.focusManager().currentFocus());
        double offset = scroll.scrollY();
        boolean nativeGpu = options.stream().anyMatch(o -> o.id().equals("d3d11"));
        if (nativeGpu && !presenter.usingGpu()) throw new AssertionError("Missing initial D3D11 frame");
        var choices = new java.util.ArrayList<>(List.of("unknown", "cpu"));
        if (nativeGpu) {
            choices.add("d3d11");
            if (options.stream().anyMatch(o -> o.id().equals("vulkan"))) {
                choices.addAll(List.of("vulkan", "cpu", "d3d11", "vulkan"));
            }
        }
        choices.add("unknown");
        for (var id : choices) {
            long version = session.presentedCommitVersion();
            float playhead = state.playhead.peek();
            String previous = presenter.activeBackendId();
            String expected = id.equals("unknown") ? previous : id;
            var result = switchTo(session, id);
            if (!expected.equals(result.active().id()) || result.switched() == previous.equals(expected)
                    || id.equals("unknown") && result.message() == null) throw new AssertionError(result);
            session.commit();
            if (session.presentedCommitVersion() <= version || presenter.usingGpu() != result.active().gpu()
                    || !state.title.peek().equals("Edited clip") || !state.playing.peek()
                    || state.playhead.peek() <= playhead || state.page.peek() != StudioState.PAGE_STUDIO
                    || !focus.equals(ui.focusManager().currentFocus()) || offset != scroll.scrollY()) {
                throw new AssertionError("Workspace changed during " + result);
            }
            System.out.println("Verified backend " + expected);
        }
        ui.runEventBatch(() -> {
            state.playing.set(false);
            state.notes.insert(0, "Unsaved draft");
        });
        var draft = state.notes.snapshot();
        for (int page : List.of(StudioState.PAGE_NOTES, StudioState.PAGE_GRAPHICS)) {
            ui.runEventBatch(() -> state.page.set(page));
            session.commit();
            long before = session.presentedCommitVersion();
            String id = nativeGpu && page == StudioState.PAGE_GRAPHICS ? "d3d11" : "cpu";
            var result = switchTo(session, id);
            session.commit();
            if (!id.equals(presenter.activeBackendId()) || state.page.peek() != page
                    || state.notes.snapshot() != draft || session.presentedCommitVersion() <= before
                    || ui.lastFailure() != null) {
                throw new AssertionError("Page handoff failed: " + result, ui.lastFailure());
            }
        }
    }

    /// Drives the hidden studio through two complete presses with animation frames between them.
    private void checkPlayback(PlatformHost host, WindowHostSession session) {
        var ui = session.runtime();
        float start = state.playhead.peek();
        var clock = new java.util.concurrent.atomic.AtomicLong(host.nanoTime());
        ui.setFrameClock(ignored -> clock.addAndGet(16_666_667L));
        try {
            clickPlayback(host, session);
            session.commit();
            session.commit();
            if (!state.playing.peek() || state.playhead.peek() <= start) {
                throw new IllegalStateException("Play did not advance the waveform");
            }
            clickPlayback(host, session);
            if (state.playing.peek()) throw new IllegalStateException("Pause did not stop playback");
        } finally {
            ui.setFrameClock(null);
        }
    }

    /// Rechecks the live button bounds and pointer ownership on each press.
    private static void clickPlayback(PlatformHost host, WindowHostSession session) {
        var ui = session.runtime();
        var button = Objects.requireNonNull(ui.lastHitTestSnapshot()).entries().stream()
                .filter(e -> e.widget() instanceof ActionButton b && "clip.playback".equals(b.testTag()))
                .findFirst().orElseThrow();
        var bounds = button.worldBounds();
        for (var action : List.of(HostPointerAction.DOWN, HostPointerAction.UP)) {
            boolean down = action == HostPointerAction.DOWN;
            session.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, action,
                    bounds.centerX(), bounds.centerY(), 0, 0, 1, down ? 1 : 0, 0, host.nanoTime()));
            session.commit();
            var target = ui.inputDispatcher().capturedTarget(1);
            if (down ? target == null || target.widget() != button.widget() : target != null) {
                throw new IllegalStateException("Incorrect Play / Pause pointer capture after " + action);
            }
        }
    }

    /// Drains the remote browser presenter on its owning thread before releasing resources.
    private static void runBrowser(WindowHostSession session,
                                   @Nullable RemoteGpuCapability remote, Runnable loop) {
        try {
            loop.run();
        } finally {
            if (remote != null) remote.setRemoteGpuStateListener(null);
            session.onLifecycleChanged(SurfaceLifecycleState.HIBERNATED);
        }
    }

    /// Encodes the retained pixels of the window's latest software frame as a PNG file.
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

    /// Preserves the chosen density across operating-system appearance changes.
    private void applySystemTheme(SystemAppearance value) {
        if (state.followSystem) {
            var appearance = value.highContrast() ? ThemeAppearance.HIGH_CONTRAST
                    : value.colorScheme() == ColorScheme.DARK ? ThemeAppearance.DARK : ThemeAppearance.LIGHT;
            state.theme.set(state.theme.peek().withAppearance(appearance));
        }
    }

    /// Builds the responsive top-bar, navigation rail, scrollable workspace, status bar, and dialogs.
    private Widget view(PlatformHost host, WindowHostSession session, WindowSurface window,
                        ExecutorService jobs, @Nullable DevToolsSession tools) {
        applySystemTheme(session.systemAppearance());
        session.setAppearanceListener(this::applySystemTheme);
        var files = new NoteFiles(host, window, session, state.notes, state.page, StudioState.PAGE_NOTES, jobs, state);
        session.setDropHandler(files::drop);

        return ToastHost.of(state.toasts, Switch.of(state.locale,
                locale -> localizedView(host, session, window, files, tools, StudioMessages.forLocale(locale))));
    }

    /// Rebuilds immutable menus, dialogs and labels while retaining the session and editor models.
    private Widget localizedView(PlatformHost host, WindowHostSession session, WindowSurface window,
                                 NoteFiles files, @Nullable DevToolsSession tools, StudioMessages m) {
        var confirmReset = Dialog.of(m.resetQuestion(),
                        TextWidget.of(m.resetPrompt()))
                .actions(m.reset(), m.keepEditing()).autoFocusCancel(true)
                .onConfirm(state::resetClip);

        var exportSummary = TextWidget.bind(() -> state.title.get() + "\n"
                + state.rangeLabel() + "\n"
                + state.format.get() + "  /  " + StudioWorkspacePage.qualityLabel(state.quality.get(), m)
                + (state.normalize.get() == cloud.oruto.widgets.CheckState.CHECKED ? "  /  " + m.normalized() : "")
                + "  /  " + state.messages().gain(state.gainDb.get()));
        var exportDialog = Dialog.of(m.exportSummary(), exportSummary).actions(m.done(), m.back())
                .onConfirm(() -> state.notifyUser(m.exportConfirmed()));

        var controls = headerControls(session, tools, m);
        var header = buildHeader(host, window, state.vertical() ? Box.create() : controls);
        var rail = buildRail(host, session);

        var workspace = Switch.of(state.page, current -> {
            var content = switch (current) {
                case StudioState.PAGE_CONTROLS -> ControlsGalleryPage.build(state);
                case StudioState.PAGE_LIBRARY -> LibraryPage.build(state);
                case StudioState.PAGE_NOTES -> NotesEditorPage.build(state, files);
                case StudioState.PAGE_GRAPHICS -> GraphicsLabPage.build(state, window);
                case StudioState.PAGE_DESKTOP -> utility.card();
                default -> StudioWorkspacePage.build(state, confirmReset::open, exportDialog::open,
                        owner -> host.eventLoop().post(() -> showPopup(host, session, owner)));
            };
            var scroll = ScrollView.of(Box.create().style(s -> s.paddingInline(22).paddingBlock(18)).child(content));
            return state.vertical() && current == StudioState.PAGE_STUDIO ? scroll.fitHeight(true) : scroll.fitWidth(true);
        });

        var menus = MenuBar.of(List.of(
                new MenuBarMenu(m.menuFile(), List.of(MenuItem.of(m.resetClip(), confirmReset::open),
                        MenuItem.of(m.exportSummary(), exportDialog::open))),
                new MenuBarMenu(m.menuEdit(), List.of(MenuItem.of(m.insertCue(), state::insertCueInNotes))),
                new MenuBarMenu(m.menuView(), List.of(
                        MenuItem.submenu(m.language(), List.of(
                                MenuItem.of(m.automatic(), () -> state.selectLanguage(null)),
                                MenuItem.separator(),
                                MenuItem.of("English", () -> state.selectLanguage(Locale.ENGLISH)),
                                MenuItem.of("简体中文", () -> state.selectLanguage(Locale.SIMPLIFIED_CHINESE)),
                                MenuItem.of("日本語", () -> state.selectLanguage(Locale.JAPANESE)),
                                MenuItem.of("ᠮᠣᠩᠭᠣᠯ ᠪᠢᠴᠢᠭ", () -> state.selectLanguage(Locale.forLanguageTag("mn-Mong"))),
                                MenuItem.of("العربية", () -> state.selectLanguage(Locale.forLanguageTag("ar"))))),
                        MenuItem.of(m.studio(), () -> state.page.set(StudioState.PAGE_STUDIO)),
                        MenuItem.submenu(m.menuWorkspace(), List.of(
                                MenuItem.of(m.notes(), () -> state.page.set(StudioState.PAGE_NOTES)),
                                MenuItem.of(m.graphics(), () -> state.page.set(StudioState.PAGE_GRAPHICS)))))),
                new MenuBarMenu(m.renderer(), options.stream().map(option -> MenuItem.of(backendLabel(option),
                        () -> host.eventLoop().post(() -> {
                            if (session.runtime().isClosed()) return;
                            var result = switchTo(session, option.id());
                            session.runtime().runEventBatch(() -> reportSwitch(option, result));
                        }))).toList()),
                new MenuBarMenu(m.help(), List.of(MenuItem.of(m.gallery(),
                        () -> state.page.set(StudioState.PAGE_CONTROLS))))));
        var body = Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH);
        if (state.vertical()) {
            var center = Row.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(menus, controls, rail, StudioComponents.divider(true), FlexItem.grow(1).applyTo(workspace),
                            StudioComponents.divider(true), buildStatusBar());
            var title = new EnvironmentProvider(Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB),
                    header);
            body.children(title, FlexItem.grow(1).applyTo(center), utility.promptBar());
        } else {
            var center = Flex.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(rail, StudioComponents.divider(true), FlexItem.grow(1).applyTo(workspace));
            body.children(header, menus, StudioComponents.divider(false), FlexItem.grow(1).applyTo(center),
                    StudioComponents.divider(false), buildStatusBar(), utility.promptBar());
        }

        body.onNavigation(cx -> {
            if (cx.isDefaultPrevented()) return;
            int step = switch (cx.event().action()) {
                case PAGE_PREV -> -1;
                case PAGE_NEXT -> 1;
                default -> 0;
            };
            if (step == 0) return;
            int next = Math.floorMod(state.page.peek() + step, StudioState.PAGE_COUNT);
            state.page.set(next);
            cx.preventDefault();
            cx.stopPropagation();
        });

        var canvas = Box.create().child(body);
        canvas.style(s -> s.bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Theme.from(canvas.environment()).palette().canvas())));
        return Stack.create().children(canvas, confirmReset, exportDialog);
    }

    /// Uses stable theme identifiers independent of the translated labels.
    private Widget headerControls(WindowHostSession session, @Nullable DevToolsSession tools, StudioMessages m) {
        var names = List.of(m.followSystem(), m.light(), m.dark(), m.highContrast());
        int current = state.followSystem ? 0 : switch (state.theme.peek().appearance()) {
            case LIGHT -> 1;
            case DARK -> 2;
            case HIGH_CONTRAST -> 3;
        };
        var appearance = ComboBox.of(List.of(0, 1, 2, 3), names::get, current).onChange(choice -> {
            state.followSystem = choice == 0;
            if (state.followSystem) applySystemTheme(session.systemAppearance());
            else state.theme.set(state.theme.peek().withAppearance(switch (choice) {
                case 1 -> ThemeAppearance.LIGHT;
                case 2 -> ThemeAppearance.DARK;
                default -> ThemeAppearance.HIGH_CONTRAST;
            }));
        });
        var densitySignal = Signal.computed(() -> state.theme.get().density());
        var density = ComboBox.controlled(List.of(Density.values()), d -> switch (d) {
            case COMPACT -> m.compact();
            case COMFORTABLE -> m.comfortable();
            case TOUCH -> m.touch();
        }, densitySignal, d -> state.theme.set(state.theme.peek().withDensity(d)));

        var controls = new java.util.ArrayList<Widget>();
        if (state.mirroring) {
            controls.add(TextWidget.bind(() -> {
                int viewers = state.viewers.get(), controllers = state.controllers.get();
                return viewers + controllers == 0 ? "" : m.mirror(viewers, controllers);
            }).maxLines(1)
                    .style(s -> s.fontSize(12f).foreground(Color.argb8(0xffe04b38))));
        }
        controls.add(appearance);
        controls.add(density);
        if (tools != null) {
            controls.add(ActionButton.of(m.inspector(), () -> tools.setOpen(!tools.isOpen()))
                    .size(ControlSize.S)
                    .variant(ControlVariant.SECONDARY)
                    .controlStyle(ControlStyle.OUTLINE));
        }
        return Flex.create(FlexDirection.INLINE).gap(8).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(controls.toArray(Widget[]::new));
    }

    /// Keeps the window caption and native hit zones in physical screen coordinates.
    private Widget buildHeader(PlatformHost host, WindowSurface window, Widget trailing) {
        @Nullable var capability = window.queryCapability(TitlebarCapability.class);
        if (capability != null) {
            return Titlebar.of("Oruto Studio").bind(capability).trailing(trailing)
                    .onClose(host.eventLoop()::requestExit);
        }

        var brand = TextWidget.of("Oruto Studio").maxLines(1);
        brand.style(s -> s.fontSize(15f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(brand.environment()).palette().textPrimary()));
        var bar = Box.create().child(Row.create().gap(12).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                StudioComponents.brandEmblem(24),
                FlexItem.grow(1).applyTo(brand),
                trailing));
        bar.style(s -> s.paddingInline(18).paddingBlock(10)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(bar.environment()).palette().surface())));
        return bar;
    }

    /// Builds the left navigation rail with brand emblem, six pages, and runtime status badge.
    private Widget buildRail(PlatformHost host, WindowHostSession session) {
        var nav = Column.create().gap(4).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                navButton(StudioState.PAGE_STUDIO, StudioMessages::studio),
                navButton(StudioState.PAGE_CONTROLS, StudioMessages::controls),
                navButton(StudioState.PAGE_LIBRARY, StudioMessages::library),
                navButton(StudioState.PAGE_NOTES, StudioMessages::notes),
                navButton(StudioState.PAGE_GRAPHICS, StudioMessages::graphics),
                navButton(StudioState.PAGE_DESKTOP, StudioMessages::desktop));

        var sectionCaption = TextWidget.bind(() -> state.messages().workspace()).maxLines(1);
        sectionCaption.style(s -> s.fontSize(10.5f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(sectionCaption.environment()).palette().textSecondary()));

        var footerHint = TextWidget.bind(() -> state.messages().devTools()).maxLines(1);
        footerHint.style(s -> s.fontSize(11f)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(footerHint.environment()).palette().textSecondary()));
        var footer = Flex.create(FlexDirection.BLOCK).gap(6).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.divider(state.vertical()),
                backendControl(host, session),
                footerHint);

        var rail = Box.create();
        rail.width(state.vertical() ? 154 : 200);
        if (state.vertical()) {
            rail.child(Row.create().gap(10).children(sectionCaption, Box.create().width(44).child(nav), footer));
        } else {
            rail.child(Column.create().gap(10).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(sectionCaption, FlexItem.grow(1).applyTo(nav), footer));
        }
        rail.style(s -> s.paddingInline(14).paddingBlock(16)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(rail.environment()).palette().surface())));
        return rail;
    }

    /// Marks the active page without changing keyboard focus.
    private Widget navButton(int index, java.util.function.Function<StudioMessages, String> caption) {
        var selected = Signal.computed(() -> state.page.get() == index);
        return new StatefulButton(selected, caption.apply(state.messages()), () -> {
            state.page.set(index);
            state.statusMessage.set(state.messages().opened(caption.apply(state.messages())));
        }, ControlSize.M, ControlVariant.ACCENT, ControlStyle.FILL,
                ControlVariant.PRIMARY, ControlStyle.QUIET);
    }

    /// Persistent button driven by style bindings so state updates paint in the same commit while keeping focus.
    @NotNullByDefault
    static final class StatefulButton extends Component {
        /// Reactive active state.
        private final ReadableSignal<Boolean> selected;
        /// Display caption.
        private final String label;
        /// Click handler.
        private final Runnable action;
        /// Visual size.
        private final ControlSize size;
        /// Active variant.
        private final ControlVariant activeVariant;
        /// Active control style.
        private final ControlStyle activeStyle;
        /// Inactive variant.
        private final ControlVariant inactiveVariant;
        /// Inactive control style.
        private final ControlStyle inactiveStyle;

        /// Configures the persistent reactive button.
        StatefulButton(ReadableSignal<Boolean> selected, String label, Runnable action,
                       ControlSize size, ControlVariant activeVariant, ControlStyle activeStyle,
                       ControlVariant inactiveVariant, ControlStyle inactiveStyle) {
            this.selected = selected;
            this.label = label;
            this.action = action;
            this.size = size;
            this.activeVariant = activeVariant;
            this.activeStyle = activeStyle;
            this.inactiveVariant = inactiveVariant;
            this.inactiveStyle = inactiveStyle;
        }

        /// Builds a single Button with reactive style bindings and a theme-aware skin.
        @Override protected Widget build(BuildContext cx) {
            var button = Button.of(label, action);
            button.semanticName(label);
            button.skin(new Skin(this));
            button.style(s -> s
                    .bind(StyleKey.FONT_SIZE, () -> Theme.from(button.environment()).fontSize(size))
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(resolveBackground(button, true)))
                    .bind(StyleKey.FOREGROUND, () -> resolveInk(button, true))
                    .bind(StyleKey.BORDER_COLOR, () -> resolveBorder(button, true)));
            return button;
        }

        /// Resolves the semantic tone color for the current active and interaction state.
        private Color resolveTone(Button c, boolean subscribe) {
            boolean active = Boolean.TRUE.equals(subscribe ? selected.get() : selected.peek());
            var p = Theme.from(c.environment()).palette();
            int mask = c.pseudoStateMask();
            boolean pressed = !c.isDisabled() && (mask & PseudoState.PRESSED.mask()) != 0;
            boolean hover = !c.isDisabled() && (mask & PseudoState.HOVERED.mask()) != 0;
            var variant = active ? activeVariant : inactiveVariant;
            return switch (variant) {
                case ACCENT -> pressed ? p.accentActive() : hover ? p.accentHover() : p.accent();
                case NEGATIVE -> pressed || hover ? p.negativeHover() : p.negative();
                case PRIMARY -> p.textPrimary();
                case SECONDARY -> p.textSecondary();
            };
        }

        /// Resolves the button foreground ink for the current active and interaction state.
        private Color resolveInk(Button c, boolean subscribe) {
            boolean active = Boolean.TRUE.equals(subscribe ? selected.get() : selected.peek());
            var p = Theme.from(c.environment()).palette();
            if (c.isDisabled()) return p.textDisabled();
            var treatment = active ? activeStyle : inactiveStyle;
            if (treatment != ControlStyle.FILL) return resolveTone(c, subscribe);
            return switch (active ? activeVariant : inactiveVariant) {
                case ACCENT -> p.onAccent();
                case NEGATIVE -> p.onNegative();
                default -> p.surface();
            };
        }

        /// Resolves the button background color, using transparent when a quiet or outline button is idle.
        private Color resolveBackground(Button c, boolean subscribe) {
            boolean active = Boolean.TRUE.equals(subscribe ? selected.get() : selected.peek());
            var p = Theme.from(c.environment()).palette();
            if (c.isDisabled()) return p.surfaceSubtle();
            int mask = c.pseudoStateMask();
            boolean pressed = (mask & PseudoState.PRESSED.mask()) != 0;
            boolean hover = (mask & PseudoState.HOVERED.mask()) != 0;
            var treatment = active ? activeStyle : inactiveStyle;
            if (treatment == ControlStyle.FILL) return resolveTone(c, subscribe);
            if (pressed) return p.surfaceActive();
            if (hover) return p.surfaceHover();
            return Color.TRANSPARENT;
        }

        /// Resolves the outline stroke color when outlined or rendered disabled in high contrast.
        private Color resolveBorder(Button c, boolean subscribe) {
            boolean active = Boolean.TRUE.equals(subscribe ? selected.get() : selected.peek());
            var theme = Theme.from(c.environment());
            var p = theme.palette();
            var variant = active ? activeVariant : inactiveVariant;
            var treatment = active ? activeStyle : inactiveStyle;
            boolean showOutline = treatment == ControlStyle.OUTLINE
                    || (treatment == ControlStyle.FILL && c.isDisabled()
                    && theme.appearance() == ThemeAppearance.HIGH_CONTRAST);
            if (!showOutline) return Color.TRANSPARENT;
            if (c.isDisabled()) return p.textDisabled();
            return variant == ControlVariant.SECONDARY ? p.borderStrong() : resolveInk(c, subscribe);
        }

        /// ActionButton-matched skin painting synchronously from resolved theme and selection bindings.
        @NotNullByDefault
        private static final class Skin implements ControlSkin<Button> {
            /// Owning button configuration.
            private final StatefulButton owner;
            /// Cached label shaping result from the latest measurement pass.
            private @Nullable TextLayoutResult text;

            /// Binds the skin to its button definition.
            Skin(StatefulButton owner) {
                this.owner = owner;
            }

            /// Shapes the button label using the environment font chain and resolved density size.
            private TextLayoutResult shapeLabel(Button c) {
                var env = c.environment();
                var chain = env.get(TextWidget.FONTS);
                var style = TextStyle.builder(chain, Theme.from(env).fontSize(owner.size)).build();
                var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY,
                        env.get(Environment.WRITING_MODE), env.get(Environment.TEXT_DIRECTION),
                        TextAlign.START, 0, 64);
                return new TextLayoutEngine().layout(TextParagraph.of(Objects.requireNonNullElse(c.semanticName(), c.label()), style), limits);
            }

            /// Reports density-aware natural width or height for flex layout sizing.
            @Override public float intrinsic(Button c, IntrinsicKind kind, float crossExtent) {
                var theme = Theme.from(c.environment());
                var layout = shapeLabel(c);
                boolean vertical = c.environment().get(Environment.WRITING_MODE).isVertical();
                boolean inlineKind = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
                float block = theme.height(owner.size);
                float inline = Math.max(block,
                        (vertical ? layout.extent().height() : layout.extent().width()) + 2f * theme.padding(owner.size));
                return inlineKind ? inline : block;
            }

            /// Reserves symmetric padding around the centered single-line label along the active writing axis.
            @Override public LayoutMetrics measure(Button c, LayoutContext cx, BoxConstraints limits) {
                var theme = Theme.from(c.environment());
                boolean vertical = c.environment().get(Environment.WRITING_MODE).isVertical();
                text = shapeLabel(c);
                float block = theme.height(owner.size);
                float inline = Math.max(block,
                        (vertical ? text.extent().height() : text.extent().width()) + 2f * theme.padding(owner.size));
                var constrained = limits.constrain(vertical ? new Size(block, inline) : new Size(inline, block));
                float baseline = vertical ? Float.NaN
                        : text.firstBaseline() + (constrained.height() - text.extent().height()) / 2f;
                return new LayoutMetrics(constrained.width(), constrained.height(), baseline, Float.NaN);
            }

            /// Paints background fill, hover/press tint, outline stroke, centered label, and focus ring.
            @Override public void paint(Button c, Canvas canvas, Rect box, float scale) {
                if (box.isEmpty()) return;
                var theme = Theme.from(c.environment());
                var p = theme.palette();
                boolean active = Boolean.TRUE.equals(owner.selected.peek());
                var variant = active ? owner.activeVariant : owner.inactiveVariant;
                var treatment = active ? owner.activeStyle : owner.inactiveStyle;
                boolean disabled = c.isDisabled();
                int mask = c.pseudoStateMask();
                boolean pressed = !disabled && (mask & PseudoState.PRESSED.mask()) != 0;
                boolean hover = !disabled && (mask & PseudoState.HOVERED.mask()) != 0;
                float radius = theme.metrics().radiusMd();
                var shape = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), radius);
                var bg = owner.resolveBackground(c, false);
                if (bg.alpha() > 0f) canvas.fillRoundedRect(shape, Brush.solid(bg));
                if (treatment == ControlStyle.FILL && !disabled
                        && (variant == ControlVariant.PRIMARY || variant == ControlVariant.SECONDARY)
                        && (hover || pressed)) {
                    var tint = p.surface();
                    canvas.fillRoundedRect(shape, Brush.solid(Color.of(
                            tint.space(), tint.c0(), tint.c1(), tint.c2(), pressed ? 0.22f : 0.12f)));
                } else if (treatment == ControlStyle.FILL && !disabled
                        && variant == ControlVariant.NEGATIVE && pressed) {
                    canvas.fillRoundedRect(shape, Brush.solid(Color.srgb(0, 0, 0, 0.16f)));
                }
                var border = owner.resolveBorder(c, false);
                if (border.alpha() > 0f) {
                    var inset = box.inset(0.5f, 0.5f);
                    var outline = RoundedRect.of(inset, CornerRadii.all(Math.max(0f, radius - 0.5f)));
                    canvas.strokeRoundedRect(outline, 1f, Brush.solid(border));
                }
                var ink = owner.resolveInk(c, false);
                if (text != null) {
                    var layout = text;
                    var textBrush = Brush.solid(ink);
                    canvas.withClip(shape, clip -> clip.drawGlyphRuns(layout.glyphRuns(),
                            box.centerX() - layout.extent().width() / 2f,
                            box.centerY() - layout.extent().height() / 2f,
                            textBrush));
                }
                if ((mask & PseudoState.FOCUS_VISIBLE.mask()) != 0 && !disabled) {
                    var inset = box.inset(1f, 1f);
                    var ring = RoundedRect.of(inset, CornerRadii.all(Math.max(0f, radius - 1f)));
                    canvas.strokeRoundedRect(ring, 2f, Brush.solid(p.focusRing()));
                }
            }
        }
    }

    /// Builds the compact bottom status strip reporting active clip, message, and library size.
    private Widget buildStatusBar() {
        var left = TextWidget.bind(() -> state.statusMessage.get().isEmpty()
                ? state.messages().ready() + "  ·  " + state.messages().devTools() : state.statusMessage.get()).maxLines(1);
        left.style(s -> s.fontSize(11.5f)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(left.environment()).palette().textSecondary()));
        var right = TextWidget.bind(() -> state.format.get() + "  ·  " + state.rangeLabel()
                + "  ·  " + state.messages().clipCount(state.filteredClips.get().size())).maxLines(1);
        right.style(s -> s.fontSize(11.5f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(right.environment()).palette().textSecondary()));
        var bar = Box.create().child(Flex.create(FlexDirection.INLINE).gap(12).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexItem.grow(1).applyTo(left), right));
        bar.style(s -> s.paddingInline(16).paddingBlock(6)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(bar.environment()).palette().surface())));
        return bar;
    }

    /// Shows an anchored popup displaying sample count estimates for the active selection.
    private void showPopup(PlatformHost host, WindowHostSession session, Widget owner) {
        if (!owner.isMounted()) return;
        dismiss();
        @Nullable var hits = session.runtime().lastHitTestSnapshot();
        @Nullable var hitEntry = hits == null ? null : hits.entry(owner, null);
        var bounds = hitEntry != null ? hitEntry.worldBounds()
                : Objects.requireNonNull(owner.layoutGeometry()).snappedLogicalBounds();
        var anchor = new PopupAnchor(bounds, new Point(0, 6), PopupFlipRule.FLIP_BOTH);
        var close = ActionButton.of(state.messages().done(), () -> host.eventLoop().post(this::dismiss))
                .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL);
        var seconds = (int) Math.round(state.range.peek().upper() - state.range.peek().lower());
        var rate = Signal.of(48);
        var rates = ComboBox.controlled(List.of(24, 48, 96), khz -> khz + " kHz", rate, rate::set);
        var rangeText = TextWidget.of(state.rangeLabel());
        rangeText.style(s -> s.fontSize(19f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(rangeText.environment()).palette().textPrimary()));
        var secondsText = TextWidget.of(state.messages().secondsSelected(seconds));
        secondsText.style(s -> s
                .bind(StyleKey.FOREGROUND, () -> Theme.from(secondsText.environment()).palette().textSecondary()));
        var sampleText = TextWidget.bind(() -> state.messages().samples(rate.get() * 1000 * seconds));
        sampleText.style(s -> s
                .bind(StyleKey.FOREGROUND, () -> Theme.from(sampleText.environment()).palette().textPrimary()));
        var content = Flex.create(FlexDirection.BLOCK).gap(12).children(rangeText, secondsText, rates, sampleText, close);
        var popupBox = Box.create().child(content);
        popupBox.style(s -> s
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(popupBox.environment()).palette().surfaceElevated()))
                .paddingInline(18).paddingBlock(16).borderWidth(1).rounded(12)
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(popupBox.environment()).palette().border()));
        popup = session.openPopup(anchor, new Size(256, 268), popupBox);
    }

    /// Closes the active popup outside the input dispatch requesting dismissal.
    private void dismiss() {
        if (popup != null) {
            popup.close();
            popup = null;
        }
    }

    /// Samples the hidden desktop workload with a deterministic animation clock.
    private static void profilePlayback(PlatformHost host, WindowHostSession session,
                                        DemoPresenter presenter, StudioState state) {
        var bean = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        var clock = new java.util.concurrent.atomic.AtomicLong(host.nanoTime());
        session.runtime().setFrameClock(ignored -> clock.addAndGet(16_666_667L));
        long pid = ProcessHandle.current().pid();
        System.out.println("idle " + pid);
        // Allow an external working set sampler to observe each steady state.
        java.util.concurrent.locks.LockSupport.parkNanos(1_500_000_000L);
        clickPlayback(host, session);
        double initial = state.playhead.peek();
        long before = bean.getCurrentThreadAllocatedBytes(), time = System.nanoTime();
        long warm = 0, measured = 0;
        for (int i = 1; i <= 600; i++) {
            session.commit();
            if (i == 20) warm = bean.getCurrentThreadAllocatedBytes();
            if (i == 120) measured = bean.getCurrentThreadAllocatedBytes() - warm;
        }
        long elapsed = System.nanoTime() - time;
        long allocated = bean.getCurrentThreadAllocatedBytes() - before;
        if (!presenter.usingGpu() || state.playhead.peek() == initial || session.runtime().lastFailure() != null) {
            throw new IllegalStateException("Playback did not advance on GPU", session.runtime().lastFailure());
        }
        System.out.println("play " + pid + " " + allocated + " " + elapsed + " " + state.playhead.peek());
        java.util.concurrent.locks.LockSupport.parkNanos(1_500_000_000L);
        System.gc();
        long live = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
        System.out.println("budget " + measured + " " + live);
    }

    /// Exercises live locale changes in the packaged headless application.
    private void checkLanguages(WindowHostSession session) {
        var ui = session.runtime();
        var root = Objects.requireNonNull(ui.root());
        var subscription = ui.semanticsBus().subscribe(patch -> {});
        root.mountScope().onDispose(subscription::close);
        int page = state.page.peek();
        var display = Locale.getDefault(Locale.Category.DISPLAY);
        var draft = state.notes.snapshot().fullText();
        var expected = StudioMessages.forLocale(display);
        if (!root.environment().get(Environment.LOCALE).equals(expected.locale())
                || !containsText(root, expected.workspace())) throw new AssertionError("Incorrect initial language");
        if (!draft.contains(expected.cueSheet())) throw new AssertionError("Incorrect initial notes");
        System.out.println("Automatic language " + expected.locale().toLanguageTag());
        ui.runEventBatch(() -> state.title.set("Edited clip"));
        for (String tag : List.of("en", "zh-CN", "ja", "ar", "mn-Mong", "en")) {
            var locale = Locale.forLanguageTag(tag);
            ui.runEventBatch(() -> state.selectLanguage(locale));
            session.commit();
            session.commit();
            var messages = state.messages();
            var direction = tag.equals("ar") ? TextDirection.RTL : TextDirection.LTR;
            if (ui.root() != root || !root.environment().get(Environment.LOCALE).equals(locale)
                    || root.environment().get(Environment.TEXT_DIRECTION) != direction
                    || root.environment().get(Environment.WRITING_MODE) != (tag.equals("mn-Mong")
                            ? WritingMode.VERTICAL_LR : WritingMode.HORIZONTAL_TB)
                    || !containsText(root, messages.wsScrub())
                    || ui.semanticsBus().nodes().stream().noneMatch(node -> messages.menuView().equals(node.name()))
                    || !state.title.peek().equals("Edited clip") || state.page.peek() != page
                    || !state.notes.snapshot().fullText().equals(draft)
                    || !containsText(root, messages.workspace())
                    || !containsText(root, messages.clipCount(state.filteredClips.peek().size()))
                    || ui.semanticsBus().nodes().stream().noneMatch(node -> messages.transport().equals(node.name()))
                    || ui.semanticsBus().nodes().stream().noneMatch(node -> messages.studio().equals(node.name()))) {
                throw new AssertionError("Locale switch failed for " + tag + " "
                        + root.environment().get(Environment.LOCALE) + " " + root.environment().get(Environment.TEXT_DIRECTION)
                        + " " + ui.semanticsBus().nodes().stream().map(node -> node.name()).limit(55).toList());
            }
            if (tag.equals("ar") && java.util.stream.LongStream.of(0, 1, 2, 3, 11, 100)
                    .mapToObj(messages::clipCount).distinct().count() != 6) throw new AssertionError("Arabic plural forms");
            if (tag.equals("mn-Mong")) {
                var fonts = root.environment().get(TextWidget.FONTS);
                if (fonts.resolve(0x182e).face().glyphId(0x182e) == 0)
                    throw new AssertionError("Mongolian font unavailable");
                var bundled = Objects.requireNonNull(root.environment().get(Environment.FONT_MANAGER))
                        .resolveChain(List.of("Noto Sans Mongolian"), 400, cloud.oruto.text.FontSlant.NORMAL,
                                cloud.oruto.text.FontSynthesis.NONE, locale);
                if (bundled.resolve(0x182e).face().glyphId(0x182e) == 0)
                    throw new AssertionError("Bundled fallback unavailable");
                var hits = Objects.requireNonNull(ui.lastHitTestSnapshot());
                var entry = hits.entries().stream()
                        .filter(e -> "clip.playback".equals(e.widget().testTag())).findFirst().orElseThrow();
                var bounds = entry.worldBounds();
                if (bounds.height() <= bounds.width() || !entry.clipBounds().contains(bounds.centerX(), bounds.centerY()))
                    throw new AssertionError("Vertical transport not reachable: " + bounds);
                var scroll = hits.entries().stream().map(e -> e.widget()).filter(w -> w instanceof ScrollView)
                        .map(w -> (ScrollView) w).findFirst().orElseThrow();
                session.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.SCROLL,
                        bounds.centerX(), bounds.centerY(), 0, 48, 0, 0, 0, System.nanoTime()));
                session.commit();
                if (scroll.scrollX() <= 0 || scroll.scrollY() != 0) throw new AssertionError("Vertical wheel mapping");
                checkMongolianLabels(session);
                for (int i = 1; i < StudioState.PAGE_COUNT; i++) {
                    int index = i;
                    ui.runEventBatch(() -> state.page.set(index));
                    session.commit();
                    checkMongolianLabels(session);
                    if (ui.lastFailure() != null) throw new AssertionError("Page " + i, ui.lastFailure());
                }
                ui.runEventBatch(() -> state.page.set(page));
                session.commit();
            }
            System.out.println("Verified language " + tag + " " + direction);
        }
        try {
            Locale.setDefault(Locale.Category.DISPLAY, Locale.JAPAN);
            reactivate(session);
            if (!state.messages().locale().equals(Locale.ENGLISH))
                throw new AssertionError("Manual language was overridden");
            ui.runEventBatch(() -> state.selectLanguage(null));
            session.commit();
            if (!containsText(root, StudioMessages.forLocale(Locale.JAPANESE).workspace()))
                throw new AssertionError("Automatic language was not restored");
            Locale.setDefault(Locale.Category.DISPLAY, Locale.forLanguageTag("ar-EG"));
            reactivate(session);
            if (root.environment().get(Environment.TEXT_DIRECTION) != TextDirection.RTL
                    || !state.title.peek().equals("Edited clip") || state.page.peek() != page)
                throw new AssertionError("Display language change was not applied");
        } finally {
            Locale.setDefault(Locale.Category.DISPLAY, display);
        }
    }


    /// Checks the actual text snapshots supplied to layout by mounted bindings.
    private static boolean containsText(Widget widget, String value) {
        if (widget instanceof TextWidget text && text.text().contains(value)) return true;
        for (var child : widget.children()) if (containsText(child, value)) return true;
        return false;
    }


    /// Simulates returning to the window after changing the display language.
    private static void reactivate(WindowHostSession session) {
        session.onFocusChanged(false);
        session.commit();
        session.onFocusChanged(true);
        session.commit();
        session.commit();
    }


    /// Rejects missing glyphs in visible localized labels during the language smoke test.
    private static void checkMongolianLabels(WindowHostSession session) {
        var snapshot = Objects.requireNonNull(session.runtime().lastHitTestSnapshot());
        for (var entry : snapshot.entries()) {
            if (!(entry.widget() instanceof TextWidget label) || entry.worldBounds().intersect(entry.clipBounds()).isEmpty()) continue;
            var layout = label.lastLayoutResult();
            if (layout == null) continue;
            for (var run : layout.glyphRuns()) {
                for (int i = 0; i < run.glyphCount(); i++) {
                    if (run.glyphId(i) == 0) throw new AssertionError("Missing glyph in " + label.text());
                }
            }
        }
    }

}
