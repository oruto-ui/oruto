package org.glavo.oruto.example.gallery;

import org.glavo.oruto.widgets.PresentationDetent;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.devtools.DevToolsSession;
import org.glavo.oruto.platform.web.WebMirrorConfig;
import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.RemoteEndpointCapability;
import org.glavo.oruto.spi.surface.HibernationCapability;
import org.glavo.oruto.spi.surface.HostKeyAction;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.glavo.oruto.spi.surface.HostPointerAction;
import org.glavo.oruto.spi.surface.HostPointerEvent;
import org.glavo.oruto.spi.surface.HostPointerKind;
import org.glavo.oruto.spi.surface.RemoteGPUCapability;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.text.FontSlant;
import org.glavo.oruto.text.FontSynthesis;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.spectrum2.Spectrum2Accent;
import org.glavo.oruto.theme.spectrum2.Spectrum2Appearance;
import org.glavo.oruto.theme.spectrum2.Spectrum2Theme;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Function;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Automated smoke, backend-switch, i18n, and allocation-budget verification routines decoupled from the UI shell.
@NotNullByDefault
final class DemoSmokeHarness {
    /// Utility container only.
    private DemoSmokeHarness() {}

    /// Executes standard smoke verification across DevTools, all 7 rooms and sub-tabs, hibernation, and probes.
    static void runSmoke(PlatformHost host, WindowSurface window, WindowHostSession session,
                         DemoPresenter presenter, @Nullable DevToolsSession tools, GalleryState state,
                         CaptureUtility utility, boolean browser, boolean accelerate,
                         @Nullable RemoteGPUCapability remote, @Nullable GPUBackend hal, String backend,
                         @Nullable NativeMirror mirror, @Nullable WebMirrorConfig mirrorConfig,
                         @Nullable RemoteEndpointCapability endpoint,
                         Function<String, BackendSwitchResult> switcher, Runnable runBrowserLoop) {
        if (browser) WebDemoProbe.awaitPresentation(session);
        long first = session.presentedCommitVersion();
        if (tools != null) {
            if (!tools.isOpen()) throw new IllegalStateException("Inspector did not open");
            session.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 123, 0, null, 0, host.nanoTime(), 0x45, null, null, false));
            session.commit();
            if (tools.isOpen()) throw new IllegalStateException("F12 did not close inspector");
            session.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 'D', 0, null,
                    KeyEvent.ALT | KeyEvent.SHIFT, host.nanoTime(), 0x07, "d", "D", false));
            session.commit();
            if (!tools.isOpen()) throw new IllegalStateException("Alt+Shift+D did not open inspector");
            tools.triggerHotRemount();
            session.commit();
            if (tools.reload().reloadCount() != 1) throw new IllegalStateException("Remount failed");
        }
        session.runtime().runEventBatch(() -> {
            state.appearance.set(Spectrum2Appearance.DARK);
            state.density.set(Density.COMPACT);
        });
        session.commit();
        utility.checkPreview();
        int[][] visits = {
                {GalleryState.PAGE_DESIGN, 0}, {GalleryState.PAGE_DESIGN, 1}, {GalleryState.PAGE_DESIGN, 2},
                {GalleryState.PAGE_DESIGN, 3},
                {GalleryState.PAGE_TYPOGRAPHY, 0},
                {GalleryState.PAGE_DATA, 0}, {GalleryState.PAGE_DATA, 1}, {GalleryState.PAGE_DATA, 2},
                {GalleryState.PAGE_DATA, 3}, {GalleryState.PAGE_DATA, 4},
                {GalleryState.PAGE_DATA, GalleryState.DATA_TAB_WRITER},
                {GalleryState.PAGE_GRAPHICS, 0}, {GalleryState.PAGE_GRAPHICS, 1},
                {GalleryState.PAGE_GRAPHICS, 2}, {GalleryState.PAGE_GRAPHICS, 3},
                {GalleryState.PAGE_PLATFORM, 0}, {GalleryState.PAGE_PLATFORM, 1},
                {GalleryState.PAGE_PLATFORM, 2}, {GalleryState.PAGE_PLATFORM, 3},
                {GalleryState.PAGE_CATALOG, 0},
                {GalleryState.PAGE_OVERVIEW, 0}
        };
        for (int[] visit : visits) {
            int page = visit[0];
            int tab = visit[1];
            session.runtime().runEventBatch(() -> state.openRoomAndTab(page, tab));
            session.commit();
            if (page == GalleryState.PAGE_CATALOG) {
                session.runtime().runEventBatch(() -> state.catalogCompareMode.set(true));
                session.commit();
                if (session.runtime().lastFailure() != null) {
                    throw new IllegalStateException("Catalog compare mode failed", session.runtime().lastFailure());
                }
                session.runtime().runEventBatch(() -> state.catalogCompareMode.set(false));
                session.commit();
            }
            if (page == GalleryState.PAGE_DATA && tab == GalleryState.DATA_TAB_EDITOR) {
                for (String family : List.of("sans-serif", "monospace")) {
                    long before = session.runtime().commitVersion();
                    session.runtime().runEventBatch(() -> state.editorFontFamily.set(family));
                    session.commit();
                    if (session.runtime().lastFailure() != null) {
                        throw new IllegalStateException("Editor font switch failed: " + family,
                                session.runtime().lastFailure());
                    }
                    if (session.runtime().commitVersion() <= before) {
                        throw new IllegalStateException("Editor font switch did not commit: " + family);
                    }
                }
            }
            if (session.runtime().lastFailure() != null) {
                throw new IllegalStateException("Cannot open room " + page + " tab " + tab,
                        session.runtime().lastFailure());
            }
        }
        boolean gpu = presenter.usingGPU();
        var lifecycle = Objects.requireNonNull(window.queryCapability(HibernationCapability.class));
        lifecycle.hibernate();
        if (presenter.usingGPU()) throw new IllegalStateException("GPU retained during hibernation");
        lifecycle.resume();
        session.commit();
        if (browser) WebDemoProbe.awaitPresentation(session);
        if (session.presentedCommitVersion() != session.runtime().commitVersion()) {
            throw new IllegalStateException("Missing presentation after resume");
        }
        if (gpu && !presenter.usingGPU()) throw new IllegalStateException("GPU did not resume");
        if (hal != null && !backend.equals("auto") && !presenter.usingGPU()) {
            throw new IllegalStateException("Gallery fell back to CPU");
        }
        if (first == 0 || session.presentedCommitVersion() <= first || session.runtime().lastFailure() != null) {
            throw new IllegalStateException("Gallery did not update", session.runtime().lastFailure());
        }
        if (mirror != null) mirror.smoke(host, Objects.requireNonNull(mirrorConfig).webGPUEnabled());
        if (endpoint != null && endpoint.endpointURI() != null) {
            runBrowserLoop.run();
        }
        if (!browser && tools == null) checkMotion(host, session, state);
    }

    /// Verifies live state, focus, animation, scroll position, and documents survive runtime backend switches.
    static void checkSwitching(PlatformHost host, WindowHostSession session, DemoPresenter presenter,
                               GalleryState state, @Unmodifiable List<BackendOption> options,
                               Function<String, BackendSwitchResult> switcher) {
        var ui = session.runtime();
        var clock = new AtomicLong(host.nanoTime());
        ui.setFrameClock(ignored -> clock.addAndGet(16_666_667L));
        ui.runEventBatch(() -> state.typeHeadline.set("Edited sample"));
        session.commit();
        // Exercise pause/resume (or start) so the motion button holds focus and hero remains active.
        if (state.heroAnimating.peek()) clickMotionButton(host, session);
        clickMotionButton(host, session);
        var scroll = Objects.requireNonNull(ui.lastHitTestSnapshot()).entries().stream()
                .map(e -> e.widget()).filter(w -> w instanceof ScrollViewWidget sv && "gallery.workspaceScroll".equals(sv.testTag()))
                .map(w -> (ScrollViewWidget) w).findFirst().orElseThrow();
        scroll.scrollBy(0, 12);
        session.commit();
        var focus = Objects.requireNonNull(ui.focusManager().currentFocus());
        double offset = scroll.scrollY();
        boolean nativeGpu = options.stream().anyMatch(o -> o.id().equals("d3d11"));
        if (nativeGpu && !presenter.usingGPU()) throw new AssertionError("Missing initial D3D11 frame");
        var choices = new ArrayList<>(List.of("unknown", "cpu"));
        if (nativeGpu) {
            choices.add("d3d11");
            if (options.stream().anyMatch(o -> o.id().equals("vulkan"))) {
                choices.add("vulkan");
            }
            if (options.stream().anyMatch(o -> o.id().equals("opengl"))) {
                choices.add("opengl");
            }
            choices.addAll(List.of("cpu", "d3d11"));
        }
        choices.add("unknown");
        for (var id : choices) {
            long version = session.presentedCommitVersion();
            float phase = state.heroPhase.peek();
            String previous = presenter.activeBackendId();
            String expected = id.equals("unknown") ? previous : id;
            var result = switcher.apply(id);
            if (!expected.equals(result.active().id()) || result.switched() == previous.equals(expected)
                    || (id.equals("unknown") && result.message() == null)) {
                throw new AssertionError(result);
            }
            session.commit();
            if (session.presentedCommitVersion() <= version || presenter.usingGPU() != result.active().gpu()
                    || !state.typeHeadline.peek().equals("Edited sample") || !state.heroAnimating.peek()
                    || state.heroPhase.peek() == phase || state.page.peek() != GalleryState.PAGE_OVERVIEW
                    || !focus.equals(ui.focusManager().currentFocus()) || offset != scroll.scrollY()) {
                throw new AssertionError("Gallery state changed during " + result);
            }
            System.out.println("Verified backend " + expected);
        }
        ui.runEventBatch(() -> {
            state.heroAnimating.set(false);
            state.document.insert(0, "Unsaved draft");
        });
        var draft = state.document.snapshot();
        for (int[] target : new int[][]{{GalleryState.PAGE_DATA, GalleryState.DATA_TAB_EDITOR},
                {GalleryState.PAGE_GRAPHICS, GalleryState.GRAPHICS_TAB_STUDIO}}) {
            int page = target[0];
            int tab = target[1];
            ui.runEventBatch(() -> state.openRoomAndTab(page, tab));
            session.commit();
            long before = session.presentedCommitVersion();
            String id = nativeGpu && page == GalleryState.PAGE_GRAPHICS ? "d3d11" : "cpu";
            var result = switcher.apply(id);
            session.commit();
            if (!id.equals(presenter.activeBackendId()) || state.page.peek() != page
                    || state.document.snapshot() != draft || session.presentedCommitVersion() <= before
                    || ui.lastFailure() != null) {
                throw new AssertionError("Page handoff failed: " + result, ui.lastFailure());
            }
        }
        checkThemePacks(session, state);
    }

    /// Round-trips an edited field between skin families without remounting it.
    private static void checkThemePacks(WindowHostSession session, GalleryState state) {
        var ui = session.runtime();
        ui.runEventBatch(() -> {
            state.openRoomAndTab(GalleryState.PAGE_DESIGN, GalleryState.DESIGN_TAB_FORM);
            state.density.set(Density.COMPACT);
            state.selectAppearance(Spectrum2Appearance.DARK);
        });
        session.commit();
        var root = Objects.requireNonNull(ui.root());
        var input = (TextInput) Objects.requireNonNull(tagged(root, "gallery.projectName"));
        var packs = (SegmentedControlWidget<?>) Objects.requireNonNull(tagged(root, "gallery.themePack"));
        var mount = input.mountId();
        ui.runEventBatch(() -> {
            input.requestText("Edited project");
            state.selectAccent(Spectrum2Accent.PURPLE);
            state.selectAppearance(Spectrum2Appearance.DARKEST);
        });
        session.commit();
        for (var pack : GalleryState.ThemePack.values()) {
            ui.runEventBatch(() -> {
                if (!packs.performAction(packs.part(pack.ordinal()), SemanticAction.CLICK, null)
                        || state.themePack.peek() != pack) {
                    throw new AssertionError("Cannot select theme pack " + pack);
                }
            });
            session.commit();
            var current = Theme.from(input.environment());
            if (pack == GalleryState.ThemePack.MATERIAL3) {
                if (!input.isMounted() || !mount.equals(input.mountId()) || !"Edited project".equals(input.text())
                        || current.density() != Density.COMPACT
                        || current.skins() != org.glavo.oruto.theme.material3.Material3Theme.skins()
                        || current.extension(org.glavo.oruto.theme.material3.Material3Tokens.class) == null
                        || ui.lastFailure() != null) {
                    throw new AssertionError("Theme pack switch failed: " + pack, ui.lastFailure());
                }
                continue;
            }
            if (pack == GalleryState.ThemePack.FLUENT2) {
                if (!input.isMounted() || !mount.equals(input.mountId()) || !"Edited project".equals(input.text())
                        || current.density() != Density.COMPACT
                        || current.skins() != org.glavo.oruto.theme.fluent2.Fluent2Theme.skins()
                        || ui.lastFailure() != null) {
                    throw new AssertionError("Theme pack switch failed: " + pack, ui.lastFailure());
                }
                continue;
            }
            var expected = pack == GalleryState.ThemePack.ORUTO
                    ? Themes.dark() : Spectrum2Theme.darkest(Spectrum2Accent.PURPLE);
            if (!input.isMounted() || !mount.equals(input.mountId()) || !"Edited project".equals(input.text())
                    || current.density() != Density.COMPACT || current.skins() != expected.skins()
                    || !current.palette().equals(expected.palette()) || ui.lastFailure() != null) {
                throw new AssertionError("Theme pack switch failed: " + pack, ui.lastFailure());
            }
        }
        checkMaterialCatalog(session, state);
    }

    /// Mounts the live Material catalog and exercises the window overlay hosts.
    private static void checkMaterialCatalog(WindowHostSession session, GalleryState state) {
        var ui = session.runtime();
        ui.runEventBatch(() -> {
            state.themePack.set(GalleryState.ThemePack.MATERIAL3);
            state.openRoomAndTab(GalleryState.PAGE_DESIGN, GalleryState.DESIGN_TAB_MATERIAL3);
        });
        session.commit();
        session.commit();
        if (ui.lastFailure() != null || tagged(Objects.requireNonNull(ui.root()), "gallery.material3.hero") == null) {
            throw new AssertionError("Material catalog failed to mount", ui.lastFailure());
        }
        ui.runEventBatch(() -> state.m3DialogOpen.set(true));
        session.commit();
        ui.runEventBatch(() -> {
            state.m3DialogOpen.set(false);
            state.m3SheetDetent.set(PresentationDetent.MEDIUM);
        });
        session.commit();
        session.commit();
        ui.runEventBatch(() -> {
            state.m3SheetDetent.set(null);
            state.m3SnackbarMessage.set("Saved");
        });
        session.commit();
        if (ui.lastFailure() != null) throw new AssertionError("Material overlay failure", ui.lastFailure());
    }

    /// Finds a mounted control even when it is outside the current scroll viewport.
    private static @Nullable Widget tagged(Widget widget, String tag) {
        if (tag.equals(widget.testTag())) return widget;
        for (var child : widget.children()) {
            @Nullable var match = tagged(child, tag);
            if (match != null) return match;
        }
        return null;
    }

    /// Samples steady-state allocation and live heap usage during Overview hero animation.
    static void profilePlayback(PlatformHost host, WindowHostSession session,
                                DemoPresenter presenter, GalleryState state) {
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        var clock = new AtomicLong(host.nanoTime());
        session.runtime().setFrameClock(ignored -> clock.addAndGet(16_666_667L));
        long pid = ProcessHandle.current().pid();
        long pauseMs = Long.getLong("oruto.demo.profilePauseMs", 0L);
        System.out.println("idle " + pid);
        if (pauseMs > 0L) LockSupport.parkNanos(pauseMs * 1_000_000L);
        if (!state.heroAnimating.peek()) clickMotionButton(host, session);
        double initial = state.heroPhase.peek();
        long before = bean.getCurrentThreadAllocatedBytes();
        long time = System.nanoTime();
        long warm = 0L;
        long measured = 0L;
        for (int i = 1; i <= 600; i++) {
            session.commit();
            if (i == 20) warm = bean.getCurrentThreadAllocatedBytes();
            if (i == 120) measured = bean.getCurrentThreadAllocatedBytes() - warm;
        }
        long elapsed = System.nanoTime() - time;
        long allocated = bean.getCurrentThreadAllocatedBytes() - before;
        if (!presenter.usingGPU() || state.heroPhase.peek() == initial || session.runtime().lastFailure() != null) {
            throw new IllegalStateException("Motion did not advance on GPU", session.runtime().lastFailure());
        }
        System.out.println("play " + pid + " " + allocated + " " + elapsed + " " + state.heroPhase.peek());
        if (pauseMs > 0L) LockSupport.parkNanos(pauseMs * 1_000_000L);
        System.gc();
        long live = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
        System.out.println("budget " + measured + " " + live);
    }

    /// Exercises live locale, RTL, and Mongolian vertical round trips on a single mounted window.
    static void checkLanguages(WindowHostSession session, GalleryState state, boolean fullRoundTrip) {
        var ui = session.runtime();
        var root = Objects.requireNonNull(ui.root());
        var subscription = ui.semanticsBus().subscribe(patch -> {});
        root.mountScope().onDispose(subscription::close);
        int page = state.page.peek();
        var display = Locale.getDefault(Locale.Category.DISPLAY);
        var draft = state.document.snapshot().fullText();
        var expected = StudioMessages.forLocale(display);
        if (!root.environment().get(Environment.LOCALE).equals(expected.locale())
                || !containsText(root, expected.navDiscover())) {
            throw new AssertionError("Incorrect initial language");
        }
        if (!draft.contains(expected.edSampleTitle())) {
            throw new AssertionError("Incorrect initial document");
        }
        System.out.println("Automatic language " + expected.locale().toLanguageTag());
        if (!fullRoundTrip) return;
        ui.runEventBatch(() -> state.typeHeadline.set("Edited sample"));
        for (String tag : List.of("en", "zh-CN", "ja", "ar", "mn-Mong", "en")) {
            var locale = Locale.forLanguageTag(tag);
            ui.runEventBatch(() -> state.selectLanguage(locale));
            session.commit();
            session.commit();
            var m = state.messages();
            var direction = tag.equals("ar") ? TextDirection.RTL : TextDirection.LTR;
            var writingMode = tag.equals("mn-Mong") ? WritingMode.VERTICAL_LR : WritingMode.HORIZONTAL_TB;
            if (ui.root() != root
                    || !root.environment().get(Environment.LOCALE).equals(locale)
                    || root.environment().get(Environment.TEXT_DIRECTION) != direction
                    || root.environment().get(Environment.WRITING_MODE) != writingMode
                    || !containsText(root, m.ovSubtitle())
                    || !containsText(root, m.itemCount(GalleryState.CATALOG_SIZE))
                    || ui.semanticsBus().nodes().stream().noneMatch(node -> m.menuView().equals(node.name()))
                    || ui.semanticsBus().nodes().stream().noneMatch(node ->
                            (state.heroAnimating.peek() ? m.ovPause() : m.ovAnimate()).equals(node.name()))
                    || ui.semanticsBus().nodes().stream().noneMatch(node -> m.navOverview().equals(node.name()))
                    || !state.typeHeadline.peek().equals("Edited sample")
                    || state.page.peek() != page
                    || !state.document.snapshot().fullText().equals(draft)) {
                throw new AssertionError("Locale switch failed for " + tag + " "
                        + root.environment().get(Environment.LOCALE) + " "
                        + root.environment().get(Environment.TEXT_DIRECTION));
            }
            if (tag.equals("ar") && LongStream.of(0, 1, 2, 3, 11, 100)
                    .mapToObj(m::itemCount).distinct().count() != 6) {
                throw new AssertionError("Expected 6 distinct Arabic plural forms");
            }
            if (tag.equals("zh-CN")) {
                ui.runEventBatch(() -> state.setChineseVertical(true));
                session.commit();
                session.commit();
                if (root.environment().get(Environment.WRITING_MODE) != WritingMode.VERTICAL_RL)
                    throw new AssertionError("Vertical Chinese was not applied");
                var hits = Objects.requireNonNull(ui.lastHitTestSnapshot());
                var viewport = hits.entries().stream()
                        .filter(e -> "gallery.workspaceScroll".equals(e.widget().testTag())).findFirst().orElseThrow();
                var scroll = (ScrollViewWidget) viewport.widget();
                var bounds = viewport.worldBounds();
                double start = scroll.scrollX();
                if (start > 0) {
                    session.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.SCROLL,
                            bounds.centerX(), bounds.centerY(), 0, 48, 0, 0, 0, System.nanoTime()));
                    session.commit();
                    if (scroll.scrollX() >= start) throw new AssertionError("Expected leftward scrolling");
                }
                for (int i = 0; i < GalleryState.PAGE_COUNT; i++) {
                    int index = i;
                    ui.runEventBatch(() -> state.page.set(index));
                    session.commit();
                    if (ui.lastFailure() != null) throw new AssertionError("Chinese page " + i, ui.lastFailure());
                }
                checkLocalizedSpectrum(session, state);
                ui.runEventBatch(() -> {
                    state.page.set(page);
                    state.setChineseVertical(false);
                });
                session.commit();
                session.commit();
                if (root.environment().get(Environment.WRITING_MODE) != WritingMode.HORIZONTAL_TB
                        || !state.document.snapshot().fullText().equals(draft))
                    throw new AssertionError("Chinese writing mode round trip failed");
            }
            if (tag.equals("mn-Mong")) {
                var fonts = root.environment().get(TextWidget.FONTS);
                if (fonts.resolve(0x182e).face().glyphId(0x182e) == 0) {
                    throw new AssertionError("Mongolian font unavailable");
                }
                var bundled = Objects.requireNonNull(root.environment().get(Environment.FONT_MANAGER))
                        .resolveChain(List.of("Noto Sans Mongolian"), 400, FontSlant.NORMAL,
                                FontSynthesis.NONE, locale);
                if (bundled.resolve(0x182e).face().glyphId(0x182e) == 0) {
                    throw new AssertionError("Bundled Mongolian fallback unavailable");
                }
                var hits = Objects.requireNonNull(ui.lastHitTestSnapshot());
                var entry = hits.entries().stream()
                        .filter(e -> "gallery.motion".equals(e.widget().testTag())).findFirst().orElseThrow();
                var bounds = entry.worldBounds();
                if (bounds.height() <= bounds.width() || !entry.clipBounds().contains(bounds.centerX(), bounds.centerY())) {
                    throw new AssertionError("Vertical motion button not reachable: " + bounds);
                }
                var scroll = hits.entries().stream()
                        .map(e -> e.widget()).filter(w -> w instanceof ScrollViewWidget sv && "gallery.workspaceScroll".equals(sv.testTag()))
                        .map(w -> (ScrollViewWidget) w).findFirst().orElseThrow();
                session.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.SCROLL,
                        bounds.centerX(), bounds.centerY(), 0, 48, 0, 0, 0, System.nanoTime()));
                session.commit();
                if (scroll.scrollX() <= 0 || scroll.scrollY() != 0) {
                    throw new AssertionError("Vertical wheel mapping failed: x=" + scroll.scrollX() + " y=" + scroll.scrollY());
                }
                checkMongolianLabels(session);
                for (int i = 1; i < GalleryState.PAGE_COUNT; i++) {
                    int index = i;
                    ui.runEventBatch(() -> state.page.set(index));
                    session.commit();
                    checkMongolianLabels(session);
                    if (ui.lastFailure() != null) throw new AssertionError("Page " + i, ui.lastFailure());
                }
                ui.runEventBatch(() -> state.page.set(page));
                session.commit();
            }
            checkLocalizedSpectrum(session, state);
            System.out.println("Verified language " + tag + " " + direction);
        }
        try {
            Locale.setDefault(Locale.Category.DISPLAY, Locale.JAPAN);
            reactivate(session);
            if (!state.messages().locale().equals(Locale.ENGLISH)) {
                throw new AssertionError("Manual language was overridden");
            }
            ui.runEventBatch(() -> state.selectLanguage(null));
            session.commit();
            if (!containsText(root, StudioMessages.forLocale(Locale.JAPANESE).navDiscover())) {
                throw new AssertionError("Automatic language was not restored");
            }
            Locale.setDefault(Locale.Category.DISPLAY, Locale.forLanguageTag("ar-EG"));
            reactivate(session);
            if (root.environment().get(Environment.TEXT_DIRECTION) != TextDirection.RTL
                    || !state.typeHeadline.peek().equals("Edited sample")
                    || state.page.peek() != page) {
                throw new AssertionError("Display language change was not applied");
            }
        } finally {
            Locale.setDefault(Locale.Category.DISPLAY, display);
        }
    }

    /// Verifies Overview motion runs by default, pauses on the first click, and resumes on the second.
    private static void checkMotion(PlatformHost host, WindowHostSession session, GalleryState state) {
        var ui = session.runtime();
        float start = state.heroPhase.peek();
        var clock = new AtomicLong(host.nanoTime());
        ui.setFrameClock(ignored -> clock.addAndGet(16_666_667L));
        try {
            session.commit();
            session.commit();
            if (!state.heroAnimating.peek() || state.heroPhase.peek() == start) {
                throw new IllegalStateException("Hero animation did not run by default");
            }
            clickMotionButton(host, session);
            if (state.heroAnimating.peek()) {
                throw new IllegalStateException("Pause Motion did not stop hero animation");
            }
            float paused = state.heroPhase.peek();
            clickMotionButton(host, session);
            session.commit();
            session.commit();
            if (!state.heroAnimating.peek() || state.heroPhase.peek() == paused) {
                throw new IllegalStateException("Resume Motion did not advance hero animation");
            }
        } finally {
            ui.setFrameClock(null);
        }
    }

    /// Re-queries the live motion button geometry and dispatches pointer down/up with capture checks.
    private static void clickMotionButton(PlatformHost host, WindowHostSession session) {
        var ui = session.runtime();
        var button = Objects.requireNonNull(ui.lastHitTestSnapshot()).entries().stream()
                .filter(e -> e.widget() instanceof ActionButtonWidget b && "gallery.motion".equals(b.testTag()))
                .findFirst().orElseThrow();
        var bounds = button.worldBounds();
        for (var action : List.of(HostPointerAction.DOWN, HostPointerAction.UP)) {
            boolean down = action == HostPointerAction.DOWN;
            session.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, action,
                    bounds.centerX(), bounds.centerY(), 0, 0, 1, down ? 1 : 0, 0, host.nanoTime()));
            session.commit();
            var target = ui.inputDispatcher().capturedTarget(1);
            if (down ? target == null || target.widget() != button.widget() : target != null) {
                throw new IllegalStateException("Incorrect motion button pointer capture after " + action);
            }
        }
    }

    /// Checks visible mounted TextWidget and Badge strings recursively.
    private static boolean containsText(Widget widget, String value) {
        if (widget instanceof TextWidget text && text.text().contains(value)) return true;
        if (widget instanceof org.glavo.oruto.widgets.BadgeWidget badge && badge.label().contains(value)) return true;
        for (var child : widget.children()) {
            if (containsText(child, value)) return true;
        }
        return false;
    }

    /// Simulates returning to the window after an OS display locale change.
    private static void reactivate(WindowHostSession session) {
        session.onFocusChanged(false);
        session.commit();
        session.onFocusChanged(true);
        session.commit();
        session.commit();
    }

    /// Exercises the localized Spectrum selectors with the host's real font chain and writing mode.
    private static void checkLocalizedSpectrum(WindowHostSession session, GalleryState state) {
        var ui = session.runtime();
        int page = state.page.peek();
        var pack = state.themePack.peek();
        ui.runEventBatch(() -> {
            state.openRoomAndTab(GalleryState.PAGE_DESIGN, GalleryState.DESIGN_TAB_FORM);
            state.themePack.set(GalleryState.ThemePack.SPECTRUM2);
        });
        session.commit();
        if (ui.lastFailure() != null) throw new AssertionError("Localized Spectrum controls", ui.lastFailure());
        if (state.locale.peek().toLanguageTag().equals("mn-Mong")) checkMongolianLabels(session);
        ui.runEventBatch(() -> {
            state.themePack.set(pack);
            state.page.set(page);
        });
        session.commit();
    }

    /// Rejects missing glyphs in visible labels during Traditional Mongolian verification.
    private static void checkMongolianLabels(WindowHostSession session) {
        var snapshot = Objects.requireNonNull(session.runtime().lastHitTestSnapshot());
        for (var entry : snapshot.entries()) {
            if (!(entry.widget() instanceof TextWidget label)
                    || entry.worldBounds().intersect(entry.clipBounds()).isEmpty()) continue;
            var layout = label.lastLayoutResult();
            if (layout == null) continue;
            for (var run : layout.glyphRuns()) {
                for (int i = 0; i < run.glyphCount(); i++) {
                    if (run.glyphId(i) == 0) {
                        throw new AssertionError("Missing glyph in " + label.text());
                    }
                }
            }
        }
    }
}
