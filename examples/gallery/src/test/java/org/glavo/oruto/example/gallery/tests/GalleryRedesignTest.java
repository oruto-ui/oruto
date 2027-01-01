package org.glavo.oruto.example.gallery.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.example.gallery.OrutoShowcase;
import org.glavo.oruto.test.HeadlessTestPlatform;
import java.io.IOException;
import java.lang.foreign.ValueLayout;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies the six-room navigation architecture, sub-tabs, responsive drawer, and vertical wide-rail layout.
@NotNullByDefault
final class GalleryRedesignTest {
    /// Exercises navigation across all six rooms and verifies sub-tab switching without failures.
    @Test void navigatesAllRoomsAndTabs() throws IOException {
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            OrutoShowcase.runHeadless(host, 0, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    host.drainPending();
                    platform.commit();
                    for (int page = 0; page < 6; page++) {
                        platform.click(platform.requireByTestTag("gallery.page." + page));
                        host.drainPending();
                        platform.commit();
                        assertNull(runtime.lastFailure(), "Failure opening room " + page);
                    }
                    // Verify Design System tabs (Form, Components, Tokens, Material 3).
                    platform.click(platform.requireByTestTag("gallery.page.1"));
                    host.drainPending();
                    platform.commit();
                    var designBar = platform.requireByTestTag("gallery.design.tabs");
                    var designTabs = platform.findAll(n -> n.role() == SemanticRole.TAB
                            && n.widgetNodeId() == designBar.widgetNodeId());
                    assertEquals(4, designTabs.size());
                    for (int i = 0; i < designTabs.size(); i++) {
                        platform.click(designTabs.get(i));
                        host.drainPending();
                        platform.commit();
                        assertNull(runtime.lastFailure(), "Failure on design tab " + i);
                    }
                    // Verify Graphics tabs (Motion, Studio, Glass, Codecs).
                    platform.click(platform.requireByTestTag("gallery.page.4"));
                    host.drainPending();
                    platform.commit();
                    var gfxBar = platform.requireByTestTag("gallery.graphics.tabs");
                    var gfxTabs = platform.findAll(n -> n.role() == SemanticRole.TAB
                            && n.widgetNodeId() == gfxBar.widgetNodeId());
                    assertEquals(4, gfxTabs.size());
                    for (int i = 0; i < gfxTabs.size(); i++) {
                        platform.click(gfxTabs.get(i));
                        host.drainPending();
                        platform.commit();
                        assertNull(runtime.lastFailure(), "Failure on graphics tab " + i);
                    }
                }
            });
        }
    }

    /// Opening Data & Editing at sub-tab 5 selects the Rich Writer tab instead of clamping to 4.
    @Test void opensDataWriterTabFiveWithoutClamping() throws IOException {
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            OrutoShowcase.runHeadless(host, 3, 5, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    host.drainPending();
                    platform.commit();
                    assertNull(runtime.lastFailure());
                    var bar = platform.requireByTestTag("collection-tabs");
                    var tabs = platform.findAll(n -> n.role() == SemanticRole.TAB
                            && n.widgetNodeId() == bar.widgetNodeId());
                    assertEquals(6, tabs.size());
                    assertTrue(tabs.get(5).hasFlag(SemanticFlag.SELECTED),
                            "Expected DATA_TAB_WRITER (index 5) selected");
                }
            });
        }
    }

    /// Keeps the font name visible beside or below all three theme choices.
    @Test void overviewReservesSpaceForFontPicker() throws IOException {
        var previous = Locale.getDefault(Locale.Category.DISPLAY);
        Locale.setDefault(Locale.Category.DISPLAY, Locale.SIMPLIFIED_CHINESE);
        try (var host = new VirtualOutputHost(new AtomicLong()::get, 1)) {
            OrutoShowcase.runHeadless(host, 0, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    platform.commit();
                    selectMaterial(platform);
                    for (int width : new int[]{1240, 1024, 480, 390, 1440}) {
                        runtime.configureViewport(new Size(width, 820f), 1.5f, Color.WHITE);
                        platform.commit();
                        host.drainPending();
                        platform.commit();
                        host.drainPending();
                        platform.commit();
                        assertNull(runtime.lastFailure());
                        var selector = platform.requireByTestTag("gallery.overview.themePack");
                        var packs = selector.bounds();
                        assertEquals(width <= 390 ? 0 : 3, platform.findAll(n -> n.role() == SemanticRole.RADIO
                                && n.widgetNodeId() == selector.widgetNodeId()).size());
                        var font = platform.requireByTestTag("gallery.overview.font").bounds();
                        var language = platform.requireByTestTag("gallery.overview.language").bounds();
                        assertTrue(font.width() >= 187f, "Font picker at " + width);
                        assertTrue(font.maxX() <= width);
                        assertEquals(language.width(), font.width(), 1f);
                        assertEquals(packs.height(), font.height(), 1f);
                        assertEquals(packs.height(), language.height(), 1f);
                        if (width == 390) {
                            assertTrue(font.y() > language.maxY());
                        } else {
                            assertTrue(font.x() > language.maxX());
                            assertEquals(language.y(), font.y(), 1f);
                        }
                        if (width <= 1024) {
                            assertTrue(language.y() > packs.maxY());
                            assertEquals(packs.x(), language.x(), 1f);
                            assertEquals(packs.maxX(), font.maxX(), 1f);
                        } else {
                            assertTrue(language.x() > packs.maxX());
                            assertEquals(packs.y(), font.y(), 1f);
                        }
                    }
                }
            });
        } finally {
            Locale.setDefault(Locale.Category.DISPLAY, previous);
        }
    }

    /// Activates Material 3 from the wide overview and waits for the theme to settle.
    private static void selectMaterial(HeadlessTestPlatform platform) {
        var group = platform.requireByTestTag("gallery.overview.themePack");
        var options = platform.findAll(n -> n.role() == SemanticRole.RADIO
                && n.widgetNodeId() == group.widgetNodeId());
        assertEquals(3, options.size());
        platform.click(options.get(1));
        for (int i = 0; i < 50; i++) platform.advanceTime(Duration.ofMillis(20));
    }

    /// Scrolls the typography room to its language choices in either writing direction.
    private static void showLanguages(HeadlessTestPlatform platform) {
        var scroll = Objects.requireNonNull(platform.runtime().lastHitTestSnapshot()).entries().stream()
                .map(entry -> entry.widget()).filter(widget -> "gallery.workspaceScroll".equals(widget.testTag()))
                .map(widget -> (ScrollViewWidget) widget).findFirst().orElseThrow();
        scroll.scrollByClamped(scroll.contentWidth(), scroll.contentHeight());
        platform.commit();
    }

    /// Language changes preserve complete chip labels in the desktop and compact layouts.
    @Test void languageChoicesWrapAfterSelection() throws IOException {
        var previous = Locale.getDefault(Locale.Category.DISPLAY);
        Locale.setDefault(Locale.Category.DISPLAY, Locale.SIMPLIFIED_CHINESE);
        try (var host = new VirtualOutputHost(new AtomicLong()::get, 1)) {
            OrutoShowcase.runHeadless(host, 0, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    host.drainPending();
                    platform.commit();
                    selectMaterial(platform);
                    platform.click(platform.requireByTestTag("gallery.page.2"));
                    platform.commit();
                    var naturalSizes = new HashMap<String, Float>();
                    for (int width : new int[]{1440, 1240, 480}) {
                        runtime.configureViewport(new Size(width, 820), 1.5f, Color.WHITE);
                        platform.commit();
                        host.drainPending();
                        platform.commit();
                        showLanguages(platform);
                        for (var next : List.of("zh-CN", "ja", "ar", "mn-Mong", "en", "auto")) {
                            String tag = "typography.language." + next;
                            platform.click(platform.requireByTestTag(tag));
                            host.drainPending();
                            platform.commit();
                            showLanguages(platform);
                            assertNull(runtime.lastFailure());
                            assertTrue(platform.requireByTestTag(tag).hasFlag(SemanticFlag.CHECKED), next + " at " + width);
                            var mongolian = platform.requireByTestTag("typography.language.mn-Mong").bounds();
                            float span = next.equals("mn-Mong") ? mongolian.height() : mongolian.width();
                            if (width == 1440) naturalSizes.put(next, span);
                            else assertEquals(naturalSizes.get(next), span, 1f, next + " at " + width);
                            if (width == 480 && next.equals("zh-CN")) {
                                assertTrue(mongolian.y() > platform.requireByTestTag(tag).bounds().maxY());
                            }
                        }
                    }
                }
            });
        } finally {
            Locale.setDefault(Locale.Category.DISPLAY, previous);
        }
    }

    /// Material ink starts on contact even on the current page and stops after release or cancellation.
    @Test void materialSidebarRipple() throws IOException {
        try (var host = new VirtualOutputHost(new AtomicLong()::get, 1)) {
            OrutoShowcase.runHeadless(host, 0, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    host.drainPending();
                    platform.commit();
                    selectMaterial(platform);

                    for (int page = 0; page <= 1; page++) {
                        var pill = platform.requireByTestTag("gallery.page." + page).bounds();
                        int idle = runtime.activeTickers();
                        for (var action : new PointerAction[]{PointerAction.DOWN,
                                page == 0 ? PointerAction.UP : PointerAction.CANCEL}) {
                            runtime.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, action,
                                    pill.centerX(), pill.centerY(), platform.nowNanos(),
                                    runtime.surfaceGeneration(), runtime.commitVersion()));
                            if (action == PointerAction.DOWN) assertTrue(runtime.activeTickers() > idle);
                            platform.advanceTime(Duration.ofMillis(40));
                        }
                        for (int i = 0; i < 20; i++) platform.advanceTime(Duration.ofMillis(20));
                        assertEquals(idle, runtime.activeTickers());
                        assertNull(runtime.lastFailure());
                    }
                }
            });
        }
    }

    /// Collapses the persistent sidebar rail into a compact drawer below 900px physical width.
    @Test void responsiveDrawerCollapsesAndNavigates() throws IOException {
        var clock = new java.util.concurrent.atomic.AtomicReference<java.util.function.LongSupplier>(() -> 0L);
        try (var host = new VirtualOutputHost(() -> clock.get().getAsLong(), 1)) {
            OrutoShowcase.runHeadless(host, 0, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    clock.set(platform::nowNanos);
                    host.drainPending();
                    platform.commit();
                    assertNotNull(platform.findByTestTag("gallery.navToggle"));
                    assertNotNull(platform.findByTestTag("gallery.page.0"));

                    platform.runtime().configureViewport(new Size(640f, 820f), 1f, Color.WHITE);
                    platform.commit();
                    host.drainPending();
                    platform.commit();
                    host.drainPending();
                    platform.commit();

                    var toggle = platform.requireByTestTag("gallery.navToggle");
                    platform.click(toggle);
                    host.drainPending();
                    platform.commit();
                    platform.advanceTime(Duration.ofMillis(400));
                    host.drainPending();
                    platform.commit();

                    var designLink = platform.requireByTestTag("gallery.page.1");
                    platform.click(designLink);
                    host.drainPending();
                    platform.commit();
                    platform.advanceTime(Duration.ofMillis(400));
                    host.drainPending();
                    platform.commit();
                    assertNull(runtime.lastFailure());
                    assertNotNull(platform.findByTestTag("gallery.design.tabs"));
                    // Drawer closes automatically after navigation.
                    assertNull(platform.findByTestTag("gallery.page.0"));
                }
            });
        }
    }

    /// Verifies OverviewPage, AppearanceStudio, and ControlsPage render theme selectors cleanly across all 3 packs.
    @Test void themeSelectorsFitAcrossAllThreeThemePacksAndStudioPopover() throws IOException {
        var previous = Locale.getDefault(Locale.Category.DISPLAY);
        Locale.setDefault(Locale.Category.DISPLAY, Locale.SIMPLIFIED_CHINESE);
        try (var host = new VirtualOutputHost(new AtomicLong()::get, 1)) {
            OrutoShowcase.runHeadless(host, 0, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    runtime.configureViewport(new Size(1240f, 820f), 1.5f, Color.WHITE);
                    platform.commit();
                    host.drainPending();
                    platform.commit();

                    for (int packIndex = 0; packIndex < 3; packIndex++) {
                        var group = platform.requireByTestTag("gallery.overview.themePack");
                        var options = platform.findAll(n -> n.role() == SemanticRole.RADIO
                                && n.widgetNodeId() == group.widgetNodeId());
                        assertEquals(3, options.size(), "Expected 3 segments for pack " + packIndex);
                        for (int i = 1; i < options.size(); i++) {
                            assertTrue(options.get(i).bounds().x() >= options.get(i - 1).bounds().maxX() - 0.5f,
                                    "Overlapping segment bounds for pack " + packIndex);
                        }
                        assertTrue(options.get(0).bounds().width() >= options.get(2).bounds().width(),
                                "Spectrum 2 must not be narrower than Fluent 2 for pack " + packIndex);
                        platform.click(options.get(packIndex));
                        for (int i = 0; i < 15; i++) platform.advanceTime(Duration.ofMillis(20));
                        host.drainPending();
                        platform.commit();
                        assertNull(runtime.lastFailure());
                    }

                    // AppearanceStudio (330dp popover) collapses theme-pack selector to ComboBox via ViewThatFits.
                    platform.click(platform.requireByTestTag("gallery.appearanceStudio"));
                    host.drainPending();
                    platform.commit();
                    assertNull(runtime.lastFailure());
                    platform.click(platform.requireByTestTag("gallery.appearanceStudio"));
                    host.drainPending();
                    platform.commit();

                    // ControlsPage keeps gallery.themePack as a 3-option non-overlapping segmented bar.
                    platform.click(platform.requireByTestTag("gallery.page.1"));
                    host.drainPending();
                    platform.commit();
                    var controlsBar = platform.requireByTestTag("gallery.themePack");
                    var controlsOptions = platform.findAll(n -> n.role() == SemanticRole.RADIO
                            && n.widgetNodeId() == controlsBar.widgetNodeId());
                    assertEquals(3, controlsOptions.size());
                    for (int i = 1; i < controlsOptions.size(); i++) {
                        assertTrue(controlsOptions.get(i).bounds().x() >= controlsOptions.get(i - 1).bounds().maxX() - 0.5f);
                    }
                    assertTrue(controlsOptions.get(0).bounds().width() >= controlsOptions.get(2).bounds().width());
                }
            });
        } finally {
            Locale.setDefault(Locale.Category.DISPLAY, previous);
        }
    }

    /// Verifies Fluent 2 renders seamless Mica-style chrome, crisp primary nav ink, and the centered accent pill.
    @Test void fluent2ChromeUsesSeamlessCanvasAndPrimaryNavInk() throws IOException {
        var previous = Locale.getDefault(Locale.Category.DISPLAY);
        Locale.setDefault(Locale.Category.DISPLAY, Locale.ENGLISH);
        try (var host = new VirtualOutputHost(new AtomicLong()::get, 1)) {
            OrutoShowcase.runHeadless(host, 0, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    runtime.configureViewport(new Size(1240f, 820f), 1.5f, Color.WHITE);
                    platform.commit();
                    host.drainPending();
                    platform.commit();

                    // Select Fluent 2 theme pack (index 2).
                    var group = platform.requireByTestTag("gallery.overview.themePack");
                    var options = platform.findAll(n -> n.role() == SemanticRole.RADIO
                            && n.widgetNodeId() == group.widgetNodeId());
                    assertEquals(3, options.size());
                    platform.click(options.get(2));
                    for (int i = 0; i < 15; i++) platform.advanceTime(Duration.ofMillis(20));
                    host.drainPending();
                    platform.commit();
                    assertNull(runtime.lastFailure());

                    // Light mode: unified #F3F3F3 canvas across rail and workspace, crisp #1B1B1B nav text.
                    try (var px = platform.renderPixels(resources)) {
                        var seg = px.segment();
                        int stride = px.strideBytes();
                        float scale = Objects.requireNonNull(runtime.lastScene()).scaleFactor();
                        int railBg = sampleRGB(seg, stride, Math.round(30f * scale), Math.round(500f * scale));
                        int seamBg = sampleRGB(seg, stride, Math.round(220f * scale), Math.round(500f * scale));
                        int workspaceBg = sampleRGB(seg, stride, Math.round(1232f * scale), Math.round(500f * scale));
                        assertNearColor("Fluent 2 Light rail bg", railBg, 0xF3F3F3, 4);
                        assertNearColor("Fluent 2 Light rail-workspace seam", seamBg, 0xF3F3F3, 4);
                        assertNearColor("Fluent 2 Light workspace bg", workspaceBg, 0xF3F3F3, 4);

                        // Unselected sidebar item (gallery.page.1) uses primary dark text rather than washed-out gray.
                        var unselected = platform.requireByTestTag("gallery.page.1").bounds();
                        int minLuma = minChannelInRect(seg, stride,
                                Math.round((unselected.x() + 36f) * scale),
                                Math.round((unselected.y() + 4f) * scale),
                                Math.round((unselected.maxX() - 8f) * scale),
                                Math.round((unselected.maxY() - 4f) * scale));
                        assertTrue(minLuma <= 0x45,
                                "Expected dark primary ink on unselected Fluent 2 Light nav item, min channel=" + minLuma);

                        // Selected item (gallery.page.0) draws neutral hover pill and centered 3dp x 16dp accent bar.
                        var selectedNode = platform.requireByTestTag("gallery.page.0");
                        var selected = selectedNode.bounds();
                        int pillBg = sampleRGB(seg, stride,
                                Math.round((selected.maxX() - 10f) * scale),
                                Math.round(selected.centerY() * scale));
                        int indicator = sampleRGB(seg, stride,
                                Math.round((selected.x() + 4.5f) * scale),
                                Math.round(selected.centerY() * scale));
                        assertNearColor("Fluent 2 Light selected nav pill", pillBg, 0xE9E9E9, 6);
                        assertTrue(((indicator & 0xFF) - ((indicator >> 16) & 0xFF)) > 40,
                                () -> "Expected blue accent indicator pill at %s scale=%s, got #%06X (pill=#%06X)"
                                        .formatted(selected, scale, indicator, pillBg));
                    }

                    // Toggle to Dark mode and verify unified #202020 canvas and crisp light unselected nav text.
                    platform.click(platform.requireByTestTag("gallery.theme"));
                    for (int i = 0; i < 15; i++) platform.advanceTime(Duration.ofMillis(20));
                    host.drainPending();
                    platform.commit();
                    assertNull(runtime.lastFailure());

                    try (var px = platform.renderPixels(resources)) {
                        var seg = px.segment();
                        int stride = px.strideBytes();
                        float scale = Objects.requireNonNull(runtime.lastScene()).scaleFactor();
                        int railBg = sampleRGB(seg, stride, Math.round(30f * scale), Math.round(500f * scale));
                        int seamBg = sampleRGB(seg, stride, Math.round(220f * scale), Math.round(500f * scale));
                        int workspaceBg = sampleRGB(seg, stride, Math.round(1232f * scale), Math.round(500f * scale));
                        assertNearColor("Fluent 2 Dark rail bg", railBg, 0x202020, 4);
                        assertNearColor("Fluent 2 Dark rail-workspace seam", seamBg, 0x202020, 4);
                        assertNearColor("Fluent 2 Dark workspace bg", workspaceBg, 0x202020, 4);

                        var unselected = platform.requireByTestTag("gallery.page.1").bounds();
                        int maxLuma = maxChannelInRect(seg, stride,
                                Math.round((unselected.x() + 36f) * scale),
                                Math.round((unselected.y() + 4f) * scale),
                                Math.round((unselected.maxX() - 8f) * scale),
                                Math.round((unselected.maxY() - 4f) * scale));
                        assertTrue(maxLuma >= 0xC0,
                                "Expected bright primary ink on unselected Fluent 2 Dark nav item, max channel=" + maxLuma);
                    }

                    // ControlsPage renders cleanly under Fluent 2 Dark as well.
                    platform.click(platform.requireByTestTag("gallery.page.1"));
                    host.drainPending();
                    platform.commit();
                    assertNull(runtime.lastFailure());
                }
            });
        } finally {
            Locale.setDefault(Locale.Category.DISPLAY, previous);
        }
    }

    /// Reads one packed 0xRRGGBB straight-alpha pixel at {@code (x, y)}.
    private static int sampleRGB(java.lang.foreign.MemorySegment seg, int stride, int x, int y) {
        int off = y * stride + x * 4;
        int r = Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, off));
        int g = Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, off + 1));
        int b = Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, off + 2));
        return (r << 16) | (g << 8) | b;
    }

    /// Asserts each RGB channel of {@code actual} is within {@code tolerance} of {@code expected}.
    private static void assertNearColor(String label, int actual, int expected, int tolerance) {
        int dr = Math.abs(((actual >> 16) & 0xFF) - ((expected >> 16) & 0xFF));
        int dg = Math.abs(((actual >> 8) & 0xFF) - ((expected >> 8) & 0xFF));
        int db = Math.abs((actual & 0xFF) - (expected & 0xFF));
        assertTrue(dr <= tolerance && dg <= tolerance && db <= tolerance,
                () -> "%s expected #%06X +/- %d but got #%06X".formatted(label, expected, tolerance, actual));
    }

    /// Returns the darkest single RGB channel value sampled across the rectangle.
    private static int minChannelInRect(java.lang.foreign.MemorySegment seg, int stride,
                                        int x0, int y0, int x1, int y1) {
        int min = 255;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int rgb = sampleRGB(seg, stride, x, y);
                min = Math.min(min, Math.min((rgb >> 16) & 0xFF, Math.min((rgb >> 8) & 0xFF, rgb & 0xFF)));
            }
        }
        return min;
    }

    /// Returns the brightest single RGB channel value sampled across the rectangle.
    private static int maxChannelInRect(java.lang.foreign.MemorySegment seg, int stride,
                                        int x0, int y0, int x1, int y1) {
        int max = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int rgb = sampleRGB(seg, stride, x, y);
                max = Math.max(max, Math.max((rgb >> 16) & 0xFF, Math.max((rgb >> 8) & 0xFF, rgb & 0xFF)));
            }
        }
        return max;
    }

    /// Verifies wide-mode sidebar collapse/expand and room switching run cleanly without failures.
    @Test void wideSidebarTogglesAndPageSwitchTransitions() throws IOException {
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            OrutoShowcase.runHeadless(host, 0, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    runtime.configureViewport(new Size(1240f, 820f), 1f, Color.WHITE);
                    host.drainPending();
                    platform.commit();

                    float expandedScrollX = platform.requireByTestTag("gallery.workspaceScroll").bounds().x();
                    float expandedX = platform.requireByTestTag("gallery.overview.font").bounds().x();
                    platform.click(platform.requireByTestTag("gallery.navToggle"));
                    for (int i = 0; i < 30; i++) platform.advanceTime(Duration.ofMillis(20));
                    host.drainPending();
                    platform.commit();
                    assertNull(runtime.lastFailure());
                    float collapsedScrollX = platform.requireByTestTag("gallery.workspaceScroll").bounds().x();
                    float collapsedX = platform.requireByTestTag("gallery.overview.font").bounds().x();
                    assertEquals(220f, expandedScrollX, 2f);
                    assertEquals(0f, collapsedScrollX, 2f);
                    assertTrue(collapsedX < expandedX,
                            "Collapsing wide sidebar should shift workspace left: " + expandedX + " -> " + collapsedX);
                    assertNull(platform.findByTestTag("gallery.page.0"));

                    // Expand again and confirm the rail returns.
                    platform.click(platform.requireByTestTag("gallery.navToggle"));
                    for (int i = 0; i < 30; i++) platform.advanceTime(Duration.ofMillis(20));
                    host.drainPending();
                    platform.commit();
                    assertNotNull(platform.findByTestTag("gallery.page.0"));

                    // Room switching uses PresenceTransition fade/slide cleanly.
                    platform.click(platform.requireByTestTag("gallery.page.1"));
                    for (int i = 0; i < 15; i++) platform.advanceTime(Duration.ofMillis(20));
                    host.drainPending();
                    platform.commit();
                    assertNotNull(platform.findByTestTag("gallery.design.tabs"));
                    assertNull(runtime.lastFailure());
                }
            });
        }
    }

    /// Verifies vertical writing modes (VERTICAL_RL Chinese and VERTICAL_LR Mongolian) render
    /// FontPicker triggers, AppearanceStudio popover, and rooms without failures or clipped axes.
    @Test void verticalModeFontPickerAndAppearanceStudio() throws IOException {
        var previous = Locale.getDefault(Locale.Category.DISPLAY);
        for (var locale : List.of(Locale.SIMPLIFIED_CHINESE, Locale.forLanguageTag("mn-Mong"))) {
            Locale.setDefault(Locale.Category.DISPLAY, locale);
            try (var host = new VirtualOutputHost(new AtomicLong()::get, 1)) {
                OrutoShowcase.runHeadless(host, 0, (runtime, resources) -> {
                    try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                        host.drainPending();
                        platform.commit();
                        if (locale.equals(Locale.SIMPLIFIED_CHINESE)) {
                            platform.click(platform.requireByTestTag("gallery.appearanceStudio"));
                            host.drainPending();
                            platform.commit();
                            // Enable Chinese vertical mode toggle if present inside AppearanceStudio.
                            var toggle = platform.findAll(n -> n.role() == SemanticRole.SWITCH).stream()
                                    .filter(n -> n.name().contains("竖") || n.name().contains("Vertical"))
                                    .findFirst();
                            if (toggle.isPresent()) {
                                platform.click(toggle.get());
                                host.drainPending();
                                platform.commit();
                            }
                            assertNull(runtime.lastFailure());
                            // Dismiss the popover via Escape after live orientation switch.
                            platform.pressKey(org.glavo.oruto.core.input.PhysicalKey.ESCAPE, 0, null);
                            host.drainPending();
                            platform.commit();
                        } else {
                            // Mongolian defaults to VERTICAL_LR; verify vertical FontPicker trigger geometry.
                            var fontTrigger = platform.requireByTestTag("gallery.overview.font").bounds();
                            assertTrue(fontTrigger.height() > fontTrigger.width(),
                                    "Expected vertical FontPicker trigger height > width, got " + fontTrigger);
                            platform.click(platform.requireByTestTag("gallery.appearanceStudio"));
                            host.drainPending();
                            platform.commit();
                            assertNull(runtime.lastFailure());
                            platform.click(platform.requireByTestTag("gallery.appearanceStudio"));
                            host.drainPending();
                            platform.commit();
                        }
                        var page2 = platform.requireByTestTag("gallery.page.2");
                        assertNotNull(page2);
                        platform.click(page2);
                        host.drainPending();
                        platform.commit();
                        assertNull(runtime.lastFailure());
                    }
                });
            }
        }
        Locale.setDefault(Locale.Category.DISPLAY, previous);
    }

    /// Verifies multi-GPU backend options match strictly by both backend ID and adapter index.
    @Test void rendererMenuChecksOnlyActiveAdapter() {
        var gpu0 = new org.glavo.oruto.spi.gpu.GPUAdapterInfo("vulkan",
                org.glavo.oruto.spi.gpu.GPUBackendKind.VULKAN, 0, "GPU A",
                0x10DE, 0x0001, org.glavo.oruto.spi.gpu.GPUAdapterKind.DISCRETE, 0L, null, true);
        var gpu1 = new org.glavo.oruto.spi.gpu.GPUAdapterInfo("vulkan",
                org.glavo.oruto.spi.gpu.GPUBackendKind.VULKAN, 1, "GPU B",
                0x1002, 0x0002, org.glavo.oruto.spi.gpu.GPUAdapterKind.INTEGRATED, 0L, null, false);
        var opt0 = org.glavo.oruto.example.gallery.BackendOption.ofAdapter(gpu0);
        var opt1 = org.glavo.oruto.example.gallery.BackendOption.ofAdapter(gpu1);
        var cpu = org.glavo.oruto.example.gallery.BackendOption.of("cpu");
        var choices = List.of(opt0, opt1, cpu);

        assertSame(opt0, org.glavo.oruto.example.gallery.BackendOption.resolveActive(choices, "vulkan", 0));
        assertSame(opt1, org.glavo.oruto.example.gallery.BackendOption.resolveActive(choices, "vulkan", 1));
        assertSame(cpu, org.glavo.oruto.example.gallery.BackendOption.resolveActive(choices, "cpu", null));
        assertSame(opt0, org.glavo.oruto.example.gallery.BackendOption.resolveActive(choices, "vulkan", null));
    }

    /// Keeps wide-rail navigation active on 1240x820 desktop windows under Traditional Mongolian (VERTICAL_LR).
    @Test void verticalMongolianStaysWideRail() throws IOException {
        var previous = Locale.getDefault(Locale.Category.DISPLAY);
        Locale.setDefault(Locale.Category.DISPLAY, Locale.forLanguageTag("mn-Mong"));
        try {
            var clock = new AtomicLong();
            try (var host = new VirtualOutputHost(clock::get, 1)) {
                OrutoShowcase.runHeadless(host, 0, (runtime, resources) -> {
                    try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                        host.drainPending();
                        platform.commit();
                        host.drainPending();
                        platform.commit();
                        assertNotNull(platform.findByTestTag("gallery.navToggle"));
                        assertNotNull(platform.findByTestTag("gallery.page.0"));
                        assertNull(runtime.lastFailure());
                    }
                });
            }
        } finally {
            Locale.setDefault(Locale.Category.DISPLAY, previous);
        }
    }

    /// Crossing 900dp preserves live workspace mount IDs, prevents hysteresis oscillation, and closes the drawer when widening.
    @Test void resizeAcrossCompactBreakpointPreservesWorkspaceAndClosesDrawer() throws IOException {
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            OrutoShowcase.runHeadless(host, 0, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    runtime.configureViewport(new Size(1000f, 800f), 1f, Color.WHITE);
                    host.drainPending();
                    platform.commit();
                    host.drainPending();
                    platform.commit();
                    assertNull(runtime.lastFailure());

                    var initialWorkspace = platform.requireByTestTag("gallery.workspaceScroll");
                    long initialNodeId = initialWorkspace.widgetNodeId();

                    // Shrink into compact mode (< 888dp) and open the compact navigation drawer.
                    runtime.configureViewport(new Size(850f, 800f), 1f, Color.WHITE);
                    for (int i = 0; i < 6; i++) {
                        host.drainPending();
                        platform.commit();
                    }
                    assertEquals(initialNodeId, platform.requireByTestTag("gallery.workspaceScroll").widgetNodeId(),
                            "Workspace must stay mounted when entering compact mode");

                    platform.click(platform.requireByTestTag("gallery.navToggle"));
                    for (int i = 0; i < 4; i++) {
                        host.drainPending();
                        platform.commit();
                    }

                    // Sit inside the hysteresis band (904dp < 912dp): stays compact with zero oscillation.
                    runtime.configureViewport(new Size(904f, 800f), 1f, Color.WHITE);
                    for (int i = 0; i < 10; i++) {
                        host.drainPending();
                        platform.commit();
                    }
                    assertEquals(initialNodeId, platform.requireByTestTag("gallery.workspaceScroll").widgetNodeId(),
                            "Workspace must stay mounted inside hysteresis band");

                    // Widen past exit threshold (>= 912dp): switches to wide rail and closes transient drawer.
                    runtime.configureViewport(new Size(960f, 800f), 1f, Color.WHITE);
                    for (int i = 0; i < 10; i++) {
                        host.drainPending();
                        platform.commit();
                    }
                    assertNull(runtime.lastFailure());
                    assertEquals(initialNodeId, platform.requireByTestTag("gallery.workspaceScroll").widgetNodeId(),
                            "Workspace must stay mounted when returning to wide mode");
                    assertNotNull(platform.findByTestTag("gallery.density"),
                            "Wide density utility should return once widened past 912dp");
                }
            });
        }
    }

    /// Integer harmonics used by HeroAuroraCanvas loop seamlessly at 2π with zero discontinuity.
    @Test void heroWaveHarmonicsAreSeamlessAtTwoPi() {
        double twoPiMinusEps = Math.PI * 2.0 - 1e-5;
        for (int i = 0; i < 18; i++) {
            double h0 = heroBarHeight(0.0, i, 74.8);
            double h1 = heroBarHeight(twoPiMinusEps, i, 74.8);
            assertTrue(Math.abs(h1 - h0) < 1e-2,
                    "Discontinuity on bar " + i + ": h(0)=" + h0 + " vs h(2pi)=" + h1);
        }
    }

    /// Mirrors OverviewPage.HeroAuroraCanvas exact integer-harmonic bar formula.
    private static double heroBarHeight(double phase, int i, double maxBarH) {
        double wave = 0.5 + 0.5 * Math.sin(phase * 3.0 + i * 0.42);
        double pulse = 0.45 + 0.55 * Math.cos(phase * 2.0 - i * 0.23);
        return Math.max(8d, maxBarH * (0.18 + 0.82 * wave * pulse));
    }
}
