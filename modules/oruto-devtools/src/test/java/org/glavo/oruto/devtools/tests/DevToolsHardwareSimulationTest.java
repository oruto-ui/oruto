package org.glavo.oruto.devtools.tests;

import java.time.Duration;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.WindowHeightSizeClass;
import org.glavo.oruto.core.environment.WindowSizeClass;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.InputModality;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.devtools.DevToolsSession;
import org.glavo.oruto.devtools.HardwareSimulationPreset;
import org.glavo.oruto.devtools.ui.DevToolsDrawerWidget;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.surface.SurfaceRotation;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.SliderWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link HardwareSimulationPreset}, constrained viewport simulation, cleanup on close,
/// and non-focus-stealing virtual rotary injection in {@link DevToolsSession}.
@NotNullByDefault
final class DevToolsHardwareSimulationTest {
    /// Recursively finds the first {@link ActionButtonWidget} matching {@code label}.
    private static @Nullable ActionButtonWidget findButton(Widget root, String label) {
        if (root instanceof ActionButtonWidget button && label.equals(button.label())) {
            return button;
        }
        for (var child : root.children()) {
            @Nullable var found = findButton(child, label);
            if (found != null) return found;
        }
        return null;
    }

    /// Recursively finds the mounted {@link DevToolsDrawerWidget}.
    private static @Nullable DevToolsDrawerWidget findDrawer(Widget root) {
        if (root instanceof DevToolsDrawerWidget drawer) return drawer;
        for (var child : root.children()) {
            @Nullable var found = findDrawer(child);
            if (found != null) return found;
        }
        return null;
    }

    /// Verifies built-in presets constrain viewport geometry, propagate environment keys, and keep drawer isolated.
    @Test
    void builtInPresetsApplyViewportAndEnvironmentOverrides() {
        var app = ActionButtonWidget.of("App");
        var hostEnv = Environment.empty()
                .with(Environment.DISPLAY_MEDIUM, DisplayMedium.STANDARD)
                .with(Environment.INPUT_MODALITY, InputModality.MOUSE_KEYBOARD)
                .with(Environment.REDUCED_MOTION, false)
                .with(Environment.HIGH_CONTRAST, false)
                .with(Environment.RENDER_SCALE, 2f);

        try (var test = HeadlessTestPlatform.create(new Size(1200f, 800f), 1f, Color.WHITE);
             var session = DevToolsSession.attach(test.runtime(), (_, _, _, _, _) -> true, () -> app)) {
            test.mount(session.rootWidget(), hostEnv);
            test.commit();

            // Embedded 320x240 rotary preset.
            session.applyHardwarePreset(HardwareSimulationPreset.EMBEDDED_320X240_ROTARY);
            test.commit();
            Rect rect = session.simulatedViewportRect();
            assertNotNull(rect);
            assertEquals(320f, rect.width(), 0.01f);
            assertEquals(240f, rect.height(), 0.01f);
            assertFalse(session.isSimulatedViewportClipped());
            assertEquals(320f, session.appRoot().layoutGeometry().logicalBounds().width(), 0.01f);
            assertEquals(240f, session.appRoot().layoutGeometry().logicalBounds().height(), 0.01f);
            assertEquals(WindowSizeClass.COMPACT, session.appRoot().environment().get(Environment.WINDOW_SIZE_CLASS));
            assertEquals(WindowHeightSizeClass.COMPACT, session.appRoot().environment().get(Environment.WINDOW_HEIGHT_SIZE_CLASS));
            assertEquals(InputModality.GAMEPAD, session.appRoot().environment().get(Environment.INPUT_MODALITY));
            assertEquals(1f, session.appRoot().environment().get(Environment.RENDER_SCALE), 0.001f);

            // E-paper 400x300 preset disables animations and caret blinking inside app only.
            session.applyHardwarePreset(HardwareSimulationPreset.E_PAPER_400X300);
            test.commit();
            assertEquals(400f, session.simulatedViewportRect().width(), 0.01f);
            assertEquals(300f, session.simulatedViewportRect().height(), 0.01f);
            assertEquals(DisplayMedium.E_PAPER, session.appRoot().environment().get(Environment.DISPLAY_MEDIUM));
            assertTrue(session.appRoot().environment().get(Environment.HIGH_CONTRAST));
            assertTrue(session.appRoot().environment().get(Environment.REDUCED_MOTION));
            assertFalse(session.appRoot().environment().effectiveAnimationsEnabled());
            assertEquals(Duration.ZERO, session.appRoot().environment().effectiveCaretBlinkInterval());
            DevToolsDrawerWidget drawer = findDrawer(session.rootWidget());
            assertNotNull(drawer);
            assertEquals(DisplayMedium.STANDARD, drawer.environment().get(Environment.DISPLAY_MEDIUM));
            assertFalse(drawer.environment().get(Environment.HIGH_CONTRAST));

            // Portrait 90-degree touch preset swaps 480x320 to 320x480.
            session.applyHardwarePreset(HardwareSimulationPreset.PORTRAIT_90_TOUCH);
            test.commit();
            assertEquals(320f, session.simulatedViewportRect().width(), 0.01f);
            assertEquals(480f, session.simulatedViewportRect().height(), 0.01f);
            assertEquals(new Rect(0f, 12f, 0f, 12f), session.appRoot().environment().get(Environment.SAFE_INSETS));
            assertEquals(InputModality.TOUCH, session.appRoot().environment().get(Environment.INPUT_MODALITY));
        }

        // Smaller host window clamps simulated slot bounds while preserving preset size class.
        var smallApp = ActionButtonWidget.of("SmallHost");
        try (var test = HeadlessTestPlatform.create(new Size(1000f, 600f), 1f, Color.WHITE);
             var session = DevToolsSession.attach(test.runtime(), (_, _, _, _, _) -> true, () -> smallApp)) {
            test.mount(session.rootWidget(), hostEnv);
            session.applyHardwarePreset(HardwareSimulationPreset.HANDHELD_720P_GAMEPAD);
            test.commit();
            Rect clamped = session.simulatedViewportRect();
            assertNotNull(clamped);
            assertTrue(session.isSimulatedViewportClipped());
            assertTrue(clamped.width() < 1280f && clamped.width() > 0f);
            assertTrue(clamped.height() <= 600f && clamped.height() > 0f);
            assertTrue(clamped.x() >= 0f && clamped.y() >= 0f);
            assertEquals(WindowSizeClass.LARGE, session.appRoot().environment().get(Environment.WINDOW_SIZE_CLASS));
        }
    }

