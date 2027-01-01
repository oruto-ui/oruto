package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.PopupSession;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowClosePolicy;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.host.WindowManager;
import org.glavo.oruto.core.host.WindowSpec;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.devtools.DevToolsSession;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.platform.web.WebMirrorConfig;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.glavo.oruto.spi.font.SystemFontProvider;
import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.RemoteEndpointCapability;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.host.WindowInitialPlacement;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.FramePacingMode;
import org.glavo.oruto.spi.surface.HibernationCapability;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupFlipRule;
import org.glavo.oruto.spi.surface.RemoteGPUCapability;
import org.glavo.oruto.spi.surface.SoftwarePresentCapability;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.TitlebarCapability;
import org.glavo.oruto.spi.surface.TitlebarMode;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.ToastHostWidget;
import org.glavo.oruto.core.toast.ToastRequest;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Spectrum 2 desktop application shell hosting the Oruto Gallery showcase.
@NotNullByDefault
public final class OrutoShowcase {
    /// Persistent gallery model shared across pages, theme updates, locale changes, and hot remounts.
    private final GalleryState state;
    /// Host capture, pin, tray, shortcut, and telemetry services.
    private final CaptureUtility utility;
    /// Presenter owning CPU and GPU rendering generations.
    private final DemoPresenter presenter;
    /// Available renderer choices discovered at startup.
    private final @Unmodifiable List<BackendOption> options;
    /// Host-approved launcher retained across locale switches and hot reloads.
    private final @Nullable TerminalPage.Launcher terminal;
    /// Whether this window negotiates browser remote GPU renderers dynamically.
    private final boolean remoteMode;
    /// Remembers the last negotiated remote GPU ID so switching to raster preserves the label.
    private String lastRemoteGpuId = "webgpu";
    /// Active anchored summary popover or font picker popup, replaced on subsequent invocations.
    private @Nullable PopupSession popup;
    /// Trigger widget owning the currently open font picker popup, or null when closed.
    private final Signal<@Nullable Widget> activeFontPicker = Signal.of(null);

    /// Constructs the shell over caller-owned services.
    private OrutoShowcase(GalleryState state, CaptureUtility utility, DemoPresenter presenter,
                          @Unmodifiable List<BackendOption> options, boolean remoteMode,
                          @Nullable TerminalPage.Launcher terminal) {
        this.terminal = terminal;
        this.state = state;
        this.utility = utility;
        this.presenter = presenter;
        this.options = options;
        this.remoteMode = remoteMode;
        if (remoteMode && !options.isEmpty() && options.getFirst().gpu()) {
            this.lastRemoteGpuId = options.getFirst().id();
        }
    }

    /// Launches one gallery window using default preview settings.
    static void show(PlatformHost host, @Nullable Path preview, String backend, String webMode,
                     boolean smoke, boolean devtools, @Nullable WebMirrorConfig mirrorConfig) throws IOException {
        show(host, preview, 0, null, null, backend, webMode, smoke, devtools, mirrorConfig);
    }

    /// Launches one gallery window with optional preview page and theme overrides.
    static void show(PlatformHost host, @Nullable Path preview, int previewPage, @Nullable ThemeAppearance previewTheme,
                     String backend, String webMode, boolean smoke, boolean devtools,
                     @Nullable WebMirrorConfig mirrorConfig) throws IOException {
        show(host, preview, previewPage, previewTheme, null, backend, webMode, smoke, devtools, mirrorConfig);
    }

    /// Launches one gallery window with optional preview page, theme, and UI font overrides.
    static void show(PlatformHost host, @Nullable Path preview, int previewPage, @Nullable ThemeAppearance previewTheme,
                     @Nullable String previewFont, String backend, String webMode, boolean smoke, boolean devtools,
                     @Nullable WebMirrorConfig mirrorConfig) throws IOException {
        show(host, preview, null, previewPage, previewTheme, previewFont, backend, webMode, smoke, devtools,
                mirrorConfig, false);
    }

