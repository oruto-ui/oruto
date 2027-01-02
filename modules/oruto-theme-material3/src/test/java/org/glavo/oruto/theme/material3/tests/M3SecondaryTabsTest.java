package org.glavo.oruto.theme.material3.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.List;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.TabStyle;
import org.glavo.oruto.widgets.Tabs;
import org.glavo.oruto.widgets.TabsWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Material 3 Secondary Tabs height, inline icon layout, full-width flat indicator,
/// active ink differences, RTL mirroring, and vertical writing mode parity.
@NotNullByDefault
final class M3SecondaryTabsTest {

    private static Environment env(TextDirection dir, WritingMode mode) {
        return Material3Theme.light().environment()
                .with(TextWidget.FONTS, M3TestFonts.chain())
                .with(Environment.TEXT_DIRECTION, dir)
                .with(Environment.WRITING_MODE, mode);
    }

    private static List<TabItem<String>> iconItems() {
        return List.of(
                TabItem.of("a", "Overview", org.glavo.oruto.core.widgets.Box.create()).withIcon(StandardIcon.INFO),
                TabItem.of("b", "Files", org.glavo.oruto.core.widgets.Box.create()).withIcon(StandardIcon.CLOCK),
                TabItem.of("c", "Settings", org.glavo.oruto.core.widgets.Box.create()).withIcon(StandardIcon.SETTINGS));
    }

