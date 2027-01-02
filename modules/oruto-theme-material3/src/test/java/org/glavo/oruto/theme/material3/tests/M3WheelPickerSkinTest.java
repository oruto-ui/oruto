package org.glavo.oruto.theme.material3.tests;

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
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.widgets.WheelPickerWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies {@code M3WheelPickerSkin} resolves from {@link Material3Theme#skins()} and renders cleanly.
@NotNullByDefault
final class M3WheelPickerSkinTest {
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
        assertNotSame(fallback, Material3Theme.skins().create(sample, fallback));

        for (var theme : List.of(Material3Theme.light(), Material3Theme.dark(), Material3Theme.highContrast())) {
            try (var h = HeadlessTestPlatform.create(new Size(160, 220), 1f, Color.WHITE)) {
                var wheel = WheelPickerWidget.of(List.of("Jan", "Feb", "Mar", "Apr", "May"), s -> s, 2)
                        .wrapAround(true);
                h.mount(wheel, theme.environment().with(Environment.REDUCED_MOTION, true));
                h.commit();
                assertEquals(0, h.runtime().activeTickers());
                h.renderFrame();
            }
        }
    }
}