    /// Launches one gallery window with optional PNG preview, vector PDF export, page, theme, and UI font overrides.
    static void show(PlatformHost host, @Nullable Path preview, @Nullable Path exportPDF, int previewPage,
                     @Nullable ThemeAppearance previewTheme, @Nullable String previewFont, String backend,
                     String webMode, boolean smoke, boolean devtools, @Nullable WebMirrorConfig mirrorConfig,
                     boolean enableLocalTerminal) throws IOException {
        show(host, preview, exportPDF, previewPage, 0, 1240, 820, previewTheme, previewFont, backend,
                webMode, smoke, devtools, mirrorConfig, enableLocalTerminal);
    }

    /// Launches one gallery window with full preview room, sub-tab, and logical size overrides.
    static void show(PlatformHost host, @Nullable Path preview, @Nullable Path exportPDF, int previewPage,
                     int previewTab, int previewWidth, int previewHeight,
                     @Nullable ThemeAppearance previewTheme, @Nullable String previewFont, String backend,
                     String webMode, boolean smoke, boolean devtools, @Nullable WebMirrorConfig mirrorConfig,
                     boolean enableLocalTerminal) throws IOException {
        var tracker = new ResourceLifecycleTracker();
        try (var fonts = new DemoFonts(tracker, host.queryCapability(SystemFontProvider.class))) {
            showWindow(host, preview, exportPDF, previewPage, previewTab, previewWidth, previewHeight,
                    previewTheme, previewFont, backend, webMode, smoke, devtools, mirrorConfig, tracker, fonts,
                    null, enableLocalTerminal, null);
        }
    }

    /// Runs a synchronous driver against a mounted gallery with bundled assets and no native window.
    public static void runHeadless(VirtualOutputHost host, int page, BiConsumer<UIRuntime, SceneRenderResources> driver)
            throws IOException {
        runHeadless(host, page, 0, null, driver);
    }

    /// Runs a synchronous driver against a mounted gallery room and sub-tab with no native window.
    public static void runHeadless(VirtualOutputHost host, int page, int tab,
                                   BiConsumer<UIRuntime, SceneRenderResources> driver) throws IOException {
        runHeadless(host, page, tab, null, driver);
    }

    /// Launches a terminal session for headless gallery tests without spawning native OS shells.
    @FunctionalInterface
    @NotNullByDefault
    public interface TerminalLauncher {
        /// Starts a terminal session or throws when unavailable.
        org.glavo.oruto.terminal.TerminalSession launch() throws IOException;
    }

    /// Runs a synchronous headless gallery with an optional custom terminal session launcher.
    public static void runHeadless(VirtualOutputHost host, int page, @Nullable TerminalLauncher terminalLauncher,
                                   BiConsumer<UIRuntime, SceneRenderResources> driver) throws IOException {
        runHeadless(host, page, 0, terminalLauncher, driver);
    }

    /// Runs a synchronous headless gallery room and sub-tab with an optional custom terminal session launcher.
    private static void runHeadless(VirtualOutputHost host, int page, int tab,
                                    @Nullable TerminalLauncher terminalLauncher,
                                    BiConsumer<UIRuntime, SceneRenderResources> driver) throws IOException {
        var tracker = new ResourceLifecycleTracker();
        try (var fonts = new DemoFonts(tracker)) {
            showWindow(host, null, null, page, tab, 1240, 820, null, null, "cpu", "raster", true, false,
                    null, tracker, fonts, Objects.requireNonNull(driver), false, terminalLauncher);
        }
    }

