package org.glavo.oruto.widgets.tests;

import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.theme.PlatformEtiquette;
import org.glavo.oruto.widgets.PopoverPlacement;
import org.glavo.oruto.widgets.TeachingTip;
import org.glavo.oruto.widgets.TeachingTipController;
import org.glavo.oruto.widgets.TeachingTipWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link TeachingTipWidget} edge flipping, light-dismiss modes, and platform action ordering.
@NotNullByDefault
final class TeachingTipTest {
    /// Visibility follows the controller before mount and across post-commit changes until detachment.
    @Test void tracksMountedController() {
        var controller = new TeachingTipController();
        controller.open();
        var tip = (TeachingTipWidget) TeachingTip.of(controller, "Help", "Details").materialize();
        assertTrue(tip.isOpen());
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(400, 300), 1f, Color.WHITE);
            ui.mount(tip, Environment.empty().with(TextWidget.FONTS, TestFonts.chain()));
            ui.commitFrame(0);
            assertTrue(controller.isAttached());
            controller.close();
            ui.commitFrame(1);
            assertFalse(tip.isOpen());
            controller.toggle();
            ui.commitFrame(2);
            assertTrue(tip.isOpen());
        }
        assertFalse(controller.isAttached());
        controller.close();
        assertTrue(tip.isOpen());
    }

    /// Bottom-edge target flips to TOP placement; lightDismiss=false keeps tip open on outside press.
    @Test void flipsPlacementAndRespectsLightDismiss() {
        var anchor = BoxWidget.create().fixedSize(80f, 30f);
        var tip = new TeachingTipWidget()
                .title("New shortcut")
                .subtitle("Press Ctrl+K to jump anywhere.")
                .target(anchor)
                .preferredPlacement(PopoverPlacement.BOTTOM_START)
                .actionButton("Got it", () -> {})
                .closeButton("Dismiss")
                .lightDismiss(false);
        var root = FlexWidget.create(FlexDirection.BLOCK).children(
                BoxWidget.create().fixedSize(100f, 260f),
                anchor,
                tip);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(400f, 300f), 1f, Color.WHITE);
            ui.mount(new EnvironmentProvider(
                    Environment.empty()
                            .with(PlatformEtiquette.KEY, PlatformEtiquette.WINDOWS_LINUX)
                            .with(TextWidget.FONTS, TestFonts.chain()),
                    root));
            ui.commitFrame(0L);

            tip.open();
            ui.commitFrame(16_000_000L);
            assertTrue(tip.isOpen());
            assertEquals(PopoverPlacement.TOP_START, tip.resolvedPlacement());
            // Windows/Linux places PRIMARY before CANCEL.
            assertEquals(ActionRole.PRIMARY, tip.orderedButtons().getFirst().role());

            tip.onOutsidePress();
            assertTrue(tip.isOpen(), "lightDismiss=false must keep tip open");

            tip.lightDismiss(true);
            tip.onOutsidePress();
            assertFalse(tip.isOpen(), "lightDismiss=true must close tip");
        }
    }

    /// macOS etiquette orders CANCEL before PRIMARY on TeachingTip buttons.
    @Test void macOsOrdersCancelFirst() {
        var clicks = new AtomicInteger();
        var tip = new TeachingTipWidget()
                .title("Tip")
                .actionButton("Try it", clicks::incrementAndGet)
                .closeButton("Later");

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(400f, 300f), 1f, Color.WHITE);
            ui.mount(new EnvironmentProvider(
                    Environment.empty()
                            .with(PlatformEtiquette.KEY, PlatformEtiquette.MACOS)
                            .with(TextWidget.FONTS, TestFonts.chain()),
                    tip));
            ui.commitFrame(0L);
            tip.open();
            ui.commitFrame(16_000_000L);
            assertEquals(ActionRole.CANCEL, tip.orderedButtons().getFirst().role());
            assertEquals(ActionRole.PRIMARY, tip.orderedButtons().getLast().role());
        }
    }

    /// Opening and closing TeachingTip exposes DIALOG semantics and restores prior focus.
    @Test void focusRestoresOnCloseAndExposesDialogSemantics() {
        var trigger = org.glavo.oruto.core.control.Button.of("Trigger", () -> {});
        var tip = new TeachingTipWidget().title("Onboarding").closeButton("Got it");
        var root = org.glavo.oruto.core.widgets.StackWidget.create().children(trigger, tip);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(400f, 300f), 1f, Color.WHITE);
            ui.mount(new EnvironmentProvider(
                    Environment.empty().with(TextWidget.FONTS, TestFonts.chain()),
                    root));
            ui.commitFrame(0L);
            ui.focusManager().requestFocus(new org.glavo.oruto.core.focus.FocusTarget(trigger),
                    org.glavo.oruto.core.focus.FocusOrigin.KEYBOARD);
            tip.open();
            ui.commitFrame(16_000_000L);
            assertEquals(org.glavo.oruto.core.semantics.SemanticRole.DIALOG, tip.semanticRole());
            assertEquals("Onboarding", tip.semanticName());
            tip.close();
            ui.commitFrame(32_000_000L);
            assertSame(trigger, ui.focusManager().currentFocus().widget());
        }
    }
}
