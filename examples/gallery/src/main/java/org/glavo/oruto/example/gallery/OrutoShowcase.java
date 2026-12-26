package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.Switch;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.PopupSession;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowClosePolicy;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.host.WindowManager;
import org.glavo.oruto.core.host.WindowSpec;
import org.glavo.oruto.render.cpu.CpuSurfacePresenter;
import org.glavo.oruto.render.cpu.RenderResources;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Column;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexItem;
import org.glavo.oruto.core.widgets.Row;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.devtools.DevToolsSession;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.platform.web.WebMirrorConfig;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.glavo.oruto.spi.font.SystemFontProvider;
import org.glavo.oruto.spi.gpu.GpuHal;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.RemoteEndpointCapability;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.host.WindowInitialPlacement;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.FramePacingMode;
import org.glavo.oruto.spi.surface.HibernationCapability;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupFlipRule;
import org.glavo.oruto.spi.surface.RemoteGpuCapability;
import org.glavo.oruto.spi.surface.SoftwarePresentCapability;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.TitlebarCapability;
import org.glavo.oruto.spi.surface.TitlebarMode;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextOrientation;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.spectrum2.Spectrum2Accent;
import org.glavo.oruto.theme.spectrum2.Spectrum2Appearance;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.Dialog;
import org.glavo.oruto.widgets.Drawer;
import org.glavo.oruto.widgets.Modal;
import org.glavo.oruto.widgets.IconButton;
import org.glavo.oruto.widgets.CommandPalette;
import org.glavo.oruto.widgets.CommandItem;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.glavo.oruto.widgets.MenuBar;
import org.glavo.oruto.widgets.MenuBarMenu;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.Titlebar;
import org.glavo.oruto.widgets.ToastHost;
import org.glavo.oruto.widgets.ToastRequest;
import org.glavo.oruto.widgets.Tooltip;
import org.glavo.oruto.widgets.TooltipPlacement;
import org.glavo.oruto.widgets.theme.PlatformEtiquette;
import org.glavo.oruto.widgets.theme.ControlStyle;
import org.glavo.oruto.widgets.theme.ControlVariant;
import org.glavo.oruto.widgets.theme.Density;
import org.glavo.oruto.widgets.theme.Theme;
import org.glavo.oruto.widgets.theme.ThemeAppearance;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Spectrum 2 desktop application shell hosting the 9-room Oruto Gallery showcase.
@NotNullByDefault
@SuppressWarnings("exports")
public final class OrutoShowcase {
    /// Persistent gallery model shared across pages, theme updates, locale changes, and hot remounts.
    private final GalleryState state;
    /// Host capture, pin, tray, shortcut, and telemetry services.
    private final CaptureUtility utility;
    /// Presenter owning CPU and GPU rendering generations.
    private final DemoPresenter presenter;
    /// Available renderer choices discovered at startup.
    private final @Unmodifiable List<BackendOption> options;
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
                          @Unmodifiable List<BackendOption> options, boolean remoteMode) {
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
        show(host, preview, null, previewPage, previewTheme, previewFont, backend, webMode, smoke, devtools, mirrorConfig);
    }

    /// Launches one gallery window with optional PNG preview, vector PDF export, page, theme, and UI font overrides.
    static void show(PlatformHost host, @Nullable Path preview, @Nullable Path exportPdf, int previewPage,
                     @Nullable ThemeAppearance previewTheme, @Nullable String previewFont, String backend,
                     String webMode, boolean smoke, boolean devtools, @Nullable WebMirrorConfig mirrorConfig) throws IOException {
        var tracker = new ResourceLifecycleTracker();
        try (var fonts = new DemoFonts(tracker, host.queryCapability(SystemFontProvider.class))) {
            showWindow(host, preview, exportPdf, previewPage, previewTheme, previewFont, backend, webMode, smoke, devtools,
                    mirrorConfig, tracker, fonts, null);
        }
    }

    /// Runs a synchronous driver against a mounted gallery with bundled assets and no native window.
    public static void runHeadless(VirtualOutputHost host, int page, BiConsumer<UiRuntime, RenderResources> driver)
            throws IOException {
        var tracker = new ResourceLifecycleTracker();
        try (var fonts = new DemoFonts(tracker)) {
            showWindow(host, null, null, page, null, null, "cpu", "raster", true, false,
                    null, tracker, fonts, Objects.requireNonNull(driver));
        }
    }

    /// Keeps mapped fonts alive until all asynchronous presenters and sessions have stopped.
    private static void showWindow(PlatformHost host, @Nullable Path preview, @Nullable Path exportPdf, int previewPage,
                                   @Nullable ThemeAppearance previewTheme, @Nullable String previewFont,
                                   String backend, String webMode, boolean smoke, boolean devtools,
                                   @Nullable WebMirrorConfig mirrorConfig,
                                   ResourceLifecycleTracker tracker, DemoFonts fonts,
                                   @Nullable BiConsumer<UiRuntime, RenderResources> driver) throws IOException {
        var galleryDescriptor = new WindowDescriptor("Oruto Gallery", new Size(1240, 820), true, true);
        var window = host.createWindow(galleryDescriptor);
        @Nullable var frame = window.queryCapability(TitlebarCapability.class);
        if (frame != null) frame.setTitlebarMode(TitlebarMode.MERGED);
        boolean headlessExport = preview != null || exportPdf != null;
        @Nullable GpuHal hal = OrutoGalleryMain.gpu(headlessExport ? "cpu" : backend,
                window.queryCapability(NativeHandleCapability.class));
        @Nullable var endpoint = host.queryCapability(RemoteEndpointCapability.class);
        boolean browser = endpoint != null && !headlessExport;
        boolean accelerate = browser && !webMode.equals("raster") && !backend.equals("cpu");
        @Nullable var remote = accelerate ? window.queryCapability(RemoteGpuCapability.class) : null;
        var state = new GalleryState();
        state.interactive = !smoke && !headlessExport;
        if (headlessExport || driver != null) {
            state.page.set(Math.clamp(previewPage, 0, GalleryState.PAGE_COUNT - 1));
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
        var mode = browser ? RenderThreadingMode.DEDICATED_RENDER_THREAD : RenderThreadingMode.INLINE;
        var runtime = new UiRuntime();
        var available = browser && remote == null
                ? List.of(BackendOption.of("raster"))
                : OrutoGalleryMain.availableBackends(headlessExport ? null
                        : window.queryCapability(NativeHandleCapability.class), remote, webMode);
        var app = new OrutoShowcase(state, utility, presenter, available, remote != null);
        var initial = app.state.messages();
        var env = Environment.empty()
                .with(TextWidget.FONTS, fonts.chain(initial.locale(), app.state.uiFontFamily.peek()))
                .with(Environment.FONT_MANAGER, fonts.manager())
                .with(Environment.LOCALE, initial.locale())
                .with(Environment.WRITING_MODE, state.writingMode())
                .with(Environment.TEXT_DIRECTION, initial.isRightToLeft() ? TextDirection.RTL : TextDirection.LTR);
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
                surface -> SurfacePresenter.cpu(new CpuSurfacePresenter(fonts.resources(imageStore))),
                RenderThreadingMode.INLINE);
        windowManager.closePolicy(WindowClosePolicy.EXIT_WHEN_PRIMARY_CLOSED);
        var baseEnv = env.with(Theme.KEY, Theme.dynamic(app.state.theme))
                .with(Environment.HIGH_CONTRAST,
                        app.state.theme.peek().appearance() == ThemeAppearance.HIGH_CONTRAST);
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
            presenter.session = session;
            if (mirror != null) mirror.attach(session);
            owner.set(session);
            utility.attach(session, jobs, () -> app.state.page.set(GalleryState.PAGE_DESKTOP));
            if (browser) {
                System.out.println("Browser renderer: Raster PNG"
                        + (remote == null ? "" : " (awaiting browser GPU negotiation)"));
            }
            if (remote != null) {
                remote.setRemoteGpuStateListener(() -> {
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
                boolean hinting = app.state.hinting.peek();
                session.runOnPresentBarrier(() -> presenter.configureText(lcd, hinting));
            });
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
            var focused = new boolean[]{session.isWindowFocused()};
            root.mountScope().effect(() -> {
                boolean active = root.environment().get(Environment.WINDOW_FOCUSED);
                if (active && !focused[0]) session.runtime().scheduleAfterCommit(app.state::refreshLanguage);
                focused[0] = active;
            });
            var applied = new StudioMessages[]{initial};
            var appliedMode = new WritingMode[]{state.writingMode()};
            var appliedFont = new String[]{app.state.uiFontFamily.peek()};
            root.mountScope().effect(() -> {
                var messages = app.state.messages();
                String fontFamily = app.state.uiFontFamily.get();
                state.chineseVertical.get();
                var writingMode = state.writingMode();
                boolean localeChanged = messages != applied[0] || writingMode != appliedMode[0];
                appliedMode[0] = writingMode;
                boolean fontChanged = !fontFamily.equals(appliedFont[0]);
                if (!localeChanged && !fontChanged) return;
                applied[0] = messages;
                appliedFont[0] = fontFamily;
                session.runtime().scheduleAfterCommit(() -> {
                    if (!root.isMounted()) return;
                    var language = messages.locale();
                    var direction = messages.isRightToLeft() ? TextDirection.RTL : TextDirection.LTR;
                    var chain = fonts.chain(language, fontFamily);
                    if (localeChanged) app.dismiss();
                    windowManager.updateBaseEnvironment(current -> current
                            .with(Environment.LOCALE, language)
                            .with(Environment.TEXT_DIRECTION, direction)
                            .with(Environment.WRITING_MODE, writingMode)
                            .with(TextWidget.FONTS, chain));
                });
            });
            var lastBg = new Color[]{app.state.theme.peek().palette().canvas()};
            var lastHighContrast = new boolean[]{
                    app.state.theme.peek().appearance() == ThemeAppearance.HIGH_CONTRAST};
            root.mountScope().effect(() -> {
                var currentTheme = app.state.theme.get();
                var next = currentTheme.palette().canvas();
                boolean highContrast = currentTheme.appearance() == ThemeAppearance.HIGH_CONTRAST;
                boolean bgChanged = !next.equals(lastBg[0]);
                boolean hcChanged = highContrast != lastHighContrast[0];
                if (bgChanged || hcChanged) {
                    lastBg[0] = next;
                    lastHighContrast[0] = highContrast;
                    session.runtime().scheduleAfterCommit(() -> {
                        if (bgChanged) session.setBackgroundColor(next);
                        if (hcChanged && root.isMounted()) {
                            windowManager.updateBaseEnvironment(current ->
                                    current.with(Environment.HIGH_CONTRAST, highContrast));
                        }
                    });
                }
            });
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
                                WebDemoProbe.run(host, Objects.requireNonNull(Objects.requireNonNull(endpoint).endpointUri()),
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
                if (exportPdf != null) {
                    var scene = Objects.requireNonNull(session.runtime().lastScene());
                    PdfExporter.exportFile(scene, exportPdf, app.state.messages().appTitle(), fonts, imageStore, session);
                }
                return;
            }
            window.setVisible(true);
            if (browser) runBrowser(session, remote, host.eventLoop()::runLoop);
            else host.eventLoop().runLoop();
        }
    }

    /// Updates the controlled renderer identifier.
    private void reflectBackend(BackendOption option) {
        state.backendId.set(option.id());
    }

    /// Returns the localized label for the supplied backend option.
    private String backendLabel(BackendOption option) {
        return switch (option.id()) {
            case "cpu" -> state.messages().software();
            case "raster" -> state.messages().raster();
            default -> option.label();
        };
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
                ? state.messages().switched(backendLabel(result.active()))
                : state.messages().switchFailed(backendLabel(requested)));
    }

    /// Performs a synchronous backend handoff behind the session present barrier.
    private BackendSwitchResult switchTo(WindowHostSession session, String id) {
        var result = new AtomicReference<BackendSwitchResult>();
        session.runOnPresentBarrier(() -> result.set(presenter.switchBackend(id)));
        return result.get();
    }

    /// Builds the reactive renderer switcher control in the sidebar footer.
    private Widget backendControl(PlatformHost host, WindowHostSession session) {
        if (options.size() == 1) {
            return GalleryComponents.badge(() -> backendLabel(options.getFirst()), GalleryComponents.Tone.INFORMATIVE);
        }
        if (remoteMode) {
            var remoteGpuId = Signal.computed(() -> {
                String id = state.backendId.get();
                if (id.equals("webgl2") || id.equals("webgpu+webgl2") || id.equals("webgpu")) {
                    lastRemoteGpuId = id;
                    return id;
                }
                return lastRemoteGpuId;
            });
            return Switch.of(remoteGpuId, gpuId -> buildBackendCombo(host, session,
                    List.of(BackendOption.of(gpuId), BackendOption.of("raster"))));
        }
        return buildBackendCombo(host, session, options);
    }

    /// Builds a controlled renderer `ComboBox` for the supplied option list.
    private Widget buildBackendCombo(PlatformHost host, WindowHostSession session,
                                     @Unmodifiable List<BackendOption> choices) {
        var selected = Signal.computed(() -> {
            String id = state.backendId.get();
            for (var option : choices) {
                if (option.id().equals(id)) return option;
            }
            return choices.getLast();
        });
        var previous = new AtomicReference<@Nullable FocusTarget>();
        var control = ComboBox.controlled(choices, this::backendLabel, selected, option -> {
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

    /// Applies OS appearance changes when following the system color scheme.
    private void applySystemTheme(SystemAppearance value) {
        if (state.followSystem.peek()) {
            var appearance = value.highContrast() ? ThemeAppearance.HIGH_CONTRAST
                    : value.colorScheme() == ColorScheme.DARK ? ThemeAppearance.DARK : ThemeAppearance.LIGHT;
            state.setAppearance(appearance);
        }
    }

    /// Resumes appearance tracking without changing the pack, accent or density.
    private void followSystem(WindowHostSession session) {
        state.followSystem.set(true);
        applySystemTheme(session.systemAppearance());
    }

    /// Updates the global UI font family across text widgets, controls, and menus.
    private void selectUiFont(String family) {
        String normalized = family.isBlank() ? "system-ui" : family;
        if (normalized.equals(state.uiFontFamily.peek())) return;
        state.uiFontFamily.set(normalized);
        state.notifyUser(state.messages().fontUiSwitched(state.uiFontDisplayLabel()));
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
        applySystemTheme(session.systemAppearance());
        session.setAppearanceListener(this::applySystemTheme);
        var files = new NoteFiles(host, window, session, state.document, state.page,
                GalleryState.PAGE_EDITOR, jobs, state);
        session.setDropHandler(files::drop);

        var shell = Signal.computed(() -> {
            var locale = state.locale.get();
            state.chineseVertical.get();
            return new Shell(locale, state.writingMode());
        });
        return ToastHost.of(state.toasts, Switch.of(shell,
                key -> localizedView(host, session, window, jobs, fonts, files, imageStore, tools,
                        StudioMessages.forLocale(key.locale()))));
    }

    /// Builds the Spectrum 2 application chrome for the active locale and writing mode.
    @NotNullByDefault
    private record Shell(Locale locale, WritingMode mode) {}

    private Widget localizedView(PlatformHost host, WindowHostSession session, WindowSurface window,
                                 ExecutorService jobs, DemoFonts fonts, NoteFiles files,
                                 DemoImageStore imageStore, @Nullable DevToolsSession tools,
                                 StudioMessages m) {
        var resetDialog = Dialog.of(m.ctResetTitle(), TextWidget.of(m.ctResetBody()))
                .actions(m.reset(), m.cancel()).autoFocusCancel(true)
                .onConfirm(state::resetSettingsForm);

        var applyDialog = Dialog.of(m.ctApplyTitle(), TextWidget.of(m.ctApplyBody()))
                .actions(m.apply(), m.cancel())
                .onConfirm(() -> state.toasts.show(ToastRequest.success(m.ctApplied())));

        var drawer = Drawer.of(m.ctDrawer(), () -> ControlsPage.notes(state));
        drawer.footer(ActionButton.of(m.close(), drawer::close));
        var preview = Modal.of(() -> Flex.create(FlexDirection.BLOCK).gap(12).children(
                GalleryComponents.text(state.projectName.peek(), 18, 600, false),
                GalleryComponents.text(state.projectNotes.peek().isBlank() ? m.ctNotesHint() : state.projectNotes.peek(),
                        14, 400, true))).title(m.ctModal()).maxWidth(440).maxHeight(360);
        var checks = Signal.computed(() -> new MenuChecks(state.isAutomatic(), state.followSystem.get(),
                state.themePack.get(), state.effectiveAppearance.get(), state.s2Accent.get(),
                state.density.get(), state.uiFontFamily.get(),
                state.backendId.get(), tools != null && tools.state().open().get(), state.verticalRl()));
        var menus = Switch.of(checks, current -> buildMenuBar(host, session, window, jobs, fonts, imageStore, files, tools, m, current));
        var launcher = launcher(host, session, window, jobs, fonts, imageStore, tools, m, resetDialog::open);
        var controls = headerControls(tools, m, launcher);
        var header = buildHeader(host, window, state.vertical() ? Box.create() : menus,
                state.vertical() ? Box.create() : controls, m);
        var rail = buildRail(host, session, m);

        FontPicker.Opener fontOpener = (owner, mode, selected, onSelect) -> host.eventLoop().post(() ->
                showFontPopup(host, session, window, jobs, fonts, owner, mode, selected, onSelect));

        var workspace = Switch.of(state.page, current -> {
            var content = switch (current) {
                case GalleryState.PAGE_CONTROLS -> ControlsPage.build(state, resetDialog::open,
                        applyDialog::open, drawer::open, preview::open, owner -> host.eventLoop().post(() -> showSummaryPopup(host, session, owner)));
                case GalleryState.PAGE_TYPOGRAPHY -> TypographyPage.build(state, state::selectLanguage,
                        state::isAutomatic, this::selectUiFont, activeFontPicker, fontOpener,
                        () -> chooseFontFile(window, session, jobs, fonts, state.specimenFontFamily::set));
                case GalleryState.PAGE_COLLECTIONS -> CollectionsPage.build(state);
                case GalleryState.PAGE_EDITOR -> EditorPage.build(state, files, fonts, activeFontPicker, fontOpener);
                case GalleryState.PAGE_GRAPHICS -> GraphicsPage.build(state, imageStore);
                case GalleryState.PAGE_WEBVIEW -> WebViewPage.build(state, host, session, fonts);
                case GalleryState.PAGE_DESKTOP -> DesktopPage.build(state, utility, window);
                case GalleryState.PAGE_CHARTS -> ChartsPage.build(state,
                        chartScene -> exportScenePdfAsync(chartScene, "oruto-chart-export.pdf",
                                window, session, jobs, fonts, imageStore));
                default -> OverviewPage.build(state, state::selectLanguage, activeFontPicker, fontOpener);
            };
            if (current == GalleryState.PAGE_COLLECTIONS || current == GalleryState.PAGE_EDITOR
                    || current == GalleryState.PAGE_WEBVIEW) {
                return content;
            }
            var scroll = ScrollView.of(Box.create().style(s -> s.paddingInline(28f).paddingBlock(22f)).child(content));
            scroll.testTag("gallery.workspaceScroll");
            return state.vertical() ? scroll.fitHeight(true) : scroll.fitWidth(true);
        });

        var body = Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH);
        if (state.vertical()) {
            var strip = Box.create().child(Flex.create(FlexDirection.INLINE).gap(6f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                            menus, FlexItem.grow(1).applyTo(Box.create()), controls));
            strip.style(s -> s.paddingBlock(8f).paddingInline(4f)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(strip.environment()).palette().surface())));
            // The logical block axis puts the leading strip on the right in vertical Chinese.
            var center = Flex.create(FlexDirection.BLOCK).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                    strip, GalleryComponents.divider(true), rail, GalleryComponents.divider(true),
                    FlexItem.grow(1).applyTo(workspace),
                    GalleryComponents.divider(true), buildStatusBar(m));
            var topTitle = new EnvironmentProvider(
                    Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB), header);
            body.children(topTitle, FlexItem.grow(1).applyTo(center), utility.promptBar());
        } else {
            var center = Flex.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                    rail, GalleryComponents.divider(true), FlexItem.grow(1).applyTo(workspace));
            body.children(header, FlexItem.grow(1).applyTo(center),
                    GalleryComponents.divider(false), buildStatusBar(m), utility.promptBar());
        }

        body.onNavigation(cx -> {
            if (cx.isDefaultPrevented()) return;
            int step = switch (cx.event().action()) {
                case PAGE_PREV -> -1;
                case PAGE_NEXT -> 1;
                default -> 0;
            };
            if (step == 0) return;
            state.page.set(Math.floorMod(state.page.peek() + step, GalleryState.PAGE_COUNT));
            cx.preventDefault();
            cx.stopPropagation();
        });

        var canvas = Box.create().child(body);
        canvas.style(s -> s
                .textOrientation(state.verticalRl() ? TextOrientation.CJK_SMART : TextOrientation.MIXED)
                .combineDigits(state.verticalRl() ? 2 : 0)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(canvas.environment()).palette().canvas()))
                .bind(StyleKey.FONT_FAMILY, () -> DemoFonts.familyStack(state.uiFontFamily.get())));
        var shell = Stack.create().children(canvas, resetDialog, applyDialog, drawer, preview, launcher);
        launcher.registerShortcut(shell);
        return shell;
    }

    /// Preferences that invalidate the immutable menu descriptors.
    @NotNullByDefault
    private record MenuChecks(boolean automatic, boolean followSystem, GalleryState.ThemePack pack,
                              Spectrum2Appearance appearance, Spectrum2Accent accent,
                              Density density, String family, String backend, boolean inspector, boolean verticalRl) {}

    /// Groups pack, appearance and available accent choices under View.
    private MenuItem themeMenu(WindowHostSession session, StudioMessages m, MenuChecks checks) {
        var items = new ArrayList<MenuItem>();
        for (var pack : GalleryState.ThemePack.values()) {
            items.add(MenuItem.checkbox(pack.label(m), "", checks.pack() == pack, () -> state.themePack.set(pack)));
        }
        items.add(MenuItem.separator());
        items.add(MenuItem.checkbox(m.followSystem(), "", checks.followSystem(), () -> followSystem(session)));
        boolean spectrum = checks.pack() == GalleryState.ThemePack.SPECTRUM2;
        for (var appearance : Spectrum2Appearance.values()) {
            if (!spectrum && appearance == Spectrum2Appearance.DARKEST) continue;
            items.add(MenuItem.checkbox(GalleryState.appearanceLabel(appearance, m), "",
                    !checks.followSystem() && checks.appearance() == appearance,
                    () -> state.selectAppearance(appearance)));
        }
        if (spectrum) {
            var accents = new ArrayList<MenuItem>();
            for (var accent : Spectrum2Accent.values()) {
                accents.add(MenuItem.checkbox(GalleryState.accentLabel(accent, m), "",
                        checks.accent() == accent, () -> state.selectAccent(accent)));
            }
            items.add(MenuItem.separator());
            items.add(MenuItem.submenu(m.ctColorPicker(), accents));
        }
        return MenuItem.submenu(m.menuTheme(), items);
    }

    private MenuItem languageItem(String label, @Nullable Locale locale, MenuChecks checks) {
        boolean checked = checks.automatic() ? locale == null : state.locale.peek().equals(locale);
        return MenuItem.checkbox(label, "", checked, () -> state.selectLanguage(locale));
    }

    /// Builds the application menus for the current locale and preferences.
    private MenuBar buildMenuBar(PlatformHost host, WindowHostSession session, WindowSurface window,
                                 ExecutorService jobs, DemoFonts fonts, DemoImageStore imageStore, NoteFiles files,
                                 @Nullable DevToolsSession tools, StudioMessages m, MenuChecks checks) {
        var viewItems = new ArrayList<MenuItem>();
        viewItems.add(MenuItem.submenu(m.menuLanguage(), List.of(
                languageItem(m.menuAutomatic(), null, checks),
                MenuItem.separator(),
                languageItem("English", Locale.ENGLISH, checks),
                languageItem("简体中文", Locale.SIMPLIFIED_CHINESE, checks),
                languageItem("日本語", Locale.JAPANESE, checks),
                languageItem("العربية", Locale.forLanguageTag("ar"), checks),
                languageItem("ᠮᠣᠩᠭᠣᠯ ᠪᠢᠴᠢᠭ", Locale.forLanguageTag("mn-Mong"), checks))));
        viewItems.add(MenuItem.checkbox(m.menuChineseVertical(), "", checks.verticalRl(),
                () -> state.setChineseVertical(!state.verticalRl())));
        viewItems.add(MenuItem.submenu(m.menuFont(), List.of(
                MenuItem.checkbox(m.fontSystemDefault(), "", checks.family().equals("system-ui"),
                        () -> selectUiFont("system-ui")),
                MenuItem.separator(),
                MenuItem.checkbox(m.fontSans(), "", checks.family().equals("sans-serif"),
                        () -> selectUiFont("sans-serif")),
                MenuItem.checkbox(m.fontSerif(), "", checks.family().equals("serif"),
                        () -> selectUiFont("serif")),
                MenuItem.checkbox(m.fontMono(), "", checks.family().equals("monospace"),
                        () -> selectUiFont("monospace")),
                MenuItem.separator(),
                MenuItem.of(m.fontLoadFile(), () -> chooseFontFile(window, session, jobs, fonts, primary -> {
                    state.specimenFontFamily.set(primary);
                    state.page.set(GalleryState.PAGE_TYPOGRAPHY);
                })),
                MenuItem.of(m.fontBrowseAll(), () -> state.page.set(GalleryState.PAGE_TYPOGRAPHY)))));
        viewItems.add(themeMenu(session, m, checks));
        viewItems.add(MenuItem.submenu(m.menuDensity(), List.of(
                MenuItem.checkbox(m.compact(), "", checks.density() == Density.COMPACT,
                        () -> state.density.set(Density.COMPACT)),
                MenuItem.checkbox(m.comfortable(), "", checks.density() == Density.COMFORTABLE,
                        () -> state.density.set(Density.COMFORTABLE)),
                MenuItem.checkbox(m.touch(), "", checks.density() == Density.TOUCH,
                        () -> state.density.set(Density.TOUCH)))));
        if (tools != null) {
            viewItems.add(MenuItem.separator());
            viewItems.add(MenuItem.checkbox(m.menuDevtools(), "", checks.inspector(), () -> tools.setOpen(!tools.isOpen())));
        }
        viewItems.add(MenuItem.separator());
        viewItems.add(MenuItem.of(m.mwOpen(), () -> state.openSyncedInspector.run()));

        return MenuBar.of(List.of(
                new MenuBarMenu(m.menuFile(), List.of(
                        MenuItem.of(m.menuOpenDoc(), () -> files.choose(false)),
                        MenuItem.of(m.menuSaveDoc(), () -> files.choose(true)),
                        MenuItem.of(m.menuExportPdf(), () -> exportPdfAsync(window, session, jobs, fonts, imageStore)),
                        MenuItem.separator(),
                        MenuItem.of(m.menuResetState(), state::resetSettingsForm),
                        MenuItem.separator(),
                        MenuItem.of(m.menuQuit(), host.eventLoop()::requestExit))),
                new MenuBarMenu(m.menuView(), viewItems),
                new MenuBarMenu(m.menuRenderer(), effectiveOptions(checks.backend()).stream().map(option ->
                        MenuItem.checkbox(backendLabel(option), "", option.id().equalsIgnoreCase(checks.backend()),
                                () -> host.eventLoop().post(() -> {
                                    if (session.runtime().isClosed()) return;
                                    var result = switchTo(session, option.id());
                                    session.runtime().runEventBatch(() -> reportSwitch(option, result));
                                }))).toList()),
                new MenuBarMenu(m.menuHelp(), List.of(
                        MenuItem.of(m.menuShortcuts(), () -> state.page.set(GalleryState.PAGE_CONTROLS))))));
    }

    /// Quick actions share the menu bar's density and writing direction.
    private Widget headerControls(@Nullable DevToolsSession tools, StudioMessages m, CommandPalette launcher) {
        var placement = state.verticalRl() ? TooltipPlacement.LEFT
                : state.vertical() ? TooltipPlacement.RIGHT : TooltipPlacement.BOTTOM;
        Supplier<GalleryIcons.Icon> themeIcon = () -> switch (state.theme.get().appearance()) {
            case DARK -> GalleryIcons.Icon.MOON;
            case HIGH_CONTRAST -> GalleryIcons.Icon.CONTRAST;
            case LIGHT -> GalleryIcons.Icon.SUN;
        };
        var appearance = headerButton(themeIcon, m.menuTheme(), () -> {
            var next = state.theme.peek().appearance() == ThemeAppearance.DARK
                    ? Spectrum2Appearance.LIGHT : Spectrum2Appearance.DARK;
            state.selectAppearance(next);
        });
        var items = new ArrayList<Widget>();
        items.add(Tooltip.of(IconButton.of(StandardIcon.SEARCH, m.cmdPalette(), launcher::open)
                .size(ControlSize.S), m.cmdPalette()).shortcut("Ctrl+K").placement(placement));
        if (state.isChinese()) {
            Supplier<String> writing = () -> m.writingMode() + " · "
                    + (state.verticalRl() ? m.writingVerticalRl() : m.writingHorizontal());
            var toggle = headerButton(() -> state.verticalRl()
                    ? GalleryIcons.Icon.WRITING_VERTICAL : GalleryIcons.Icon.WRITING_HORIZONTAL,
                    writing.get(), () -> state.setChineseVertical(!state.verticalRl())).selected(state.verticalRl());
            items.add(Tooltip.of(toggle, writing).placement(placement));
        }
        items.add(Tooltip.of(appearance, () -> {
            String mode = GalleryState.appearanceLabel(state.effectiveAppearance.get(), m);
            String detail = state.followSystem.get() ? m.followSystem() + " (" + mode + ")" : mode;
            return m.menuTheme() + " · " + detail;
        }).placement(placement));

        Supplier<GalleryIcons.Icon> densityIcon = () -> switch (state.density.get()) {
            case COMPACT -> GalleryIcons.Icon.DENSITY_COMPACT;
            case COMFORTABLE -> GalleryIcons.Icon.DENSITY_COMFORTABLE;
            case TOUCH -> GalleryIcons.Icon.DENSITY_TOUCH;
        };
        var density = headerButton(densityIcon, m.menuDensity(), () -> {
            var next = switch (state.density.peek()) {
                case COMPACT -> Density.COMFORTABLE;
                case COMFORTABLE -> Density.TOUCH;
                case TOUCH -> Density.COMPACT;
            };
            state.density.set(next);
            state.statusMessage.set(m.menuDensity() + " · " + densityLabel(next, m));
        });
        items.add(Tooltip.of(density, () -> m.menuDensity() + " · " + densityLabel(state.density.get(), m))
                .placement(placement));
        if (tools != null) {
            var inspector = headerButton(() -> GalleryIcons.Icon.INSPECTOR, m.inspector(), tools::toggle)
                    .selected(tools.state().open());
            items.add(Tooltip.of(inspector, m.inspector()).shortcut("F12").placement(placement));
        }
        return Flex.create(FlexDirection.INLINE).gap(2f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(items.toArray(Widget[]::new));
    }

    /// Localized density shown by the tooltip and status bar.
    private static String densityLabel(Density density, StudioMessages m) {
        return switch (density) {
            case COMPACT -> m.compact();
            case COMFORTABLE -> m.comfortable();
            case TOUCH -> m.touch();
        };
    }

    /// Separates utilities from right-hand native caption controls only.
    @NotNullByDefault
    private static final class HeaderTrailing extends Component {
        private final Widget controls;

        HeaderTrailing(Widget controls) { this.controls = controls; }

        @Override protected Widget build(BuildContext cx) {
            if (!cx.environment().get(PlatformEtiquette.KEY).windowControlsOnRight()) return controls;
            var separator = Box.create().size(1f, 16f);
            separator.style(s -> s.bind(StyleKey.BACKGROUND,
                    () -> Brush.solid(Theme.from(separator.environment()).palette().borderSubtle())));
            return Row.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(controls, separator);
        }
    }

    /// Uses native caption integration when available.
    private Widget buildHeader(PlatformHost host, WindowSurface window, Widget menus, Widget trailing, StudioMessages m) {
        var brand = Row.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                GalleryIcons.brandEmblem(22f),
                GalleryComponents.text(m.appTitle(), 14f, 700, false).maxLines(1));
        var leading = state.vertical() ? brand
                : Row.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        Box.create().style(s -> s.paddingInline(6f)).child(brand),
                        Box.create().size(1f, 18f).style(s -> s.bind(StyleKey.BACKGROUND,
                                () -> Brush.solid(Theme.from(brand.environment()).palette().borderSubtle()))),
                        menus);

        @Nullable var capability = window.queryCapability(TitlebarCapability.class);
        if (capability != null) {
            var utilities = state.vertical() ? trailing : new HeaderTrailing(trailing);
            return Titlebar.of("").bind(capability).leading(leading).trailing(utilities)
                    .onClose(host.eventLoop()::requestExit);
        }

        var bar = Box.create().child(
                Row.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        leading, FlexItem.grow(1).applyTo(Box.create()), trailing));
        bar.style(s -> s.paddingInline(14f).paddingBlock(8f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(bar.environment()).palette().surface())));
        return Flex.create(FlexDirection.BLOCK).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(bar, GalleryComponents.divider(false));
    }

    /// Builds the clean Spectrum 2 sidebar navigation rail with grouped icon destinations.
    private Widget buildRail(PlatformHost host, WindowHostSession session, StudioMessages m) {
        var navContent = Flex.create(FlexDirection.BLOCK).gap(4f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                navGroup(m.navDiscover(), List.of(
                        new NavSpec(GalleryState.PAGE_OVERVIEW, GalleryIcons.Icon.OVERVIEW, m.navOverview()))),
                navGroup(m.navFoundations(), List.of(
                        new NavSpec(GalleryState.PAGE_CONTROLS, GalleryIcons.Icon.CONTROLS, m.navControls()),
                        new NavSpec(GalleryState.PAGE_TYPOGRAPHY, GalleryIcons.Icon.TYPOGRAPHY, m.navTypography()))),
                navGroup(m.navWorkspaces(), List.of(
                        new NavSpec(GalleryState.PAGE_COLLECTIONS, GalleryIcons.Icon.COLLECTIONS, m.navCollections()),
                        new NavSpec(GalleryState.PAGE_EDITOR, GalleryIcons.Icon.EDITOR, m.navEditor()))),
                navGroup(m.navEngine(), List.of(
                        new NavSpec(GalleryState.PAGE_GRAPHICS, GalleryIcons.Icon.GRAPHICS, m.navGraphics()),
                        new NavSpec(GalleryState.PAGE_WEBVIEW, GalleryIcons.Icon.WEBVIEW, m.navWebview()),
                        new NavSpec(GalleryState.PAGE_DESKTOP, GalleryIcons.Icon.DESKTOP, m.navDesktop()),
                        new NavSpec(GalleryState.PAGE_CHARTS, GalleryIcons.Icon.CHARTS, m.navCharts()))));

        var navScroll = state.vertical()
                ? ScrollView.of(navContent).fitHeight(true)
                : ScrollView.of(navContent).fitWidth(true);

        var footer = Flex.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                GalleryComponents.divider(state.vertical()),
                GalleryComponents.text(m.menuRenderer(), 10.5f, 700, true).maxLines(1),
                backendControl(host, session));

        var rail = Box.create();
        rail.width(state.vertical() ? 268f : 218f);
        if (state.vertical()) {
            rail.child(Row.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                    FlexItem.grow(1).applyTo(navScroll),
                    footer));
        } else {
            rail.child(Flex.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(FlexItem.grow(1).applyTo(navScroll), footer));
        }
        rail.style(s -> s.paddingInline(12f).paddingBlock(14f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(rail.environment()).palette().surface())));
        return rail;
    }

    /// Descriptor for one sidebar navigation destination.
    @NotNullByDefault
    private record NavSpec(int page, GalleryIcons.Icon icon, String label) {}

    /// Builds a static grouped sidebar navigation section.
    private Widget navGroup(String caption, List<NavSpec> specs) {
        var list = new ArrayList<Widget>(specs.size() + 1);
        list.add(Box.create().style(s -> s.paddingInline(10f).paddingBlock(6f))
                .child(GalleryComponents.text(caption, 10f, 700, true).maxLines(1)));
        for (var spec : specs) {
            var selected = Signal.computed(() -> state.page.get() == spec.page());
            list.add(new GalleryComponents.NavItem(selected, spec.icon(), spec.label(), () -> {
                state.page.set(spec.page());
                state.statusMessage.set(state.messages().opened(spec.label()));
            }));
        }
        return Flex.create(FlexDirection.BLOCK).gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(list.toArray(Widget[]::new));
    }

    /// Builds the quiet bottom status strip reporting live status, mirroring state, active UI font, and locale.
    private Widget buildStatusBar(StudioMessages m) {
        var left = GalleryComponents.boundText(() -> state.statusMessage.get().isEmpty()
                ? m.ready() : state.statusMessage.get(), 11.5f, 400, true).maxLines(1);

        var rightItems = new ArrayList<Widget>();
        if (state.mirroring) {
            rightItems.add(TextWidget.bind(() -> {
                int v = state.viewers.get();
                int c = state.controllers.get();
                return v + c == 0 ? "" : m.mirror(v, c);
            }).maxLines(1).style(s -> s.fontSize(11.5f).fontWeight(600).foreground(Color.argb8(0xffe04b38))));
        }
        rightItems.add(GalleryComponents.boundText(state::uiFontDisplayLabel, 11.5f, 500, true).maxLines(1));
        rightItems.add(GalleryComponents.text("·", 11.5f, 400, true));
        rightItems.add(GalleryComponents.boundText(() -> {
            var loc = state.locale.get();
            String dir = loc.getScript().equals("Mong") ? "V-LR" : state.messages().isRightToLeft() ? "RTL" : "LTR";
            return loc.toLanguageTag() + " " + dir;
        }, 11.5f, 500, true).maxLines(1));

        var bar = Box.create().child(
                Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        FlexItem.grow(1).applyTo(left),
                        Flex.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                                .children(rightItems.toArray(Widget[]::new))));
        bar.style(s -> s.paddingInline(16f).paddingBlock(6f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(bar.environment()).palette().surface())));
        return bar;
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
        var close = ActionButton.of(m.done(), () -> host.eventLoop().post(this::dismiss))
                .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL);
        var content = Flex.create(FlexDirection.BLOCK).gap(10f).children(
                GalleryComponents.text(m.ctSummary(), 16f, 600, false),
                GalleryComponents.boundText(() -> m.ctProjectName() + ": " + state.projectName.get(), 12.5f, 500, false),
                GalleryComponents.boundText(() -> m.ctEnv() + ": " + state.environment.get(), 12.5f, 400, true),
                GalleryComponents.boundText(() -> m.ctTier() + ": " + state.tier.get(), 12.5f, 400, true),
                GalleryComponents.boundText(() -> m.ctThreshold() + ": " + Math.round(state.alertThreshold.get()) + "%", 12.5f, 400, true),
                close);
        var box = Box.create().child(content);
        box.style(s -> s
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(box.environment()).palette().surfaceElevated()))
                .paddingInline(18f).paddingBlock(16f).borderWidth(1f).rounded(12f)
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(box.environment()).palette().border()));
        popup = session.openPopup(anchor, new Size(272, 240), box);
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
        var anchor = new PopupAnchor(bounds, new Point(0, 6), PopupFlipRule.FLIP_BOTH);
        Consumer<String> onLoaded = switch (mode) {
            case UI -> this::selectUiFont;
            case EDITOR -> state.editorFontFamily::set;
            case SPECIMEN -> primary -> {
                state.specimenFontFamily.set(primary);
                state.page.set(GalleryState.PAGE_TYPOGRAPHY);
            };
        };
        var view = FontPicker.buildPopupContent(state, fonts, mode, selected, onSelect,
                () -> chooseFontFile(window, session, jobs, fonts, onLoaded),
                () -> host.eventLoop().post(this::dismiss),
                () -> host.eventLoop().post(() -> {
                    if (activeFontPicker.peek() == owner) activeFontPicker.set(null);
                }));
        var opened = session.openPopup(anchor, new Size(360, 408), view.root());
        popup = opened;
        activeFontPicker.set(owner);
        opened.runtime().scheduleAfterCommit(() -> {
            if (view.searchInput().isMounted()) {
                opened.runtime().focusManager().requestFocus(new FocusTarget(view.searchInput()), true);
            }
        });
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
    private void exportPdfAsync(WindowSurface window, WindowHostSession session, ExecutorService jobs,
                                DemoFonts fonts, DemoImageStore imageStore) {
        @Nullable var scene = session.runtime().lastScene();
        if (scene == null) return;
        exportScenePdfAsync(scene, "oruto-gallery-export.pdf", window, session, jobs, fonts, imageStore);
    }

    /// Exports a specific immutable {@link Scene} snapshot (full window or isolated chart) to vector PDF.
    private void exportScenePdfAsync(org.glavo.oruto.scene.tree.Scene scene, String defaultFileName,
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
                        PdfExporter.exportFile(scene, target, m.appTitle(), fonts, imageStore, session);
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
                    .presenterFactory(surface -> SurfacePresenter.cpu(new CpuSurfacePresenter(fonts.resources(imageStore)))));
            inspector.surface().setVisible(true);
            inspector.surface().requestWakeup();
        });
    }

    /// Runs the browser event loop and hibernates cleanly before teardown.
    private static void runBrowser(WindowHostSession session,
                                   @Nullable RemoteGpuCapability remote, Runnable loop) {
        try {
            loop.run();
        } finally {
            if (remote != null) remote.setRemoteGpuStateListener(null);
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
            ImageCodecRegistry.withBuiltins().encode(ImageFormat.PNG, pixels, EncodeOptions.defaults(), out);
        }
    }

    /// Matches the small menu targets using Gallery's custom vector artwork.
    private static IconButton headerButton(Supplier<GalleryIcons.Icon> icon, String name, Runnable action) {
        return IconButton.custom((canvas, bounds, tint, stroke) ->
                GalleryIcons.paint(canvas, icon.get(), bounds, tint, stroke), name, action).size(ControlSize.S);
    }

    /// Window commands reuse the same state transitions as the menu bar.
    private CommandPalette launcher(PlatformHost host, WindowHostSession session, WindowSurface window,
                                    ExecutorService jobs, DemoFonts fonts, DemoImageStore imageStore,
                                    @Nullable DevToolsSession tools, StudioMessages m, Runnable reset) {
        var commands = new ArrayList<CommandItem>();
        var pages = List.of(m.navOverview(), m.navControls(), m.navTypography(), m.navCollections(),
                m.navEditor(), m.navGraphics(), m.navWebview(), m.navDesktop(), m.navCharts());
        for (int i = 0; i < pages.size(); i++) {
            int page = i;
            commands.add(CommandItem.of("page-" + page, pages.get(page), () -> state.page.set(page))
                    .withGroup(m.cmdNavigate()).withIcon(StandardIcon.CHEVRON_RIGHT));
        }
        for (var pack : GalleryState.ThemePack.values()) {
            commands.add(CommandItem.of("pack-" + pack.name(), pack.label(m), () -> state.themePack.set(pack))
                    .withGroup(m.menuTheme()).withKeywords(pack.name()));
        }
        commands.add(CommandItem.of("system", m.followSystem(), () -> followSystem(session))
                .withGroup(m.menuTheme()));
        for (var appearance : Spectrum2Appearance.values()) {
            String label = GalleryState.appearanceLabel(appearance, m);
            commands.add(CommandItem.of(appearance.name(), label, () -> state.selectAppearance(appearance))
                    .withGroup(appearance == Spectrum2Appearance.DARKEST ? m.themeSpectrum() : m.menuTheme()));
        }
        for (var accent : Spectrum2Accent.values()) {
            commands.add(CommandItem.of("accent-" + accent.name(), GalleryState.accentLabel(accent, m),
                    () -> state.selectAccent(accent)).withGroup(m.themeSpectrum() + " · " + m.ctColorPicker())
                    .withKeywords(accent.name(), "spectrum2"));
        }
        for (var density : Density.values()) {
            commands.add(CommandItem.of(density.name(), densityLabel(density, m),
                    () -> state.density.set(density)).withGroup(m.menuDensity()));
        }
        commands.add(CommandItem.of("writing", m.menuChineseVertical(),
                () -> state.setChineseVertical(!state.verticalRl())).withGroup(m.menuView()));
        commands.add(CommandItem.of("automatic", m.menuAutomatic(), () -> state.selectLanguage(null))
                .withGroup(m.menuLanguage()));
        for (var locale : StudioMessages.supportedLocales()) {
            String label = switch (locale.getLanguage()) {
                case "zh" -> "简体中文";
                case "ja" -> "日本語";
                case "ar" -> "العربية";
                case "mn" -> "ᠮᠣᠩᠭᠣᠯ ᠪᠢᠴᠢᠭ";
                default -> "English";
            };
            commands.add(CommandItem.of(locale.toLanguageTag(), label, () -> state.selectLanguage(locale))
                    .withKeywords(locale.toLanguageTag()).withGroup(m.menuLanguage()));
        }
        for (var option : effectiveOptions(state.backendId.peek())) {
            commands.add(CommandItem.of("renderer-" + option.id(), backendLabel(option), () ->
                    host.eventLoop().post(() -> {
                        if (session.runtime().isClosed()) return;
                        var result = switchTo(session, option.id());
                        session.runtime().runEventBatch(() -> reportSwitch(option, result));
                    })).withGroup(m.menuRenderer()).withKeywords(option.id()));
        }
        if (tools != null) commands.add(CommandItem.of("inspector", m.menuDevtools(), "F12", tools::toggle)
                .withGroup(m.cmdTools()));
        commands.add(CommandItem.of("export-pdf", m.menuExportPdf(),
                () -> exportPdfAsync(window, session, jobs, fonts, imageStore)).withGroup(m.cmdTools()));
        commands.add(CommandItem.of("synced-inspector", m.mwOpen(), () -> state.openSyncedInspector.run())
                .withGroup(m.cmdTools()));
        commands.add(CommandItem.of("reset", m.menuResetState(), reset).withGroup(m.cmdTools()));
        return CommandPalette.of(commands).placeholder(m.cmdSearch()).emptyText(m.cmdEmpty()).footerHint(m.cmdHint());
    }
}
