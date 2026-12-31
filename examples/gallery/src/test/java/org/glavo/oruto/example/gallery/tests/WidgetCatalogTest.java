package org.glavo.oruto.example.gallery.tests;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.scroll.BringIntoViewOptions;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.example.gallery.DemoFonts;
import org.glavo.oruto.example.gallery.OrutoShowcase;
import org.glavo.oruto.example.gallery.WidgetCatalogRegistry;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.AdaptivePolicy;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.DialogWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Exhaustive headless matrix and integration verification for the standalone Widget Catalog room.
@NotNullByDefault
final class WidgetCatalogTest {
    /// Page index of the standalone Widget Catalog room (`GalleryState.PAGE_CATALOG`).
    private static final int PAGE_CATALOG = 6;

    /// Finds the first descendant widget whose {@code testTag()} matches {@code tag}.
    private static @Nullable Widget findWidgetByTag(@Nullable Widget root, String tag) {
        if (root == null) return null;
        if (tag.equals(root.testTag())) return root;
        for (var child : root.children()) {
            var match = findWidgetByTag(child, tag);
            if (match != null) return match;
        }
        return null;
    }

    /// Finds the first mounted widget of the requested type.
    private static <T extends Widget> @Nullable T findWidgetOfType(@Nullable Widget root, Class<T> type) {
        if (root == null) return null;
        if (type.isInstance(root)) return type.cast(root);
        for (var child : root.children()) {
            var match = findWidgetOfType(child, type);
            if (match != null) return match;
        }
        return null;
    }

    /// Advances the virtual clock in 16ms increments until all active tickers settle (bounded to 600ms).
    private static void settleAnimations(AtomicLong clock, VirtualOutputHost host, HeadlessTestPlatform platform) {
        var runtime = platform.runtime();
        long stepNanos = 16_000_000L;
        for (int i = 0; i < 40; i++) {
            clock.addAndGet(stepNanos);
            host.drainPending();
            platform.commit();
            if (runtime.activeTickers() == 0 && !runtime.hasPendingWork()) {
                return;
            }
        }
        assertEquals(0, runtime.activeTickers(), "Animations failed to settle within 640ms");
    }

    /// Verifies every registered control renders cleanly across all supported theme packs in Light and Dark.
    @Test void allEntriesRenderAcrossSupportedThemesAndAppearances() throws IOException {
        assertEquals(81, WidgetCatalogRegistry.entryCount());
        var tracker = new ResourceLifecycleTracker();
        try (var fonts = new DemoFonts(tracker);
             var platform = HeadlessTestPlatform.create(new Size(640f, 480f), 1f, Color.WHITE)) {
            var chain = fonts.chain(Locale.ENGLISH);
            var cases = WidgetCatalogRegistry.matrixCases(fonts);
            assertEquals(972, cases.size());
            for (var c : cases) {
                var root = c.spec().get().materialize();
                var env = c.theme().environment()
                        .with(TextWidget.FONTS, chain)
                        .with(Environment.FONT_MANAGER, fonts.manager())
                        .with(Environment.LOCALE, Locale.ENGLISH);
                platform.mount(root, env);
                platform.commit();
                assertNull(platform.runtime().lastFailure(),
                        c.id() + " / " + c.packName() + " / " + c.appearance() + " / detail=" + c.detail());
                var geometry = root.layoutGeometry();
                assertNotNull(geometry, "Missing layout geometry for " + c.id());
                var bounds = geometry.logicalBounds();
                assertTrue(Float.isFinite(bounds.width()) && Float.isFinite(bounds.height()),
                        "Non-finite bounds for " + c.id());
                assertTrue(bounds.width() > 0f && bounds.height() > 0f,
                        "Zero bounds for " + c.id() + ": " + bounds);
                assertEquals(0, platform.runtime().activeTickers(),
                        "Expected zero idle tickers for " + c.id() + " / " + c.packName());
                platform.renderFrame();
            }
        }
    }

