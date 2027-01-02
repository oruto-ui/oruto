package org.glavo.oruto.theme.fluent2.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.fluent2.Fluent2Theme;
import org.glavo.oruto.widgets.WheelPickerWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies {@code Fluent2WheelPickerSkin} resolves from {@link Fluent2Theme#skins()} and renders cleanly.
@NotNullByDefault
final class Fluent2WheelPickerSkinTest {
    @Test
    void registersAndRendersAcrossLightDarkAndHighContrast() {
        var sample = WheelPickerWidget.of(List.of("08", "09", "10", "11", "12"), s -> s, 2);
        ControlSkin<WheelPickerWidget<String>> fallback = new ControlSkin<>() {
            @Override
            public LayoutMetrics measure(WheelPickerWidget<String> c, LayoutContext cx, BoxConstraints limits) {
                return LayoutMetrics.of(0f, 0f);
            }

            @Override
            public void paint(WheelPickerWidget<String> c, Canvas canvas, Rect box, float scale) {}
        };
        assertNotSame(fallback, Fluent2Theme.skins().create(sample, fallback));

        for (var theme : List.of(Fluent2Theme.light(), Fluent2Theme.dark(), Fluent2Theme.highContrast())) {
            try (var h = HeadlessTestPlatform.create(new Size(160, 220), 1f, Color.WHITE)) {
                var wheel = WheelPickerWidget.of(List.of("Mon", "Tue", "Wed", "Thu", "Fri"), s -> s, 2)
                        .wrapAround(true);
                h.mount(wheel, theme.environment().with(Environment.REDUCED_MOTION, true));
                h.commit();
                assertEquals(0, h.runtime().activeTickers());
                h.renderFrame();
            }
        }
    }
}