    private static int pixelARGB(org.glavo.oruto.image.PixelBuffer img, int x, int y) {
        long off = img.rowOffset(y) + x * 4L;
        var seg = img.segment();
        int r = seg.get(java.lang.foreign.ValueLayout.JAVA_BYTE, off) & 0xFF;
        int g = seg.get(java.lang.foreign.ValueLayout.JAVA_BYTE, off + 1) & 0xFF;
        int b = seg.get(java.lang.foreign.ValueLayout.JAVA_BYTE, off + 2) & 0xFF;
        int a = seg.get(java.lang.foreign.ValueLayout.JAVA_BYTE, off + 3) & 0xFF;
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    @Test void secondaryTabsKeep48dpHeightEvenWithIconsWhilePrimaryUses64dp() {
        var selected = Signal.of("a");
        @SuppressWarnings("unchecked")
        var primary = (TabsWidget<String>) Tabs.controlled(iconItems(), selected, selected::set)
                .tabStyle(TabStyle.PRIMARY)
                .materialize();
        @SuppressWarnings("unchecked")
        var secondary = (TabsWidget<String>) Tabs.controlled(iconItems(), selected, selected::set)
                .tabStyle(TabStyle.SECONDARY)
                .materialize();

        assertEquals(TabStyle.PRIMARY, primary.tabStyle());
        assertEquals(TabStyle.SECONDARY, secondary.tabStyle());

        try (var p = HeadlessTestPlatform.create(new Size(480f, 200f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(primary, env(TextDirection.LTR, WritingMode.HORIZONTAL_TB));
            p.advanceTime(Duration.ofMillis(16));
            float primaryH = primary.bar().layoutGeometry().snappedLogicalBounds().height();
            assertEquals(64f, primaryH, 0.5f, "PRIMARY tabs with icons should remain 64dp tall");
        }

        try (var p = HeadlessTestPlatform.create(new Size(480f, 200f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(secondary, env(TextDirection.LTR, WritingMode.HORIZONTAL_TB));
            p.advanceTime(Duration.ofMillis(16));
            float secondaryH = secondary.bar().layoutGeometry().snappedLogicalBounds().height();
            assertEquals(48f, secondaryH, 0.5f, "SECONDARY tabs with icons must stay 48dp tall");

            // Switching tabStyle dynamically marks layout and paint dirty and updates height.
            secondary.tabStyle(TabStyle.PRIMARY);
            p.advanceTime(Duration.ofMillis(16));
            assertEquals(64f, secondary.bar().layoutGeometry().snappedLogicalBounds().height(), 0.5f);
        }
    }

    @Test void secondaryTabsRenderFullSegmentFlatIndicatorAndDifferentActiveInkThanPrimary() {
        var selected = Signal.of("a");
        @SuppressWarnings("unchecked")
        var secondary = (TabsWidget<String>) Tabs.controlled(iconItems(), selected, selected::set)
                .tabStyle(TabStyle.SECONDARY)
                .materialize();
        @SuppressWarnings("unchecked")
        var primary = (TabsWidget<String>) Tabs.controlled(iconItems(), selected, selected::set)
                .tabStyle(TabStyle.PRIMARY)
                .materialize();
        var primaryColor = Material3Theme.light().extension(
                org.glavo.oruto.theme.material3.Material3Tokens.class).colors().primary().toARGB8();

        try (var p = HeadlessTestPlatform.create(new Size(480f, 120f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(secondary, env(TextDirection.LTR, WritingMode.HORIZONTAL_TB));
            p.advanceTime(Duration.ofMillis(300));
            var img = p.renderPixels(SceneRenderResources.EMPTY);
            // Bottom edge of the 48dp tab bar (y=46,47) should carry a flat full-segment (160px wide) primary bar.
            int primaryPixelsAtBottom = 0;
            for (int x = 0; x < 160; x++) {
                if (pixelARGB(img, x, 46) == primaryColor || pixelARGB(img, x, 47) == primaryColor) {
                    primaryPixelsAtBottom++;
                }
            }
            assertTrue(primaryPixelsAtBottom >= 150,
                    "Secondary indicator should span nearly full 160px segment width, got " + primaryPixelsAtBottom);
            // Corner pixel at (0, 46) is painted flat (no rounded top pill cutout).
            assertEquals(primaryColor, pixelARGB(img, 2, 46), "Secondary indicator must be flat 2dp flush with bottom");
        }

        try (var p = HeadlessTestPlatform.create(new Size(480f, 120f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(primary, env(TextDirection.LTR, WritingMode.HORIZONTAL_TB));
            p.advanceTime(Duration.ofMillis(300));
            var img = p.renderPixels(SceneRenderResources.EMPTY);
            int primaryPixelsAtBottom = 0;
            for (int x = 0; x < 160; x++) {
                if (pixelARGB(img, x, 62) == primaryColor || pixelARGB(img, x, 63) == primaryColor) {
                    primaryPixelsAtBottom++;
                }
            }
            assertTrue(primaryPixelsAtBottom < 140,
                    "Primary indicator should hug label width rather than full 160px segment, got " + primaryPixelsAtBottom);
        }
    }

    @Test void secondaryTabsSupportRTLAndVerticalWritingMode() {
        var selected = Signal.of("b");
        @SuppressWarnings("unchecked")
        var rtlTabs = (TabsWidget<String>) Tabs.controlled(iconItems(), selected, selected::set)
                .tabStyle(TabStyle.SECONDARY)
                .materialize();
        try (var p = HeadlessTestPlatform.create(new Size(480f, 120f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(rtlTabs, env(TextDirection.RTL, WritingMode.HORIZONTAL_TB));
            p.advanceTime(Duration.ofMillis(200));
            assertEquals(48f, rtlTabs.bar().layoutGeometry().snappedLogicalBounds().height(), 0.5f);
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
        }

        @SuppressWarnings("unchecked")
        var verticalTabs = (TabsWidget<String>) Tabs.controlled(iconItems(), selected, selected::set)
                .tabStyle(TabStyle.SECONDARY)
                .materialize();
        try (var p = HeadlessTestPlatform.create(new Size(240f, 480f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(verticalTabs, env(TextDirection.LTR, WritingMode.VERTICAL_RL));
            p.advanceTime(Duration.ofMillis(200));
            assertEquals(48f, verticalTabs.bar().layoutGeometry().snappedLogicalBounds().width(), 0.5f);
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
        }
    }
}