    /// Verifies granular overrides update without remounting and setOpen(false) restores defaults cleanly.
    @Test
    void granularOverridesPreserveMountAndCloseRestoresDefaults() {
        var app = ActionButtonWidget.of("Live");
        var hostEnv = Environment.empty()
                .with(Environment.DISPLAY_MEDIUM, DisplayMedium.STANDARD)
                .with(Environment.INPUT_MODALITY, InputModality.MOUSE_KEYBOARD)
                .with(Environment.WINDOW_SIZE_CLASS, WindowSizeClass.forWidth(1200f));

        try (var test = HeadlessTestPlatform.create(new Size(1200f, 800f), 1f, Color.WHITE);
             var session = DevToolsSession.attach(test.runtime(), (_, _, _, _, _) -> true, () -> app)) {
            test.mount(session.rootWidget(), hostEnv);
            session.setOpen(true);
            test.commit();
            MountId initialMount = app.mountId();

            session.setViewportOverride(new Size(500f, 300f));
            session.setRotationOverride(SurfaceRotation.DEGREES_90);
            session.setDisplayMediumOverride(DisplayMedium.OLED);
            test.commit();

            assertEquals(initialMount, app.mountId());
            assertEquals(300f, session.simulatedViewportRect().width(), 0.01f);
            assertEquals(500f, session.simulatedViewportRect().height(), 0.01f);
            assertEquals(DisplayMedium.OLED, app.environment().get(Environment.DISPLAY_MEDIUM));
            assertEquals(SurfaceRotation.DEGREES_90, session.state().simulatedRotation().peek());

            session.setOpen(false);
            test.commit();
            assertNull(session.simulatedViewportRect());
            assertEquals(1200f, app.layoutGeometry().logicalBounds().width(), 0.01f);
            assertEquals(800f, app.layoutGeometry().logicalBounds().height(), 0.01f);
            assertEquals(DisplayMedium.STANDARD, app.environment().get(Environment.DISPLAY_MEDIUM));
            assertEquals(WindowSizeClass.forWidth(1200f), app.environment().get(Environment.WINDOW_SIZE_CLASS));
            assertEquals(0, test.runtime().activeTickers());
        }
    }

