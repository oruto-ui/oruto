package org.glavo.oruto.widgets.osk.tests;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.widgets.osk.OSKHostWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link OSKHostWidget} publishes dynamic {@link Environment#IME_INSETS} and
/// {@link Environment#INPUT_PANE_RECT} to its content subtree when opened and resets them on close.
@NotNullByDefault
final class OSKInputPaneIntegrationTest {
    /// Opening OSK publishes matching bottom IME inset and occluded rectangle; hiding resets to Rect.EMPTY.
    @Test
    void publishesAndClearsInputPaneEnvironment() {
        try (var runtime = new UIRuntime()) {
            var content = BoxWidget.create().width(400).height(400);
            var host = OSKHostWidget.of(content);
            runtime.mount(host, Environment.empty().with(
                    org.glavo.oruto.core.widgets.TextWidget.FONTS,
                    TestFonts.chain()));
            runtime.configureViewport(new Size(400, 600), 1f, org.glavo.oruto.base.color.Color.WHITE);
            runtime.commitFrame(0L);

            assertEquals(Rect.EMPTY, content.environment().get(Environment.IME_INSETS));
            assertEquals(Rect.EMPTY, content.environment().get(Environment.INPUT_PANE_RECT));

            host.show();
            runtime.commitFrame(16_000_000L);

            Rect ime = content.environment().get(Environment.IME_INSETS);
            Rect pane = content.environment().get(Environment.INPUT_PANE_RECT);
            assertTrue(ime.height() > 0f, "Expected positive bottom IME inset when OSK is open, got " + ime);
            assertEquals(0f, ime.x());
            assertEquals(0f, ime.y());
            assertEquals(0f, ime.width());
            assertEquals(ime.height(), pane.height(), 0.01f);
            assertEquals(600f - ime.height(), pane.y(), 0.01f);

            host.hide();
            runtime.commitFrame(32_000_000L);

            assertEquals(Rect.EMPTY, content.environment().get(Environment.IME_INSETS));
            assertEquals(Rect.EMPTY, content.environment().get(Environment.INPUT_PANE_RECT));
        }
    }
}
