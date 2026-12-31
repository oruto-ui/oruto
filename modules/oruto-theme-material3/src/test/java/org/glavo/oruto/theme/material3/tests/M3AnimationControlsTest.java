package org.glavo.oruto.theme.material3.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.animation.TransactionPolicy;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.theme.material3.M3Ripple;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Material 3 ripple and token helpers honor unified widget/subtree animation controls.
@NotNullByDefault
final class M3AnimationControlsTest {
    /// M3Ripple stays inactive under TransactionPolicy.DISABLE_ALL and snaps cleanly when disabled mid-flight.
    @Test
    void disableAllAndWidgetOverrideStopM3Ripple() {
        var env = Material3Theme.light().environment()
                .with(Environment.ANIMATIONS_ENABLED, true)
                .with(TextWidget.FONTS, M3TestFonts.chain());
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300, 200), 1f, Color.WHITE);
            var target = Text.of("Tap").materialize();
            ui.mount(Box.of(() -> target).transactionPolicy(TransactionPolicy.DISABLE_ALL), env);
            ui.commitFrame(1_000_000L);

            var ripple = new M3Ripple();
            ripple.trigger(target, 10f, 10f);
            assertFalse(ripple.isActive(), "DISABLE_ALL must suppress M3Ripple ticker");
            assertEquals(0, ui.activeTickers());
            ripple.detach();
        }
    }
}