    /// Keeps mapped fonts alive until all asynchronous presenters and sessions have stopped.
    private static void showWindow(PlatformHost host, @Nullable Path preview, @Nullable Path exportPDF, int previewPage,
                                   int previewTab, int previewWidth, int previewHeight,
                                   @Nullable ThemeAppearance previewTheme, @Nullable String previewFont,
                                   String backend, String webMode, boolean smoke, boolean devtools,
                                   @Nullable WebMirrorConfig mirrorConfig,
                                   ResourceLifecycleTracker tracker, DemoFonts fonts,
                                   @Nullable BiConsumer<UIRuntime, SceneRenderResources> driver,
                                   boolean enableLocalTerminal,
                                   @Nullable TerminalLauncher testTerminal) throws IOException {
        var windowSize = new Size(Math.max(320, previewWidth), Math.max(240, previewHeight));
        var galleryDescriptor = new WindowDescriptor("Oruto Gallery", windowSize, true, true);
        var window = host.createWindow(galleryDescriptor);
        if (host instanceof WebPlatformHost web) web.setFavicon(GalleryIcons.favicon());
        else window.setWindowIcon(GalleryIcons.windowIcon());
        @Nullable var frame = window.queryCapability(TitlebarCapability.class);
        if (frame != null) frame.setTitlebarMode(TitlebarMode.MERGED);
        boolean headlessExport = preview != null || exportPDF != null;
        @Nullable GPUBackend hal = OrutoGalleryMain.gpu(headlessExport ? "cpu" : backend,
                window.queryCapability(NativeHandleCapability.class));
        @Nullable var endpoint = host.queryCapability(RemoteEndpointCapability.class);
        boolean browser = endpoint != null && !headlessExport;
        boolean accelerate = browser && !webMode.equals("raster") && !backend.equals("cpu");
        @Nullable var remote = accelerate ? window.queryCapability(RemoteGPUCapability.class) : null;
        var state = new GalleryState();
        state.interactive = !smoke && !headlessExport;
        if (headlessExport || driver != null) {
            state.openRoomAndTab(previewPage, previewTab);
            if (previewTheme != null) {
                state.followSystem.set(false);
                state.setAppearance(previewTheme);
            }
            if (previewFont != null && !previewFont.isBlank()) {
                state.uiFontFamily.set(previewFont);
            }
        }
        var utility = new CaptureUtility(host, window, fonts, tracker, state.interactive, state);
        var imageStore = new DemoImageStore(tracker, utility);
        var presenter = new DemoPresenter(window, fonts.resources(imageStore), hal, remote);
        boolean dedicated = browser || state.interactive && Boolean.getBoolean("oruto.gallery.dedicatedRenderThread");
        var mode = dedicated ? RenderThreadingMode.DEDICATED_RENDER_THREAD : RenderThreadingMode.INLINE;
        var runtime = new UIRuntime();
        var available = browser && remote == null
                ? List.of(BackendOption.of("raster"))
                : OrutoGalleryMain.availableBackends(headlessExport ? null
                        : window.queryCapability(NativeHandleCapability.class), remote, webMode);
        @Nullable var server = host instanceof WebPlatformHost web ? web.config() : null;
        boolean desktop = !browser && window.queryCapability(NativeHandleCapability.class) != null;
        @Nullable TerminalPage.Launcher launcher = testTerminal != null
                ? testTerminal::launch
                : state.interactive && (server != null || mirrorConfig != null || desktop)
                ? OrutoGalleryMain.nativeShell(server, mirrorConfig, enableLocalTerminal) : null;
        var app = new OrutoShowcase(state, utility, presenter, available, remote != null, launcher);
        var owner = new AtomicReference<@Nullable WindowHostSession>();
        var toolsRef = new AtomicReference<@Nullable DevToolsSession>();
        var jobs = Executors.newVirtualThreadPerTaskExecutor();
        @Nullable var tools = devtools || state.interactive
                ? DevToolsSession.attach(runtime, presenter,
                        () -> app.view(host, Objects.requireNonNull(owner.get()), window, jobs, fonts, imageStore, toolsRef.get()))
                : null;
        toolsRef.set(tools);
        var primary = tools == null ? presenter : tools.presenter();
        app.state.mirroring = mirrorConfig != null;
        app.reflectBackend(browser ? BackendOption.of("raster") : presenter.activeBackendOption());
        var windowManager = new WindowManager(host, tracker,
                surface -> SurfacePresenter.of(new CPUSurfacePresenter(fonts.resources(imageStore))),
                RenderThreadingMode.INLINE);
        windowManager.closePolicy(WindowClosePolicy.EXIT_WHEN_PRIMARY_CLOSED);
        var baseEnv = GalleryShell.environment(state, fonts);
        windowManager.baseEnvironment(baseEnv);
        try (presenter; jobs; tools; imageStore; utility;
             @Nullable var mirror = mirrorConfig == null ? null : new NativeMirror(
                     mirrorConfig, host, window, primary, tracker, fonts, imageStore,
                     (viewers, controllers) -> runtime.runEventBatch(() -> {
                         state.viewers.set(viewers);
                         state.controllers.set(controllers);
                     }));
             windowManager;
             var session = new WindowHostSession(host, window, runtime,
                     mirror == null ? primary : mirror, tracker, mode)) {
            windowManager.adopt("gallery", true, galleryDescriptor, window, session,
                    mirror == null ? primary : mirror, false, null);
            app.state.openSyncedInspector = () -> app.openSyncedInspector(host, windowManager, fonts, imageStore);
            presenter.attach(session);
            if (mirror != null) mirror.attach(session);
            owner.set(session);
            utility.attach(session, jobs, () -> app.state.openRoomAndTab(GalleryState.PAGE_PLATFORM,
                    GalleryState.PLATFORM_TAB_DESKTOP));
            if (browser) {
                System.out.println("Browser renderer: Raster PNG"
                        + (remote == null ? "" : " (awaiting browser GPU negotiation)"));
            }
            if (remote != null) {
                remote.setRemoteGPUStateListener(() -> {
                    session.runtime().requestCommit(DirtyDomain.PAINT);
                    window.requestWakeup();
                });
            }
            var root = tools == null
                    ? app.view(host, session, window, jobs, fonts, imageStore, null)
                    : tools.rootWidget();
            app.state.refreshText = () -> host.eventLoop().post(() -> {
                if (!root.isMounted()) return;
                boolean lcd = app.state.lcd.peek();
                var hinting = app.state.hinting.peek();
                session.runOnPresentBarrier(() -> presenter.configureText(lcd, hinting));
            });
            app.state.swapchainColorMode.set(presenter.activeSwapchainColorMode());
            presenter.setSwapchainColorModeListener(colorMode -> host.eventLoop().post(() -> {
                if (root.isMounted() && presenter.activeSwapchainColorMode() == colorMode) {
                    runtime.runEventBatch(() -> app.state.swapchainColorMode.set(colorMode));
                }
            }));
            presenter.setBackendChangeListener(option -> host.eventLoop().post(() -> {
                if (root.isMounted() && presenter.activeBackendOption().equals(option)) {
                    if (remote != null) {
                        window.setFramePacing(option.gpu()
                                ? new FramePacingConfig(FramePacingMode.CAPPED, 120, 2)
                                : FramePacingConfig.DEFAULT);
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
            session.mount(root, baseEnv.with(WindowManager.CURRENT, windowManager));
            GalleryShell.observe(root, state, fonts, session, windowManager, app::dismiss);
            if (tools != null) {
                app.state.registerReloadState(tools.reload().registry(), root.mountScope());
            }
            if (driver != null) {
                driver.accept(runtime, fonts.resources(imageStore));
                return;
            }
            if (smoke && OrutoGalleryMain.isI18nSmoke()) {
                boolean fullRoundTrip = !"auto".equalsIgnoreCase(System.getProperty("oruto.i18nSmoke", ""));
                DemoSmokeHarness.checkLanguages(session, app.state, fullRoundTrip);
                return;
            }
            if (smoke && Boolean.getBoolean("oruto.switchSmoke")) {
                DemoSmokeHarness.checkSwitching(host, session, presenter, app.state, app.options,
                        id -> app.switchTo(session, id));
                return;
            }
            if (smoke && Boolean.getBoolean("oruto.profilePlayback")) {
                DemoSmokeHarness.profilePlayback(host, session, presenter, app.state);
                return;
            }
            if (smoke) {
                DemoSmokeHarness.runSmoke(host, window, session, presenter, tools, app.state, utility,
                        browser, accelerate, remote, hal, backend, mirror, mirrorConfig, endpoint,
                        id -> app.switchTo(session, id),
                        () -> runBrowser(session, remote, () ->
                                WebDemoProbe.run(host, Objects.requireNonNull(Objects.requireNonNull(endpoint).endpointURI()),
                                        accelerate, id -> host.eventLoop().post(() -> {
                                            var result = app.switchTo(session, id);
                                            if (!result.switched()) throw new AssertionError(result);
                                        }))));
                return;
            }
            if (headlessExport) {
                host.eventLoop().post(() -> {
                    session.commit();
                    host.eventLoop().requestExit();
                });
                host.eventLoop().runLoop();
                if (session.presentedCommitVersion() == 0) {
                    throw new IllegalStateException("Export did not render", session.runtime().lastFailure());
                }
                if (preview != null) savePreview(window, preview);
                if (exportPDF != null) {
                    var scene = Objects.requireNonNull(session.runtime().lastScene());
                    PDFExporter.exportFile(scene, exportPDF, app.state.messages().appTitle(), fonts, imageStore, session);
                }
                return;
            }
            window.setVisible(true);
            if (browser) runBrowser(session, remote, host.eventLoop()::runLoop);
            else host.eventLoop().runLoop();
        }
    }

    /// Updates the controlled renderer identifier and optional physical adapter index.
    private void reflectBackend(BackendOption option) {
        state.backendId.set(option.id());
        state.backendAdapterIndex.set(option.adapter() == null ? null : option.adapter().adapterIndex());
    }

    /// Resolves effective renderer choices, reflecting the negotiated browser GPU API when running remotely.
    private @Unmodifiable List<BackendOption> effectiveOptions(String activeId) {
        if (!remoteMode) return options;
        String gpuId = switch (activeId) {
            case "webgl2", "webgpu+webgl2", "webgpu" -> {
                lastRemoteGpuId = activeId;
                yield activeId;
            }
            default -> lastRemoteGpuId;
        };
        return List.of(BackendOption.of(gpuId), BackendOption.of("raster"));
    }

    /// Reports switch outcomes without losing native error diagnostics.
    private void reportSwitch(BackendOption requested, BackendSwitchResult result) {
        reflectBackend(result.active());
        if (result.message() == null) return;
        if (!result.switched()) System.err.println(result.message());
        state.notifyUser(result.switched()
                ? state.messages().switched(state.backendLabel(result.active()))
                : state.messages().switchFailed(state.backendLabel(requested)));
    }

    /// Performs a synchronous backend or physical-adapter handoff behind the session present barrier.
    private BackendSwitchResult switchTo(WindowHostSession session, String id) {
        var result = new AtomicReference<BackendSwitchResult>();
        session.runOnPresentBarrier(() -> result.set(presenter.switchBackend(id)));
        return result.get();
    }

    /// Performs a synchronous handoff targeting a specific {@link BackendOption} behind the session present barrier.
    private BackendSwitchResult switchToOption(WindowHostSession session, BackendOption option) {
        var result = new AtomicReference<BackendSwitchResult>();
        session.runOnPresentBarrier(() -> result.set(presenter.switchOption(option)));
        return result.get();
    }

    /// Prompts for a local font file, loads it off the UI thread, and passes the primary family to onLoadedPrimary.
    private void chooseFontFile(WindowSurface window, WindowHostSession session, ExecutorService jobs,
                                DemoFonts fonts, Consumer<String> onLoadedPrimary) {
        var root = Objects.requireNonNull(session.runtime().root());
        var env = root.environment();
        @Nullable var dialogs = env.get(Environment.FILE_DIALOG);
        var m = state.messages();
        if (dialogs == null) {
            state.notifyUser(m.dkNoPicker());
            return;
        }
        var ui = env.get(Environment.UI_EXECUTOR);
        var filter = new FileFilter(m.fontFiles(), List.of("ttf", "otf", "ttc", "otc", "woff", "woff2"));
        var request = FileDialogRequest.open(m.fontLoadDlg(), filter);
        dialogs.showFileDialog(window, request).whenCompleteAsync((files, failure) -> {
            if (failure != null) {
                state.notifyUser(state.messages().dkPickerFailed());
                return;
            }
            if (files.isEmpty()) return;
            var path = files.getFirst();
            @Nullable var fileName = path.getFileName();
            String displayName = fileName == null ? path.toString() : fileName.toString();
            try {
                jobs.execute(() -> {
                    try {
                        var loaded = fonts.loadFontFile(path);
                        ui.execute(() -> {
                            state.fontCatalogRevision.inc();
                            String primary = loaded.getFirst();
                            onLoadedPrimary.accept(primary);
                            state.notifyUser(state.messages().fontLoaded(primary, loaded.size()));
                        });
                    } catch (IOException | RuntimeException ex) {
                        try {
                            ui.execute(() -> state.notifyUser(state.messages().fontLoadFailed(displayName)));
                        } catch (RejectedExecutionException ignored) {
                            // Host is shutting down.
                        }
                    }
                });
            } catch (RejectedExecutionException ignored) {
                // Executor closed during shutdown.
            }
        }, ui);
    }

    /// Builds the root ToastHost and reactive locale Switch wrapper.
    private Widget view(PlatformHost host, WindowHostSession session, WindowSurface window,
                        ExecutorService jobs, DemoFonts fonts, DemoImageStore imageStore,
                        @Nullable DevToolsSession tools) {
        var files = new NoteFiles(host, window, session, state.document, state, jobs);
        session.setDropHandler(files::drop);
        var picker = new GalleryShell.FontActions(activeFontPicker, (owner, mode, selected, onSelect) ->
                host.eventLoop().post(() -> showFontPopup(host, session, window, jobs, fonts, owner, mode, selected, onSelect)),
                loaded -> chooseFontFile(window, session, jobs, fonts, loaded));
        var desktop = new GalleryShell.DesktopActions(tools, host.eventLoop()::requestExit,
                () -> exportPDFAsync(window, session, jobs, fonts, imageStore),
                owner -> host.eventLoop().post(() -> showSummaryPopup(host, session, owner)), OrutoGalleryMain::probeMPV,
                terminal);
        var renderers = new GalleryShell.Renderers(this::effectiveOptions, option -> {
            var result = switchToOption(session, option);
            session.runtime().runEventBatch(() -> reportSwitch(option, result));
        });
        return new GalleryShell(state, session, window, fonts, utility, files, picker, renderers, desktop,
                () -> GraphicsPage.build(state, session, imageStore),
                scene -> exportScenePDFAsync(scene, "oruto-chart-export.pdf", window, session, jobs, fonts, imageStore))
                .view().materialize();
    }

    /// Displays an anchored summary popover for the Controls & Forms settings model.
    private void showSummaryPopup(PlatformHost host, WindowHostSession session, Widget owner) {
        if (!owner.isMounted()) return;
        dismiss();
        @Nullable var hits = session.runtime().lastHitTestSnapshot();
        @Nullable var hitEntry = hits == null ? null : hits.entry(owner, null);
        var bounds = hitEntry != null ? hitEntry.worldBounds()
                : Objects.requireNonNull(owner.layoutGeometry()).snappedLogicalBounds();
        var anchor = new PopupAnchor(bounds, new Point(0, 6), PopupFlipRule.FLIP_BOTH);
        var m = state.messages();
        var close = org.glavo.oruto.widgets.ActionButton.of(m.done(), () -> host.eventLoop().post(this::dismiss))
                .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL);
        var content = org.glavo.oruto.core.widgets.Flex.block(
                org.glavo.oruto.core.widgets.Text.of(m.ctSummary()).fontSize(16f).fontWeight(600f),
                org.glavo.oruto.core.widgets.Text.of(org.glavo.oruto.base.reactive.Signal.computed(
                        () -> m.ctProjectName() + ": " + state.projectName.get())).fontSize(12.5f).fontWeight(500f),
                mutedEnvText(org.glavo.oruto.base.reactive.Signal.computed(() -> m.ctEnv() + ": " + state.environment.get())),
                mutedEnvText(org.glavo.oruto.base.reactive.Signal.computed(() -> m.ctTier() + ": " + state.tier.get())),
                mutedEnvText(org.glavo.oruto.base.reactive.Signal.computed(
                        () -> m.ctThreshold() + ": " + Math.round(state.alertThreshold.get()) + "%")),
                close).gap(10f);
        var boxWidget = org.glavo.oruto.core.widgets.Box.of(content)
                .padding(18f, 16f)
                .borderWidth(org.glavo.oruto.core.layout.BorderWidth.dp(1f))
                .cornerRadius(12f)
                .materialize();
        boxWidget.style(s -> s
                .bind(org.glavo.oruto.core.style.StyleKey.BACKGROUND,
                        () -> Brush.solid(Theme.from(boxWidget.environment()).palette().surfaceElevated()))
                .bind(org.glavo.oruto.core.style.StyleKey.BORDER_COLOR,
                        () -> Theme.from(boxWidget.environment()).palette().border()));
        popup = session.openPopup(owner, anchor, new Size(272, 240), boxWidget);
    }

    /// Creates a secondary caption reading text color from the widget's local subtree theme.
    private static org.glavo.oruto.core.component.WidgetSpec mutedEnvText(ReadableSignal<String> value) {
        return () -> {
            var widget = org.glavo.oruto.core.widgets.Text.of(value).fontSize(12.5f).fontWeight(400f).materialize();
            widget.style(s -> s.bind(org.glavo.oruto.core.style.StyleKey.FOREGROUND,
                    () -> Theme.from(widget.environment()).palette().textSecondary()));
            return widget;
        };
    }

    /// Opens (or toggles closed) the JetBrains-style WYSIWYG font picker popup anchored to owner.
    private void showFontPopup(PlatformHost host, WindowHostSession session, WindowSurface window,
                               ExecutorService jobs, DemoFonts fonts, Widget owner, FontPicker.Mode mode,
                               ReadableSignal<String> selected, Consumer<String> onSelect) {
        if (!owner.isMounted()) return;
        if (activeFontPicker.peek() == owner && popup != null) {
            dismiss();
            return;
        }
        dismiss();
        @Nullable var hits = session.runtime().lastHitTestSnapshot();
        @Nullable var hitEntry = hits == null ? null : hits.entry(owner, null);
        var bounds = hitEntry != null ? hitEntry.worldBounds()
                : Objects.requireNonNull(owner.layoutGeometry()).snappedLogicalBounds();
        var writingMode = owner.environment().get(Environment.WRITING_MODE);
        boolean vertical = writingMode.isVertical();
        var popupSize = vertical ? new Size(460, 380) : new Size(360, 408);
        PopupAnchor anchor;
        if (vertical) {
            @Nullable var lastScene = session.runtime().lastScene();
            float viewportW = lastScene == null ? 1280f : lastScene.viewportSize().width();
            float gap = 6f;
            float targetX = writingMode == org.glavo.oruto.text.WritingMode.VERTICAL_RL
                    ? (bounds.x() - gap - popupSize.width() >= 0f ? bounds.x() - gap - popupSize.width() : bounds.maxX() + gap)
                    : (bounds.maxX() + gap + popupSize.width() <= viewportW ? bounds.maxX() + gap : bounds.x() - gap - popupSize.width());
            anchor = new PopupAnchor(new org.glavo.oruto.base.geometry.Rect(Math.max(0f, targetX), bounds.y(), 0f, 0f),
                    new Point(0, 0), PopupFlipRule.FLIP_BOTH);
        } else {
            anchor = new PopupAnchor(bounds, new Point(0, 6), PopupFlipRule.FLIP_BOTH);
        }
        Consumer<String> onLoaded = switch (mode) {
            case UI -> state::selectUIFont;
            case EDITOR -> state.editorFontFamily::set;
            case SPECIMEN -> primary -> {
                state.specimenFontFamily.set(primary);
                state.page.set(GalleryState.PAGE_TYPOGRAPHY);
            };
        };
        var view = FontPicker.buildPopupContent(state, fonts, mode, selected, onSelect,
                () -> chooseFontFile(window, session, jobs, fonts, onLoaded), null,
                () -> host.eventLoop().post(this::dismiss),
                () -> host.eventLoop().post(() -> {
                    if (activeFontPicker.peek() == owner) activeFontPicker.set(null);
                }));
        var opened = session.openPopup(owner, anchor, popupSize, view.root());
        popup = opened;
        activeFontPicker.set(owner);
        opened.runtime().runEventBatch(() -> {
            if (view.searchInput().isMounted()) {
                opened.runtime().focusManager().requestFocus(new FocusTarget(view.searchInput()), true);
            }
        });
        opened.commit();
    }

    /// Closes the active summary popover or font picker popup if open.
    private void dismiss() {
        activeFontPicker.set(null);
        if (popup != null) {
            popup.close();
            popup = null;
        }
    }

    /// Exports the latest immutable scene snapshot to a vector PDF off the UI thread.
    private void exportPDFAsync(WindowSurface window, WindowHostSession session, ExecutorService jobs,
                                DemoFonts fonts, DemoImageStore imageStore) {
        @Nullable var scene = session.runtime().lastScene();
        if (scene == null) return;
        exportScenePDFAsync(scene, "oruto-gallery-export.pdf", window, session, jobs, fonts, imageStore);
    }

    /// Exports a specific immutable {@link Scene} snapshot (full window or isolated chart) to vector PDF.
    private void exportScenePDFAsync(org.glavo.oruto.scene.tree.Scene scene, String defaultFileName,
                                     WindowSurface window, WindowHostSession session, ExecutorService jobs,
                                     DemoFonts fonts, DemoImageStore imageStore) {
        var root = Objects.requireNonNull(session.runtime().root());
        var env = root.environment();
        var ui = env.get(Environment.UI_EXECUTOR);
        var m = state.messages();
        @Nullable var dialogs = env.get(Environment.FILE_DIALOG);
        Consumer<Path> writePdf = target -> {
            @Nullable var fileName = target.getFileName();
            String displayName = fileName == null ? target.toString() : fileName.toString();
            try {
                jobs.execute(() -> {
                    try {
                        PDFExporter.exportFile(scene, target, m.appTitle(), fonts, imageStore, session);
                        ui.execute(() -> state.toasts.show(ToastRequest.success(m.pdfExported(displayName))));
                    } catch (IOException | RuntimeException ex) {
                        try {
                            ui.execute(() -> state.toasts.show(ToastRequest.error(m.pdfExportFailed(displayName))));
                        } catch (RejectedExecutionException ignored) {
                            // Host is shutting down.
                        }
                    }
                });
            } catch (RejectedExecutionException ignored) {
                // Executor closed during shutdown.
            }
        };
        if (dialogs == null) {
            writePdf.accept(Path.of(defaultFileName));
            return;
        }
        var filter = new FileFilter(m.pdfFiles(), List.of("pdf"));
        var request = FileDialogRequest.save(m.pdfExportDlg(), defaultFileName, filter);
        dialogs.showFileDialog(window, request).whenCompleteAsync((files, failure) -> {
            if (failure != null) {
                state.toasts.show(ToastRequest.error(m.pdfExportFailed(defaultFileName)));
                return;
            }
            if (!files.isEmpty()) writePdf.accept(files.getFirst());
        }, ui);
    }

    /// Opens or focuses the singleton secondary inspector window synced with {@link GalleryState}.
    private void openSyncedInspector(PlatformHost host, WindowManager manager, DemoFonts fonts, DemoImageStore imageStore) {
        if (!manager.supportsMultipleWindows()) {
            state.notifyUser(state.messages().mwUnsupported());
            return;
        }
        host.eventLoop().post(() -> {
            if (manager.primaryWindow() == null) return;
            var m = state.messages();
            var inspector = manager.openOrGet("synced-inspector", () -> WindowSpec.of(
                    new WindowDescriptor(m.mwTitle(), new Size(460, 560), true, true,
                            WindowInitialPlacement.CENTER_CURSOR_DISPLAY),
                    self -> SyncedInspectorWindow.build(state, manager, self))
                    .background(state.theme.peek().palette().canvas())
                    .presenterFactory(surface -> SurfacePresenter.of(new CPUSurfacePresenter(fonts.resources(imageStore)))));
            inspector.surface().setWindowIcon(GalleryIcons.windowIcon());
            inspector.surface().setVisible(true);
            inspector.surface().requestWakeup();
        });
    }

    /// Runs the browser event loop and hibernates cleanly before teardown.
    private static void runBrowser(WindowHostSession session,
                                   @Nullable RemoteGPUCapability remote, Runnable loop) {
        try {
            loop.run();
        } finally {
            if (remote != null) remote.setRemoteGPUStateListener(null);
            session.onLifecycleChanged(SurfaceLifecycleState.HIBERNATED);
        }
    }

    /// Encodes the retained pixels of the window's latest software frame into a PNG file.
    private static void savePreview(WindowSurface window, Path path) throws IOException {
        @Nullable Path parent = path.getParent();
        if (parent != null) Files.createDirectories(parent);
        var size = window.metrics().physicalSize();
        var capability = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
        try (var frame = Objects.requireNonNull(capability.acquireFrame(size.width(), size.height()));
             var pixels = PixelBuffer.wrapBorrowed(frame.pixels(), frame.width(), frame.height(),
                     frame.strideBytes(), frame.bgraOrder() ? PixelFormat.BGRA8_UNORM : PixelFormat.RGBA8_UNORM,
                     AlphaMode.OPAQUE, ColorSpace.SRGB);
             var out = Files.newOutputStream(path)) {
            ImageCodecRegistry.createDefault().encode(ImageFormat.PNG, pixels, EncodeOptions.defaults(), out);
        }
    }
}
