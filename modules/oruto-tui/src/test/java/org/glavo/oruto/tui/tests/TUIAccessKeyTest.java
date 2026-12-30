package org.glavo.oruto.tui.tests;

import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.input.KeyTipEntry;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.tui.CellBuffer;
import org.glavo.oruto.tui.TUISceneRenderer;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies TUI KeyTip badge rendering onto a terminal {@link CellBuffer}.
@NotNullByDefault
final class TUIAccessKeyTest {
    /// Active KeyTip entries render `[F]` badge characters at their anchor cell coordinates.
    @Test void rendersBracketedKeyTipBadges() {
        var buffer = new CellBuffer(20, 5);
        var renderer = new TUISceneRenderer();
        var tip = new KeyTipEntry(
                BoxWidget.create(),
                "F",
                new Rect(16f, 16f, 40f, 16f),
                new Rect(16f, 16f, 24f, 16f),
                true);
        renderer.renderKeyTips(List.of(tip), 8f, 16f, buffer);
        assertEquals('[', buffer.codepoint(2, 1));
        assertEquals('F', buffer.codepoint(3, 1));
        assertEquals(']', buffer.codepoint(4, 1));
    }
}
