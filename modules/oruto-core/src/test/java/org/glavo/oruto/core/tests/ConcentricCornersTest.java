package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies concentric corner deflation, fallback, clamping, and preserved child structure.
@NotNullByDefault
final class ConcentricCornersTest {
    /// Deflates outer radii by border + padding without inserting wrapper nodes.
    @Test void nestedBoxesDeflateAndClampAtZero() {
        var inner = BoxWidget.create().concentricCorners(6f).size(40, 40);
        var middle = BoxWidget.create().concentricCorners(true)
                .borderWidth(BorderWidth.dp(2))
                .style(s -> s.paddingInline(10).paddingBlock(10))
                .child(inner);
        var outer = BoxWidget.create()
                .borderWidth(BorderWidth.dp(2))
                .style(s -> s.set(StyleKey.CORNER_RADII, CornerRadii.all(24f)).paddingInline(8).paddingBlock(8))
                .child(middle);

        assertSame(middle, outer.children().getFirst());
        assertSame(inner, middle.children().getFirst());

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 200), 1f, Color.WHITE);
            ui.mount(outer);
            ui.commitFrame(1L);

            assertEquals(CornerRadii.all(14f), middle.resolvedCornerRadii(1f));
            assertEquals(CornerRadii.all(2f), inner.resolvedCornerRadii(1f));

            // Dynamic update of outer radius propagates immediately.
            outer.style(s -> s.set(StyleKey.CORNER_RADII, CornerRadii.all(20f)).paddingInline(8).paddingBlock(8));
            ui.commitFrame(2L);
            assertEquals(CornerRadii.all(10f), middle.resolvedCornerRadii(1f));
            assertEquals(CornerRadii.ZERO, inner.resolvedCornerRadii(1f));
        }

        // Unnested concentric box uses its fallback radius.
        var standalone = BoxWidget.create().concentricCorners(6f).size(30, 30);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100, 100), 1f, Color.WHITE);
            ui.mount(standalone, Environment.empty());
            ui.commitFrame(1L);
            assertEquals(CornerRadii.all(6f), standalone.resolvedCornerRadii(1f));
        }
    }
}
