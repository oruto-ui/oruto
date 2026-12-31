package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.focus.FocusedValues;
import org.glavo.oruto.core.focus.GamepadHint;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualControllerCapability;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.InputModality;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.spi.controller.ConfirmButtonPolicy;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.controller.GamepadButton;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceKind;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.ControllerGlyphWidget;
import org.glavo.oruto.widgets.GamepadPromptBarWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies {@link ControllerGlyphWidget} policy reactivity and {@link GamepadPromptBarWidget} auto-collapse behavior.
@NotNullByDefault
final class ControllerGlyphAndPromptBarTest {
    /// Creates a descriptor for the requested glyph family.
    private static ControllerInfo pad(long id, ControllerGlyphStyle style) {
        return new ControllerInfo(id, "Pad " + id, 0x045e, 0x028e, "pad-" + id,
                ControllerKind.GAMEPAD, style, true, false, false, -1, false, "test");
    }

    /// Creates a tracker registering a placeholder font key for themed controls.
    private static ResourceLifecycleTracker newTracker() {
        var tracker = new ResourceLifecycleTracker();
        tracker.registerBorrowed(new ResourceKey(ResourceKind.FONT, 1L), () -> {});
        return tracker;
    }

    /// AUTO_BY_GLYPH resolves Nintendo east A, Xbox south A, PlayStation south cross, and reacts to policy switches.
    @Test void controllerGlyphReactsToGlyphStyleAndConfirmPolicy() {
        long[] time = {1_000_000L};
        try (var host = new VirtualOutputHost(() -> time[0], 1);
             var session = new WindowHostSession(host,
                     host.createWindow(new WindowDescriptor("Glyphs", new Size(400, 200), false, false)),
                     new UIRuntime(), new CPUSurfacePresenter()::present,
                     newTracker(), RenderThreadingMode.INLINE)) {
            var pads = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            var confirm = ControllerGlyphWidget.of(UINavigationAction.CONFIRM);
            var cancel = ControllerGlyphWidget.of(UINavigationAction.CANCEL);
            session.mount(ColumnWidget.create().children(confirm, cancel),
                    Environment.empty().with(Environment.CONFIRM_BUTTON_POLICY, ConfirmButtonPolicy.AUTO_BY_GLYPH));

            pads.connect(pad(1L, ControllerGlyphStyle.NINTENDO));
            pads.pressButton(1L, GamepadButton.EAST);
            pads.releaseButton(1L, GamepadButton.EAST);
            session.commit();
            assertEquals(GamepadButton.EAST, confirm.resolvedButton());
            assertEquals("A", confirm.resolvedLabel());
            assertEquals(GamepadButton.SOUTH, cancel.resolvedButton());
            assertEquals("B", cancel.resolvedLabel());

            // Switching to SOUTH_CONFIRM swaps resolved buttons dynamically without remounting.
            session.setConfirmButtonPolicy(ConfirmButtonPolicy.SOUTH_CONFIRM);
            session.commit();
            assertEquals(GamepadButton.SOUTH, confirm.resolvedButton());
            assertEquals("B", confirm.resolvedLabel());
            assertEquals(GamepadButton.EAST, cancel.resolvedButton());
            assertEquals("A", cancel.resolvedLabel());

            // Restore AUTO_BY_GLYPH and connect Xbox and PlayStation controllers.
            session.setConfirmButtonPolicy(ConfirmButtonPolicy.AUTO_BY_GLYPH);
            pads.connect(pad(2L, ControllerGlyphStyle.XBOX));
            pads.pressButton(2L, GamepadButton.SOUTH);
            pads.releaseButton(2L, GamepadButton.SOUTH);
            session.commit();
            assertEquals(GamepadButton.SOUTH, confirm.resolvedButton());
            assertEquals("A", confirm.resolvedLabel());
            assertEquals(GamepadButton.EAST, cancel.resolvedButton());
            assertEquals("B", cancel.resolvedLabel());

            pads.connect(pad(3L, ControllerGlyphStyle.PLAYSTATION));
            pads.pressButton(3L, GamepadButton.SOUTH);
            pads.releaseButton(3L, GamepadButton.SOUTH);
            session.commit();
            assertEquals(GamepadButton.SOUTH, confirm.resolvedButton());
            assertEquals("\u00d7", confirm.resolvedLabel());
            assertEquals(GamepadButton.EAST, cancel.resolvedButton());
            assertEquals("\u25cb", cancel.resolvedLabel());
        }
    }

    /// Automatic prompt bar collapses to 0x0 outside gamepad modality and expands with merged hints in gamepad mode.
    @Test void promptBarCollapsesOutsideGamepadAndShowsMergedHints() {
        long[] time = {1_000_000L};
        try (var host = new VirtualOutputHost(() -> time[0], 1);
             var session = new WindowHostSession(host,
                     host.createWindow(new WindowDescriptor("PromptBar", new Size(640, 240), false, false)),
                     new UIRuntime(), new CPUSurfacePresenter()::present,
                     newTracker(), RenderThreadingMode.INLINE)) {
            var pads = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            var button = ActionButtonWidget.of("Save");
            var bar = GamepadPromptBarWidget.automatic();
            var root = ColumnWidget.create().gap(8f).children(button, bar);
            root.focusedValue(FocusedValues.GAMEPAD_HINTS, List.of(
                    GamepadHint.of(UINavigationAction.PAGE_PREV, "Prev Page"),
                    GamepadHint.of(UINavigationAction.PAGE_NEXT, "Next Page")));
            session.mount(root, Environment.empty()
                    .with(org.glavo.oruto.core.widgets.TextWidget.FONTS, TestFonts.chain()));

            session.runtime().focusManager().requestFocus(new FocusTarget(button), FocusOrigin.KEYBOARD);
            session.commit();
            assertEquals(InputModality.MOUSE_KEYBOARD, session.inputModality());
            assertNotNull(bar.layoutGeometry());
            assertEquals(0f, bar.layoutGeometry().logicalBounds().width());
            assertEquals(0f, bar.layoutGeometry().logicalBounds().height());
            assertTrue(bar.activeChildren().isEmpty());
            assertEquals(0, session.runtime().activeTickers());

            // Switching to gamepad modality reveals the merged hints bar with non-zero dimensions.
            pads.connect(pad(1L, ControllerGlyphStyle.XBOX));
            pads.pressButton(1L, GamepadButton.DPAD_DOWN);
            pads.releaseButton(1L, GamepadButton.DPAD_DOWN);
            session.commit();
            assertEquals(InputModality.GAMEPAD, session.inputModality());
            assertNotNull(bar.layoutGeometry());
            assertTrue(bar.layoutGeometry().logicalBounds().width() > 0f);
            assertTrue(bar.layoutGeometry().logicalBounds().height() > 0f);
            assertFalse(bar.activeChildren().isEmpty());
            assertEquals(List.of(
                    GamepadHint.of(UINavigationAction.CONFIRM, "Activate"),
                    GamepadHint.of(UINavigationAction.PAGE_PREV, "Prev Page"),
                    GamepadHint.of(UINavigationAction.PAGE_NEXT, "Next Page")), bar.currentHints());
            assertEquals(0, session.runtime().activeTickers());
        }
    }
}
