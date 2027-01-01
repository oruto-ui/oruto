package org.glavo.oruto.theme.material3.tests;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.theme.material3.component.M3FabMenu;
import org.glavo.oruto.theme.material3.component.M3FabMenuItem;
import org.glavo.oruto.theme.material3.component.M3FabMenuWidget;
import org.glavo.oruto.theme.material3.component.M3LoadingIndicator;
import org.glavo.oruto.theme.material3.component.M3LoadingIndicatorWidget;
import org.glavo.oruto.theme.material3.component.M3SplitButton;
import org.glavo.oruto.theme.material3.component.M3SplitButtonSize;
import org.glavo.oruto.theme.material3.component.M3SplitButtonVariant;
import org.glavo.oruto.widgets.SplitButtonWidget;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Tests Material Design 3 Expressive Split Button, FAB Menu, and shape-morphing Loading Indicator.
@NotNullByDefault
final class Material3ExpressiveComponentsTest {
    /// Returns a Material 3 environment carrying the shared test font fallback chain.
    private static Environment env(Theme theme) {
        return theme.environment().with(TextWidget.FONTS, M3TestFonts.chain());
    }

    /// Computes a quick checksum over an RGBA pixel buffer to verify visual frame differences.
    private static long pixelHash(MemorySegment seg, int byteCount) {
        long hash = 1125899906842597L;
        for (int i = 0; i < byteCount; i += 4) {
            hash = 31L * hash + Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, i));
            hash = 31L * hash + Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, i + 1));
            hash = 31L * hash + Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, i + 2));
        }
        return hash;
    }

    /// Verifies Split Button independent subparts, dropdown menu actions, intrinsics, RTL, and zero idle tickers.
    @Test void splitButtonPartsMenuIntrinsicsAndRtl() {
        var theme = Material3Theme.builder()
                .appearance(ThemeAppearance.LIGHT)
                .motion(Material3MotionScheme.EXPRESSIVE)
                .build();
        var primaryClicks = new AtomicInteger();
        var menuClicks = new AtomicInteger();
        try (var p = HeadlessTestPlatform.create(new Size(640f, 360f), 1f, theme.palette().canvas())) {
            var split = (SplitButtonWidget) M3SplitButton.of(StandardIcon.PLUS, "Create",
                            primaryClicks::incrementAndGet,
                            List.of(MenuItem.of("Duplicate", menuClicks::incrementAndGet),
                                    MenuItem.of("Archive", () -> {})))
                    .variant(M3SplitButtonVariant.FILLED)
                    .size(M3SplitButtonSize.MEDIUM)
                    .trailingAccessibleName("Create options")
                    .materialize();
            p.mount(BoxWidget.create().child(split).style(s -> s.paddingInline(60f).paddingBlock(60f)), env(theme));
            assertEquals(0, p.runtime().activeTickers());

            var primaryNode = p.findByRoleAndName(SemanticRole.BUTTON, "Create");
            var menuNode = p.findByRoleAndName(SemanticRole.BUTTON, "Create options");
            assertNotNull(primaryNode);
            assertNotNull(menuNode);
            assertTrue(menuNode.bounds().x() > primaryNode.bounds().maxX());

            p.click(primaryNode);
            p.advanceTime(Duration.ofMillis(400));
            assertEquals(1, primaryClicks.get());
            assertFalse(split.isMenuOpen());

            p.click(menuNode);
            p.advanceTime(Duration.ofMillis(400));
            assertTrue(split.isMenuOpen());
            assertTrue(p.findByRoleAndName(SemanticRole.BUTTON, "Create options").hasFlag(SemanticFlag.EXPANDED));

            var dup = p.findByRoleAndName(SemanticRole.BUTTON, "Duplicate");
            assertNotNull(dup);
            p.click(dup);
            p.advanceTime(Duration.ofMillis(900));
            assertEquals(1, menuClicks.get());
            assertFalse(split.isMenuOpen());
            assertEquals(0, p.runtime().activeTickers());
        }

        // Verify intrinsic(MAX_INLINE) matches unconstrained measure width across all 5 sizes & 4 variants.
        for (var variant : M3SplitButtonVariant.values()) {
            for (var sz : M3SplitButtonSize.values()) {
                try (var p = HeadlessTestPlatform.create(new Size(640f, 240f), 1f, theme.palette().canvas())) {
                    var btn = M3SplitButton.of("Action", () -> {}, List.of(MenuItem.of("Alt", () -> {})))
                            .variant(variant).size(sz).materialize();
                    float[] measured = new float[2];
                    var probe = new ContainerWidget() {
                        { children(btn); }
                        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
                            measured[0] = cx.intrinsic(btn, IntrinsicKind.MAX_INLINE, Float.POSITIVE_INFINITY);
                            var m = cx.layout(btn, BoxConstraints.loose(new Size(640f, 240f)), false);
                            measured[1] = m.width();
                            cx.place(btn, 0f, 0f);
                            return LayoutMetrics.of(limits.maxWidth(), limits.maxHeight());
                        }
                    };
                    p.mount(probe, env(theme));
                    assertEquals(measured[0], measured[1], 1f, variant + "/" + sz);
                }
            }
        }

        // Verify RTL flips trailing menu segment to the physical left edge.
        try (var p = HeadlessTestPlatform.create(new Size(320f, 120f), 1f, theme.palette().canvas())) {
            var split = M3SplitButton.of("Save", () -> {}, List.of(MenuItem.of("Save As", () -> {})))
                    .trailingAccessibleName("Save options").materialize();
            p.mount(BoxWidget.create().child(split).style(s -> s.paddingInline(40f).paddingBlock(40f)),
                    env(theme).with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            var primaryNode = p.findByRoleAndName(SemanticRole.BUTTON, "Save");
            var menuNode = p.findByRoleAndName(SemanticRole.BUTTON, "Save options");
            assertNotNull(primaryNode);
            assertNotNull(menuNode);
            assertTrue(menuNode.bounds().maxX() < primaryNode.bounds().x());
        }
    }

    /// Keyboard expansion skips disabled entries and moves focus into each new menu.
    @Test void keyboardExpansionFocusesFirstEnabledItem() {
        var theme = Material3Theme.light();
        var actions = new AtomicInteger();
        try (var p = HeadlessTestPlatform.create(new Size(600f, 500f), 1f, theme.palette().canvas())) {
            var menu = (M3FabMenuWidget) M3FabMenu.of(Text.of("+"), "Create", List.of(
                    M3FabMenuItem.of(StandardIcon.INFO, "Unavailable", () -> fail()).disabled(true),
                    M3FabMenuItem.of(StandardIcon.PLUS, "New Note", actions::incrementAndGet))).materialize();
            p.mount(new StackWidget().children(BoxWidget.create().child(menu)
                    .style(s -> s.paddingInline(160f).paddingBlock(160f))), env(theme));
            var focus = p.runtime().focusManager();
            assertTrue(focus.requestFocus(new FocusTarget(menu.toggleButton()), FocusOrigin.KEYBOARD));
            for (int count = 1; count <= 2; count++) {
                p.pressKey(PhysicalKey.ENTER, 0, null);
                p.advanceTime(Duration.ofMillis(400));
                assertTrue(menu.isExpanded());
                assertEquals("New Note", java.util.Objects.requireNonNull(focus.currentFocus()).widget().semanticName());
                p.pressKey(PhysicalKey.SPACE, 0, null);
                p.advanceTime(Duration.ofMillis(400));
                assertFalse(menu.isExpanded());
                assertEquals(count, actions.get());
                assertEquals(new FocusTarget(menu.toggleButton()), focus.currentFocus());
            }
        }
    }

    /// Verifies FAB Menu collapsed bounds, overlay expansion, item click, Escape restore, and keyboard skip.
    @Test void fabMenuExpandItemClickEscapeAndDisabledSkip() {
        var theme = Material3Theme.light();
        var noteClicks = new AtomicInteger();
        var folderClicks = new AtomicInteger();
        try (var p = HeadlessTestPlatform.create(new Size(600f, 500f), 1f, theme.palette().canvas())) {
            var menu = (M3FabMenuWidget) M3FabMenu.of(Text.of("+"), "Create menu", List.of(
                            M3FabMenuItem.of(StandardIcon.PLUS, "Create Note", noteClicks::incrementAndGet),
                            M3FabMenuItem.of(StandardIcon.INFO, "Disabled Action", () -> {}).disabled(true),
                            M3FabMenuItem.of(StandardIcon.CALENDAR, "New Folder", folderClicks::incrementAndGet)))
                    .scrim(true)
                    .materialize();
            var root = new StackWidget().children(
                    BoxWidget.create().child(menu).style(s -> s.paddingInline(160f).paddingBlock(160f)));
            p.mount(root, env(theme));
            assertEquals(56f, menu.layoutGeometry().logicalBounds().width(), 0.5f);
            assertEquals(56f, menu.layoutGeometry().logicalBounds().height(), 0.5f);
            assertFalse(menu.isExpanded());
            assertEquals(0, p.runtime().activeTickers());

            var toggle = p.findByRoleAndName(SemanticRole.BUTTON, "Create menu");
            assertNotNull(toggle);
            p.click(toggle);
            p.advanceTime(Duration.ofMillis(400));
            assertTrue(menu.isExpanded());
            assertTrue(p.findByRoleAndName(SemanticRole.BUTTON, "Create menu").hasFlag(SemanticFlag.EXPANDED));
            assertEquals(0, p.runtime().activeTickers());

            // Keyboard Down skips disabled middle item and activates New Folder.
            p.runtime().focusManager().requestFocus(new FocusTarget(menu.toggleButton()), FocusOrigin.KEYBOARD);
            p.commit();
            p.pressKey(PhysicalKey.DOWN, 0, null);
            p.pressKey(PhysicalKey.DOWN, 0, null);
            p.pressKey(PhysicalKey.ENTER, 0, null);
            p.advanceTime(Duration.ofMillis(400));
            assertEquals(1, folderClicks.get());
            assertFalse(menu.isExpanded());
            assertEquals(menu.toggleButton(), p.runtime().focusManager().currentFocus().widget());

            // Reopen and verify Escape closes and restores focus to toggle FAB.
            p.click(toggle);
            p.advanceTime(Duration.ofMillis(400));
            assertTrue(menu.isExpanded());
            p.pressKey(PhysicalKey.ESCAPE, 0, null);
            p.advanceTime(Duration.ofMillis(400));
            assertFalse(menu.isExpanded());
            assertEquals(menu.toggleButton(), p.runtime().focusManager().currentFocus().widget());
            assertEquals(0, p.runtime().activeTickers());

            // Clicking Create Note directly fires action and collapses.
            p.click(toggle);
            p.advanceTime(Duration.ofMillis(400));
            var noteItem = p.findByRoleAndName(SemanticRole.MENU_ITEM, "Create Note");
            assertNotNull(noteItem);
            p.click(noteItem);
            p.advanceTime(Duration.ofMillis(400));
            assertEquals(1, noteClicks.get());
            assertFalse(menu.isExpanded());
        }
    }

    /// Verifies Loading Indicator morphs across frames, renders across themes, and drops to 0 tickers when idle or reduced.
    @Test void loadingIndicatorMorphsAndHonorsZeroIdleCost() {
        var light = Material3Theme.light();
        try (var p = HeadlessTestPlatform.create(new Size(120f, 120f), 1f, Color.WHITE)) {
            var active = Signal.ofBoolean(true);
            var indicator = (M3LoadingIndicatorWidget) M3LoadingIndicator.controlled(active)
                    .size(64f).materialize();
            p.mount(BoxWidget.create().child(indicator).style(s -> s.paddingInline(20f).paddingBlock(20f)), env(light));
            assertEquals(SemanticRole.PROGRESS_BAR, indicator.semanticRole());
            assertEquals(1, p.runtime().activeTickers());

            long h0;
            try (var px = p.renderPixels(SceneRenderResources.EMPTY)) {
                h0 = pixelHash(px.segment(), px.strideBytes() * px.height());
            }
            p.advanceTime(Duration.ofMillis(325));
            long h1;
            try (var px = p.renderPixels(SceneRenderResources.EMPTY)) {
                h1 = pixelHash(px.segment(), px.strideBytes() * px.height());
            }
            p.advanceTime(Duration.ofMillis(325));
            long h2;
            try (var px = p.renderPixels(SceneRenderResources.EMPTY)) {
                h2 = pixelHash(px.segment(), px.strideBytes() * px.height());
            }
            assertNotEquals(h0, h1, "Expected distinct morphed frame at 325ms");
            assertNotEquals(h1, h2, "Expected distinct morphed frame at 650ms");

            // Pausing immediately drops active tickers to 0.
            active.set(false);
            p.commit();
            assertEquals(0, p.runtime().activeTickers());
        }

        // Reduced motion env and Material3MotionScheme.REDUCED both report 0 active tickers.
        var reducedTheme = Material3Theme.of(ThemeAppearance.LIGHT, Material3Theme.DEFAULT_SEED,
                Material3SchemeVariant.TONAL_SPOT, 0.0, Material3MotionScheme.REDUCED, Density.COMFORTABLE);
        for (var cfg : List.of(
                env(light).with(Environment.REDUCED_MOTION, true),
                env(reducedTheme))) {
            try (var p = HeadlessTestPlatform.create(new Size(80f, 80f), 1f, Color.WHITE)) {
                var widget = M3LoadingIndicator.contained().size(48f).materialize();
                p.mount(widget, cfg);
                assertEquals(0, p.runtime().activeTickers());
                try (var px = p.renderPixels(SceneRenderResources.EMPTY)) {
                    assertTrue(px.width() == 80 && px.height() == 80);
                }
            }
        }

        // Light, Dark, and High-Contrast variants render both contained and uncontained cleanly.
        for (var theme : List.of(Material3Theme.light(), Material3Theme.dark(), Material3Theme.highContrast())) {
            try (var p = HeadlessTestPlatform.create(new Size(160f, 80f), 1f, theme.palette().canvas())) {
                var row = FlexWidget.create(FlexDirection.ROW).gap(16f).children(
                        M3LoadingIndicator.create().active(false).materialize(),
                        M3LoadingIndicator.contained().active(false).materialize());
                p.mount(row, env(theme));
                assertEquals(0, p.runtime().activeTickers());
                try (var px = p.renderPixels(SceneRenderResources.EMPTY)) {
                    assertTrue(px.width() > 0 && px.height() > 0);
                }
            }
        }
    }

    /// Expanding and collapsing M3FabMenuWidget restores focus to the prior target.
    @Test void fabMenuRestoresFocusOnCollapse() {
        var menu = (M3FabMenuWidget) M3FabMenu.of(
                Text.of("+"), "Create",
                List.of(M3FabMenuItem.of(StandardIcon.INFO, "Edit", () -> {}))).materialize();
        var trigger = org.glavo.oruto.core.control.Button.of("Other", () -> {});
        var root = FlexWidget.create(FlexDirection.ROW).children(trigger, menu);
        try (var p = HeadlessTestPlatform.create(new Size(320f, 320f), 1f, Color.WHITE)) {
            p.mount(root, env(Material3Theme.light()));
            p.runtime().focusManager().requestFocus(
                    new org.glavo.oruto.core.focus.FocusTarget(trigger),
                    org.glavo.oruto.core.focus.FocusOrigin.KEYBOARD);
            menu.expand(true);
            p.commit();
            menu.collapse(true);
            p.commit();
            assertSame(trigger, p.runtime().focusManager().currentFocus().widget());
        }
    }
}
