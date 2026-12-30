package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.scroll.BringIntoViewOptions;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.widgets.DisclosureWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link DisclosureWidget} expands and reveals descendants on bubbling bring-into-view.
@NotNullByDefault
final class DisclosureBringIntoViewTest {
    /// Calling bringIntoView on a child inside a collapsed retained Disclosure expands it and scrolls into view.
    @Test void expandsCollapsedDisclosureAndScrolls() {
        var child = BoxWidget.create().fixedSize(100f, 60f);
        var disclosure = DisclosureWidget.of("Details", child).keepMounted(true);
        var scroll = new ScrollViewWidget(FlexWidget.create(FlexDirection.BLOCK).children(
                BoxWidget.create().fixedSize(200f, 400f),
                disclosure));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300f, 200f), 1f, Color.WHITE);
            ui.mount(scroll);
            ui.commitFrame(0L);
            assertFalse(disclosure.isExpanded());
            assertEquals(0d, scroll.scrollY(), 1e-2d);

            child.bringIntoView(BringIntoViewOptions.MINIMAL_INSTANT);
            ui.commitFrame(16_000_000L);

            assertTrue(disclosure.isExpanded(), "Disclosure should expand for bringIntoView");
            assertTrue(scroll.scrollY() > 200d, "ScrollView should scroll expanded child into view");
        }
    }
}
