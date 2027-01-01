package org.glavo.oruto.theme.material3.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.scroll.NestedScrollDelta;
import org.glavo.oruto.core.scroll.NestedScrollSource;
import org.glavo.oruto.core.scroll.NestedScrollVelocity;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.component.M3BottomAppBar;
import org.glavo.oruto.theme.material3.component.M3BottomAppBarScrollBehavior;
import org.glavo.oruto.theme.material3.component.M3BottomAppBarWidget;
import org.glavo.oruto.theme.material3.component.M3Fab;
import org.glavo.oruto.widgets.IconButton;
import org.glavo.oruto.widgets.icon.Icon;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link M3BottomAppBar} layout geometry and {@link M3BottomAppBarScrollBehavior} scroll-hide.
@NotNullByDefault
final class M3BottomAppBarTest {
    @Test void renders80dpBarWithActionsAndFabAndScrollsOffScreen() {
        var behavior = M3BottomAppBarScrollBehavior.exitOnScroll();
        var theme = Material3Theme.light();
        var bar = (M3BottomAppBarWidget) M3BottomAppBar.of(
                        IconButton.of(StandardIcon.SEARCH, "Search", () -> {}),
                        IconButton.of(StandardIcon.SETTINGS, "Settings", () -> {}))
                .fab(M3Fab.of(Icon.of(StandardIcon.PLUS).size(20f), "Add", () -> {}))
                .scrollBehavior(behavior)
                .materialize();

        try (var h = HeadlessTestPlatform.create(new Size(420f, 200f), 1f, Color.WHITE)) {
            h.mount(FlexWidget.create(FlexDirection.COLUMN).children(bar),
                    theme.environment()
                            .with(TextWidget.FONTS, M3TestFonts.chain())
                            .with(Environment.REDUCED_MOTION, true));
            h.commit();

            var geom = bar.layoutGeometry();
            assertNotNull(geom);
            assertEquals(80f, geom.logicalBounds().height(), 0.5f);
            assertEquals(0f, behavior.offset(), 0.01f);
            assertEquals(0, h.runtime().activeTickers());

            var conn = behavior.nestedScrollConnection();
            conn.onPreScroll(new NestedScrollDelta(0d, 48d), NestedScrollSource.DRAG);
            h.commit();
            assertEquals(48f, behavior.offset(), 0.01f);

            // Fling downward past midpoint snaps cleanly to hidden (80dp) with zero idle tickers.
            conn.onPostFling(NestedScrollVelocity.ZERO, new NestedScrollVelocity(0d, 400d));
            h.commit();
            assertEquals(80f, behavior.offset(), 0.01f);
            assertEquals(0, h.runtime().activeTickers());

            // Scrolling back up reveals bar immediately.
            conn.onPreScroll(new NestedScrollDelta(0d, -100d), NestedScrollSource.DRAG);
            h.commit();
            assertEquals(0f, behavior.offset(), 0.01f);
            assertEquals(0, h.runtime().activeTickers());
        }
    }
}
