package org.glavo.oruto.platform.web.tests;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.web.internal.WebPopupPositioner;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Owner-relative placement preserves gaps on both axes.
@NotNullByDefault
final class WebPopupPositionerTest {
    /// Checks independent axis flipping and clamping for an oversized popup.
    @Test void flipsAndClamps() {
        for (var rule : PopupFlipRule.values()) {
            var anchor = new PopupAnchor(new Rect(90, 90, 5, 5), new Point(1, 2), rule);
            float x = rule == PopupFlipRule.FLIP_BOTH || rule == PopupFlipRule.FLIP_HORIZONTAL ? 74 : 80;
            float y = rule == PopupFlipRule.FLIP_BOTH || rule == PopupFlipRule.FLIP_VERTICAL ? 58 : 70;
            assertEquals(new Rect(x, y, 20, 30),
                    WebPopupPositioner.position(anchor, new Size(20, 30), new Size(100, 100)));
            assertEquals(new Rect(0, 0, 10, 10),
                    WebPopupPositioner.position(anchor, new Size(20, 30), new Size(10, 10)));
        }
    }
}