    /// Verifies Compare 4 Themes mode mounts four isolated ThemeScopes simultaneously without mutating global state.
    @Test void compareModeMountsFourDistinctThemeScopes() throws IOException {
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            OrutoShowcase.runHeadless(host, PAGE_CATALOG, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    host.drainPending();
                    platform.commit();
                    assertNull(runtime.lastFailure());
                    assertEquals(0, runtime.activeTickers(), "Resting catalog must keep zero active tickers");

                    var toggle = platform.requireByTestTag("catalog.compareToggle");
                    var compareSegs = platform.findAll(n -> n.role() == SemanticRole.RADIO
                            && n.widgetNodeId() == toggle.widgetNodeId());
                    assertEquals(2, compareSegs.size());
                    platform.click(compareSegs.get(1));
                    host.drainPending();
                    platform.commit();
                    assertNull(runtime.lastFailure());

                    var root = runtime.root();
                    assertNotNull(root);
                    var oruto = findWidgetByTag(root, "catalog.compare.ORUTO");
                    var spectrum = findWidgetByTag(root, "catalog.compare.SPECTRUM2");
                    var m3 = findWidgetByTag(root, "catalog.compare.MATERIAL3");
                    var fluent = findWidgetByTag(root, "catalog.compare.FLUENT2");
                    assertNotNull(oruto);
                    assertNotNull(spectrum);
                    assertNotNull(m3);
                    assertNotNull(fluent);

                    var orutoChild = oruto.children().getFirst();
                    var spectrumChild = spectrum.children().getFirst();
                    var m3Child = m3.children().getFirst();
                    var fluentChild = fluent.children().getFirst();

                    assertNull(Theme.from(orutoChild.environment()).extension(Material3Tokens.class));
                    assertNotEquals(AdaptivePolicy.FLUENT_2,
                            Theme.from(orutoChild.environment()).extension(AdaptivePolicy.class));
                    assertNotEquals(Theme.from(orutoChild.environment()).skins(),
                            Theme.from(spectrumChild.environment()).skins());
                    assertNotNull(Theme.from(m3Child.environment()).extension(Material3Tokens.class));
                    assertEquals(AdaptivePolicy.FLUENT_2,
                            Theme.from(fluentChild.environment()).extension(AdaptivePolicy.class));
                }
            });
        }
    }

    /// Verifies search filtering, exclusive category auto-switching, and in-place disabled state updates.
    @Test void searchAutoSwitchAndDisabledToggleWork() throws IOException {
        assertEquals(List.of("split-pane", "m3-split-button"), WidgetCatalogRegistry.searchIds("Split"));

        var previousLocale = Locale.getDefault(Locale.Category.DISPLAY);
        try {
            Locale.setDefault(Locale.Category.DISPLAY, Locale.ENGLISH);
            var clock = new AtomicLong();
            try (var host = new VirtualOutputHost(clock::get, 1)) {
                OrutoShowcase.runHeadless(host, PAGE_CATALOG, (runtime, resources) -> {
                    try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                        host.drainPending();
                        platform.commit();

                        // Exclusive Material 3 category auto-switches stage ThemeScope to Material 3 tokens.
                        platform.click(platform.requireByTestTag("catalog.cat.material3"));
                        settleAnimations(clock, host, platform);
                        assertNull(runtime.lastFailure());
                        assertEquals(0, runtime.activeTickers());
                        var m3Btn = findWidgetByTag(runtime.root(), "catalog.entry.m3-fab");
                        assertNotNull(m3Btn);
                        platform.click(platform.requireByTestTag("catalog.entry.m3-fab"));
                        settleAnimations(clock, host, platform);
                        assertTrue(platform.requireByTestTag("catalog.entry.m3-fab").hasFlag(SemanticFlag.SELECTED),
                                "Active directory entry must expose SemanticFlag.SELECTED");

                        // Scroll the directory to bring Fluent 2 into view after expanding 20 Material 3 entries.
                        var fluentCat = findWidgetByTag(runtime.root(), "catalog.cat.fluent2");
                        assertNotNull(fluentCat);
                        fluentCat.bringIntoView(BringIntoViewOptions.MINIMAL_INSTANT);
                        host.drainPending();
                        platform.commit();

                        // Exclusive Fluent 2 category auto-switches cleanly too.
                        platform.click(platform.requireByTestTag("catalog.cat.fluent2"));
                        settleAnimations(clock, host, platform);
                        assertNull(runtime.lastFailure());
                        assertEquals(0, runtime.activeTickers());
                        assertNotNull(findWidgetByTag(runtime.root(), "catalog.entry.fluent2-card"));

                        // Scroll back to Actions -> ActionButton detail and confirm disabled toggle preserves mount.
                        var actionsCat = findWidgetByTag(runtime.root(), "catalog.cat.actions");
                        assertNotNull(actionsCat);
                        actionsCat.bringIntoView(BringIntoViewOptions.MINIMAL_INSTANT);
                        host.drainPending();
                        platform.commit();
                        platform.click(platform.requireByTestTag("catalog.cat.actions"));
                        settleAnimations(clock, host, platform);
                        assertEquals(0, runtime.activeTickers());
                        var actionEntry = findWidgetByTag(runtime.root(), "catalog.entry.action-button");
                        assertNotNull(actionEntry);
                        actionEntry.bringIntoView(BringIntoViewOptions.MINIMAL_INSTANT);
                        host.drainPending();
                        platform.commit();
                        platform.click(platform.requireByTestTag("catalog.entry.action-button"));
                        settleAnimations(clock, host, platform);
                        var previewBtn = findWidgetOfType(runtime.root(), ActionButtonWidget.class);
                        assertNotNull(previewBtn, "Expected ActionButtonWidget inside detail stage preview");
                        platform.click(platform.requireByTestTag("catalog.previewOptions"));
                        host.drainPending();
                        platform.commit();
                        var disabledToggle = platform.findAll(n -> n.role() == SemanticRole.SWITCH
                                && n.name().equals("Disabled")).getFirst();
                        platform.click(disabledToggle);
                        host.drainPending();
                        platform.commit();
                        assertNull(runtime.lastFailure());
                        assertTrue(previewBtn.isMounted(), "Toggling Disabled must preserve detail preview mount");
                    }
                });
            }
        } finally {
            Locale.setDefault(Locale.Category.DISPLAY, previousLocale);
        }
    }

    /// Verifies compact viewport and vertical writing modes layout with finite non-negative extents.
    @Test void compactAndVerticalWritingModeLayoutCleanly() throws IOException {
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            OrutoShowcase.runHeadless(host, PAGE_CATALOG, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    runtime.configureViewport(new Size(420f, 760f), 1f, Color.WHITE);
                    host.drainPending();
                    platform.commit();
                    assertNull(runtime.lastFailure());
                    var compactGeom = runtime.root().layoutGeometry();
                    assertNotNull(compactGeom);
                    var compactBounds = compactGeom.logicalBounds();
                    assertTrue(Float.isFinite(compactBounds.width()) && compactBounds.width() >= 0f);
                    assertTrue(Float.isFinite(compactBounds.height()) && compactBounds.height() >= 0f);
                }
            });
        }

        // Verify live vertical writing mode (Chinese VERTICAL_RL) via AppearanceStudio in a fresh host.
        var previousLocale = Locale.getDefault(Locale.Category.DISPLAY);
        try {
            Locale.setDefault(Locale.Category.DISPLAY, Locale.SIMPLIFIED_CHINESE);
            try (var host = new VirtualOutputHost(new AtomicLong()::get, 1)) {
                OrutoShowcase.runHeadless(host, PAGE_CATALOG, (runtime, resources) -> {
                    try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                        host.drainPending();
                        platform.commit();
                        platform.click(platform.requireByTestTag("gallery.appearanceStudio"));
                        host.drainPending();
                        platform.commit();
                        var toggle = platform.findAll(n -> n.role() == SemanticRole.SWITCH).stream()
                                .filter(n -> n.name().contains("竖") || n.name().contains("Vertical"))
                                .findFirst();
                        assertTrue(toggle.isPresent(), "Expected vertical layout toggle in AppearanceStudio");
                        platform.click(toggle.get());
                        host.drainPending();
                        platform.commit();
                        assertNull(runtime.lastFailure());
                        var vertGeom = runtime.root().layoutGeometry();
                        assertNotNull(vertGeom);
                        var vertBounds = vertGeom.logicalBounds();
                        assertTrue(Float.isFinite(vertBounds.width()) && vertBounds.width() >= 0f);
                        assertTrue(Float.isFinite(vertBounds.height()) && vertBounds.height() >= 0f);
                    }
                });
            }
        } finally {
            Locale.setDefault(Locale.Category.DISPLAY, previousLocale);
        }
    }

    /// Verifies directory tree indentation, EXPANDED semantics, accordion/chevron animations, and Zero Idle Cost.
    @Test void directoryAccordionAnimatesPreservesHierarchyAndSettlesIdle() throws IOException {
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            OrutoShowcase.runHeadless(host, PAGE_CATALOG, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    host.drainPending();
                    platform.commit();
                    assertNull(runtime.lastFailure());
                    assertEquals(0, runtime.activeTickers(), "Initial catalog mount must have zero active tickers");

                    var actionsSem = platform.requireByTestTag("catalog.cat.actions");
                    var inputsSem = platform.requireByTestTag("catalog.cat.inputs");
                    assertTrue(actionsSem.hasFlag(SemanticFlag.EXPANDED));
                    assertFalse(inputsSem.hasFlag(SemanticFlag.EXPANDED));

                    var actionsWidget = findWidgetByTag(runtime.root(), "catalog.cat.actions");
                    var actionEntry = findWidgetByTag(runtime.root(), "catalog.entry.action-button");
                    assertNotNull(actionsWidget);
                    assertNotNull(actionEntry);
                    assertNotNull(actionsWidget.layoutGeometry());
                    assertNotNull(actionEntry.layoutGeometry());
                    assertTrue(actionEntry.layoutGeometry().logicalBounds().x()
                                    > actionsWidget.layoutGeometry().logicalBounds().x(),
                            "Child control entry must be horizontally indented relative to category header");

                    // Expanding Inputs starts spring animations and settles cleanly back to zero tickers.
                    platform.click(inputsSem);
                    host.drainPending();
                    platform.commit();
                    assertTrue(runtime.activeTickers() > 0, "Expected active spring animations after switching category");

                    settleAnimations(clock, host, platform);
                    assertEquals(0, runtime.activeTickers());
                    assertTrue(platform.requireByTestTag("catalog.cat.inputs").hasFlag(SemanticFlag.EXPANDED));
                    assertFalse(platform.requireByTestTag("catalog.cat.actions").hasFlag(SemanticFlag.EXPANDED));

                    var inputsWidget = findWidgetByTag(runtime.root(), "catalog.cat.inputs");
                    var textFieldEntry = findWidgetByTag(runtime.root(), "catalog.entry.text-field");
                    assertNotNull(inputsWidget);
                    assertNotNull(textFieldEntry);
                    assertNotNull(inputsWidget.layoutGeometry());
                    assertNotNull(textFieldEntry.layoutGeometry());
                    assertTrue(textFieldEntry.layoutGeometry().logicalBounds().height() > 0f);
                    assertTrue(textFieldEntry.layoutGeometry().logicalBounds().x()
                                    > inputsWidget.layoutGeometry().logicalBounds().x(),
                            "Expanded Inputs child entry must remain indented relative to its header");

                    // Clicking the already-expanded category header on the overview grid collapses it cleanly.
                    platform.click(platform.requireByTestTag("catalog.cat.inputs"));
                    settleAnimations(clock, host, platform);
                    assertEquals(0, runtime.activeTickers());
                    assertFalse(platform.requireByTestTag("catalog.cat.inputs").hasFlag(SemanticFlag.EXPANDED));

                    // Under REDUCED_MOTION, switching categories snaps immediately with zero active tickers.
                    runtime.updateEnvironment(runtime.root().environment().with(Environment.REDUCED_MOTION, true));
                    host.drainPending();
                    platform.commit();
                    platform.click(platform.requireByTestTag("catalog.cat.actions"));
                    host.drainPending();
                    platform.commit();
                    assertEquals(0, runtime.activeTickers(), "REDUCED_MOTION must snap directory transitions");
                    assertTrue(platform.requireByTestTag("catalog.cat.actions").hasFlag(SemanticFlag.EXPANDED));
                }
            });
        }
    }

    /// Verifies local stage dialog overlay inherits Material 3 theme inside a Light Oruto window.
    @Test void localOverlayInheritsPreviewThemeScope() throws IOException {
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            OrutoShowcase.runHeadless(host, PAGE_CATALOG, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    host.drainPending();
                    platform.commit();

                    platform.click(platform.requireByTestTag("catalog.cat.material3"));
                    settleAnimations(clock, host, platform);
                    platform.click(platform.requireByTestTag("catalog.entry.m3-dialog"));
                    settleAnimations(clock, host, platform);

                    var openBtn = platform.findAll(n -> n.role() == SemanticRole.BUTTON
                            && n.name().equals("Present M3Dialog")).getFirst();
                    platform.click(openBtn);
                    host.drainPending();
                    platform.commit();
                    assertNull(runtime.lastFailure());

                    var dialog = findWidgetOfType(runtime.root(), DialogWidget.class);
                    assertNotNull(dialog, "Expected M3Dialog to mount inside the local ThemeScope overlay stack");
                    assertNotNull(Theme.from(dialog.environment()).extension(Material3Tokens.class));
                    assertNotEquals(ThemeAppearance.HIGH_CONTRAST, Theme.from(dialog.environment()).appearance());
                }
            });
        }
    }
}