    /// Verifies virtual rotary confirm/step/cancel drive FocusEditable controls and drawer clicks never steal focus.
    @Test
    void virtualRotaryControlsDriveSliderWithoutStealingFocus() {
        var slider = SliderWidget.of(0d, 10d, 1d, 3d);
        var nextButton = ActionButtonWidget.of("Next");
        var app = ColumnWidget.create().gap(8f).children(slider, nextButton);

        try (var test = HeadlessTestPlatform.create(new Size(1100f, 700f), 1f, Color.WHITE);
             var session = DevToolsSession.attach(test.runtime(), (_, _, _, _, _) -> true, () -> app)) {
            test.mount(session.rootWidget());
            session.setOpen(true);
            session.setActiveTab(3);
            test.commit();

            var fm = test.runtime().focusManager();
            assertTrue(fm.requestFocus(new FocusTarget(slider), FocusOrigin.ENCODER));
            assertEquals(slider, fm.currentFocus().widget());

            // Confirm enters slider edit mode; +2 advances value from 3 -> 5.
            assertTrue(session.injectRotaryConfirm());
            assertTrue(session.injectRotaryStep(2));
            assertEquals(5d, slider.value(), 0.001d);

            // Clicking the virtual "↻ +1" drawer button must NOT steal focus from slider and must increment it to 6.
            ActionButtonWidget stepBtn = findButton(session.rootWidget(), "↻ +1");
            assertNotNull(stepBtn);
            assertFalse(stepBtn.isFocusable());
            var entry = test.runtime().lastHitTestSnapshot().entry(stepBtn, null);
            assertNotNull(entry);
            float cx = entry.worldBounds().x() + entry.worldBounds().width() * 0.5f;
            float cy = entry.worldBounds().y() + entry.worldBounds().height() * 0.5f;
            test.runtime().inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    cx, cy, 10_000_000L, test.runtime().surfaceGeneration(), test.runtime().commitVersion()));
            test.runtime().inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.UP,
                    cx, cy, 20_000_000L, test.runtime().surfaceGeneration(), test.runtime().commitVersion()));
            assertEquals(slider, fm.currentFocus().widget(), "Drawer rotary button must not steal app focus");
            assertEquals(6d, slider.value(), 0.001d);

            // Cancel exits edit mode; +1 moves focus to nextButton.
            assertTrue(session.injectRotaryCancel());
            assertTrue(session.injectRotaryStep(1));
            assertEquals(nextButton, fm.currentFocus().widget());
        }
    }

    /// Validates builder invariants and rotation helpers on HardwareSimulationPreset.
    @Test
    void validatesCustomPresetInvariants() {
        assertThrows(IllegalArgumentException.class,
                () -> HardwareSimulationPreset.builder(" ", "Label").build());
        assertThrows(IllegalArgumentException.class,
                () -> HardwareSimulationPreset.builder("id", "").build());
        assertThrows(IllegalArgumentException.class,
                () -> HardwareSimulationPreset.builder("id", "Bad").viewportSize(new Size(0f, 100f)).build());
        assertThrows(IllegalArgumentException.class,
                () -> HardwareSimulationPreset.builder("id", "Bad").renderScale(0f).build());
        assertThrows(IllegalArgumentException.class,
                () -> HardwareSimulationPreset.builder("id", "Bad").simulatedDelayMillis(-1).build());
        assertThrows(IllegalArgumentException.class,
                () -> HardwareSimulationPreset.builder("id", "Bad").simulatedDelayMillis(151).build());

        var rotated = HardwareSimulationPreset.EMBEDDED_320X240_ROTARY.withRotation(SurfaceRotation.DEGREES_270);
        assertEquals(new Size(240f, 320f), rotated.effectiveLogicalViewport());
        assertEquals(7, HardwareSimulationPreset.BUILT_IN.size());
        assertEquals(org.glavo.oruto.spi.surface.SoftwarePixelLayout.I1,
                HardwareSimulationPreset.OLED_128X64_I1.pixelLayoutHint());
        assertEquals(org.glavo.oruto.spi.surface.SoftwarePixelLayout.I4,
                HardwareSimulationPreset.E_PAPER_400X300_I4.pixelLayoutHint());
    }
}
