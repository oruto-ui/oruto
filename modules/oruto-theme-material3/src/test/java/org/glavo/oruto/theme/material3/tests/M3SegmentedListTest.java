package org.glavo.oruto.theme.material3.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.material3.M3ListSegmentPosition;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.component.M3ListItem;
import org.glavo.oruto.theme.material3.component.M3ListItemWidget;
import org.glavo.oruto.theme.material3.component.M3SegmentedList;
import org.glavo.oruto.theme.material3.component.M3SegmentedListWidget;
import org.glavo.oruto.widgets.ListItem;
import org.glavo.oruto.widgets.ListItemSkin;
import org.glavo.oruto.widgets.ListItemWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies {@link M3SegmentedList} positional corner injection, `2dp` gaps, Expressive selection
/// corner morphing, divider suppression, and compatibility with both {@code M3ListItem} and neutral {@code ListItem}.
@NotNullByDefault
final class M3SegmentedListTest {

    @Test void singleItemGetsOnlyPositionAndLargeCorners() {
        var list = (M3SegmentedListWidget) M3SegmentedList.of(
                ListItem.of("Solo").showDivider(true)).materialize();
        assertEquals(M3ListSegmentPosition.ONLY, list.positionOf(0));
        var theme = Material3Theme.light();
        var skin = ListItemSkin.resolve(theme);
        var item = (ListItemWidget) list.children().getFirst();
        var radii = skin.cornerRadii(item, theme, false, false);
        assertEquals(16f, radii.topLeft(), 0.01f);
        assertEquals(16f, radii.bottomRight(), 0.01f);
        assertTrue(skin.suppressesDivider(item, theme));
    }

    @Test void multiItemPositionsGapsSelectionMorphAndNeutralListItemSupport() {
        var selected = Signal.ofBoolean(false);
        var list = (M3SegmentedListWidget) M3SegmentedList.of(
                        ListItem.of("First").showDivider(true).selected(selected),
                        M3ListItem.of("Middle").divider(true),
                        () -> M3ListItemWidget.of("Last"))
                .materialize();
        assertEquals(2f, list.gap(), 0.01f);
        assertEquals(M3ListSegmentPosition.FIRST, list.positionOf(0));
        assertEquals(M3ListSegmentPosition.MIDDLE, list.positionOf(1));
        assertEquals(M3ListSegmentPosition.LAST, list.positionOf(2));

        var theme = Material3Theme.builder().motion(Material3MotionScheme.EXPRESSIVE).build();
        var tokens = theme.extension(Material3Tokens.class);
        assertNotNull(tokens);
        var skin = ListItemSkin.resolve(theme);
        var first = (ListItemWidget) list.children().get(0);
        var middle = (ListItemWidget) list.children().get(1);
        var last = (M3ListItemWidget) list.children().get(2);

        // Resting geometry: 16dp outer, 4dp inner.
        var firstRadii = skin.cornerRadii(first, theme, false, false);
        assertEquals(16f, firstRadii.topLeft(), 0.01f);
        assertEquals(4f, firstRadii.bottomLeft(), 0.01f);
        assertEquals(tokens.colors().surfaceContainerLow(), skin.background(first, theme, false));

        var midRadii = skin.cornerRadii(middle, theme, false, false);
        assertEquals(4f, midRadii.topLeft(), 0.01f);
        assertEquals(4f, midRadii.bottomRight(), 0.01f);

        // Under Expressive motion, selecting a segmented row morphs all corners to 16dp with secondaryContainer fill.
        var selRadii = skin.cornerRadii(first, theme, true, false);
        assertEquals(16f, selRadii.topLeft(), 0.01f);
        assertEquals(16f, selRadii.bottomLeft(), 0.01f);
        assertEquals(tokens.colors().secondaryContainer(), skin.background(first, theme, true));
        assertEquals(M3ListSegmentPosition.LAST, M3ListSegmentPosition.of(last));

        var env = theme.environment().with(TextWidget.FONTS, M3TestFonts.chain());
        try (var p = HeadlessTestPlatform.create(new Size(360f, 260f), 1f, theme.palette().canvas())) {
            p.mount(list, env);
            p.advanceTime(Duration.ofMillis(16));
            float y0 = list.children().get(0).layoutGeometry().snappedLogicalBounds().y();
            float h0 = list.children().get(0).layoutGeometry().snappedLogicalBounds().height();
            float y1 = list.children().get(1).layoutGeometry().snappedLogicalBounds().y();
            assertEquals(2f, y1 - (y0 + h0), 0.5f, "Adjacent segments must be separated by a 2dp gap");

            selected.set(true);
            p.advanceTime(Duration.ofMillis(200));
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
        }
    }
}
