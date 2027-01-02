package org.glavo.oruto.devtools.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.devtools.DevToolsSession;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies DevTools soft-keyboard simulation publishes {@link Environment#IME_INSETS} and
/// {@link Environment#INPUT_PANE_RECT} without modifying static {@link Environment#SAFE_INSETS}.
@NotNullByDefault
final class DevToolsSoftKeyboardTest {
    /// Toggling Simulate Soft Keyboard publishes a 300dp bottom occlusion bar and clears cleanly.
    @Test
    void togglesSimulatedSoftKeyboardWithoutTouchingSafeInsets() {
        try (var runtime = new UIRuntime()) {
            SurfacePresenter presenter = (_, _, _, _, _) -> true;
            var appRoot = BoxWidget.create();
            try (var devtools = DevToolsSession.attach(runtime, presenter, appRoot)) {
                runtime.mount(devtools.rootWidget(),
                        Environment.empty().with(Environment.SAFE_INSETS, new Rect(0, 24, 0, 12)));
                runtime.configureViewport(new Size(800, 700), 1f, Color.WHITE);
                runtime.commitFrame(0L);

                devtools.setOpen(true);
                devtools.setSoftKeyboardSimulated(true);
                runtime.commitFrame(16_000_000L);

                assertTrue(devtools.isSoftKeyboardSimulated());
                assertTrue(devtools.state().softKeyboardSimulated().peek());
                assertEquals(new Rect(0, 24, 0, 12), appRoot.environment().get(Environment.SAFE_INSETS));
                assertEquals(new Rect(0, 0, 0, 300), appRoot.environment().get(Environment.IME_INSETS));
                Rect pane = appRoot.environment().get(Environment.INPUT_PANE_RECT);
                assertEquals(300f, pane.height(), 0.01f);
                assertEquals(400f, pane.y(), 0.01f);

                devtools.clearHardwareSimulation();
                runtime.commitFrame(32_000_000L);

                assertFalse(devtools.isSoftKeyboardSimulated());
                assertEquals(Rect.EMPTY, appRoot.environment().get(Environment.IME_INSETS));
                assertEquals(Rect.EMPTY, appRoot.environment().get(Environment.INPUT_PANE_RECT));
                assertEquals(new Rect(0, 24, 0, 12), appRoot.environment().get(Environment.SAFE_INSETS));
            }
        }
    }
}
