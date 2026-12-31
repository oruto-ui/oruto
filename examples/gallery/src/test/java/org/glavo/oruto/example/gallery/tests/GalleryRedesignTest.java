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
                        assertEquals(width <= 480 ? 0 : 4, platform.findAll(n -> n.role() == SemanticRole.RADIO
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
        assertEquals(4, options.size());
        platform.click(options.get(2));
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
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            OrutoShowcase.runHeadless(host, 0, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    host.drainPending();
                    platform.commit();
                    assertNull(platform.findByTestTag("gallery.navToggle"));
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

                    var designLink = platform.requireByTestTag("gallery.page.1");
                    platform.click(designLink);
                    host.drainPending();
                    platform.commit();
                    platform.advanceTime(Duration.ofMillis(400));
                    assertNull(runtime.lastFailure());
                    assertNotNull(platform.findByTestTag("gallery.design.tabs"));
                    // Drawer closes automatically after navigation.
                    assertNull(platform.findByTestTag("gallery.page.0"));
                }
            });
        }
    }

    /// Verifies OverviewPage, AppearanceStudio, and ControlsPage render theme selectors cleanly across all 4 packs.
    @Test void themeSelectorsFitAcrossAllFourThemePacksAndStudioPopover() throws IOException {
        var previous = Locale.getDefault(Locale.Category.DISPLAY);
        Locale.setDefault(Locale.Category.DISPLAY, Locale.SIMPLIFIED_CHINESE);
        try (var host = new VirtualOutputHost(new AtomicLong()::get, 1)) {
            OrutoShowcase.runHeadless(host, 0, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    runtime.configureViewport(new Size(1240f, 820f), 1.5f, Color.WHITE);
                    platform.commit();
                    host.drainPending();
                    platform.commit();

                    for (int packIndex = 0; packIndex < 4; packIndex++) {
                        var group = platform.requireByTestTag("gallery.overview.themePack");
                        var options = platform.findAll(n -> n.role() == SemanticRole.RADIO
                                && n.widgetNodeId() == group.widgetNodeId());
                        assertEquals(4, options.size(), "Expected 4 segments for pack " + packIndex);
                        for (int i = 1; i < options.size(); i++) {
                            assertTrue(options.get(i).bounds().x() >= options.get(i - 1).bounds().maxX() - 0.5f,
                                    "Overlapping segment bounds for pack " + packIndex);
                        }
                        assertTrue(options.get(1).bounds().width() >= options.get(3).bounds().width(),
                                "Adobe Spectrum 2 must not be narrower than Fluent 2 for pack " + packIndex);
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

                    // ControlsPage keeps gallery.themePack as a 4-option non-overlapping segmented bar.
                    platform.click(platform.requireByTestTag("gallery.page.1"));
                    host.drainPending();
                    platform.commit();
                    var controlsBar = platform.requireByTestTag("gallery.themePack");
                    var controlsOptions = platform.findAll(n -> n.role() == SemanticRole.RADIO
                            && n.widgetNodeId() == controlsBar.widgetNodeId());
                    assertEquals(4, controlsOptions.size());
                    for (int i = 1; i < controlsOptions.size(); i++) {
                        assertTrue(controlsOptions.get(i).bounds().x() >= controlsOptions.get(i - 1).bounds().maxX() - 0.5f);
                    }
                    assertTrue(controlsOptions.get(1).bounds().width() >= controlsOptions.get(3).bounds().width());
                }
            });
        } finally {
            Locale.setDefault(Locale.Category.DISPLAY, previous);
        }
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
                        assertNull(platform.findByTestTag("gallery.navToggle"));
                        assertNotNull(platform.findByTestTag("gallery.page.0"));
                        assertNull(runtime.lastFailure());
                    }
                });
            }
        } finally {
            Locale.setDefault(Locale.Category.DISPLAY, previous);
        }
    }
}
