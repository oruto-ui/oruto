package org.glavo.oruto.theme.material3.tests;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies Material 3 Classic and Expressive control heights for `XS/S/M/L/XL` with zero regression for `S..XL`.
@NotNullByDefault
final class ControlSizeXSRegressionTest {
    /// Measures a Material 3 action button at the requested size under the supplied theme.
    private static float measureHeight(org.glavo.oruto.theme.Theme theme, ControlSize size) {
        var button = ActionButtonWidget.of("Go").size(size);
        try (var h = HeadlessTestPlatform.create(new Size(320f, 160f), 1f, Color.WHITE)) {
            h.mount(org.glavo.oruto.core.widgets.ColumnWidget.create()
                    .crossAxisAlignment(org.glavo.oruto.core.widgets.CrossAxisAlignment.START)
                    .children(button), theme.environment());
            return Objects.requireNonNull(button.layoutGeometry()).logicalBounds().height();
        }
    }

    /// Ensures Classic Material 3 preserves exact `S=36, M=40, L=44, XL=48` heights and adds `XS=32`.
    @Test
    void classicMaterial3Heights() {
        var classic = Material3Theme.light();
        assertEquals(32f, measureHeight(classic, ControlSize.XS), 0.1f);
        assertEquals(36f, measureHeight(classic, ControlSize.S), 0.1f);
        assertEquals(40f, measureHeight(classic, ControlSize.M), 0.1f);
        assertEquals(44f, measureHeight(classic, ControlSize.L), 0.1f);
        assertEquals(48f, measureHeight(classic, ControlSize.XL), 0.1f);

        var compact = Material3Theme.builder()
                .density(Density.COMPACT)
                .motion(Material3MotionScheme.STANDARD)
                .build();
        assertEquals(24f, measureHeight(compact, ControlSize.XS), 0.1f);
        assertEquals(28f, measureHeight(compact, ControlSize.S), 0.1f);
        assertEquals(32f, measureHeight(compact, ControlSize.M), 0.1f);
        assertEquals(36f, measureHeight(compact, ControlSize.L), 0.1f);
        assertEquals(40f, measureHeight(compact, ControlSize.XL), 0.1f);
    }

    /// Ensures Expressive Material 3 maps `XS/S/M/L/XL` to `32 / 36 / 40 / 56 / 96` at comfortable density.
    @Test
    void expressiveMaterial3Heights() {
        var expressive = Material3Theme.builder()
                .variant(Material3SchemeVariant.EXPRESSIVE)
                .motion(Material3MotionScheme.EXPRESSIVE)
                .density(Density.COMFORTABLE)
                .build();
        assertEquals(32f, measureHeight(expressive, ControlSize.XS), 0.1f);
        assertEquals(36f, measureHeight(expressive, ControlSize.S), 0.1f);
        assertEquals(40f, measureHeight(expressive, ControlSize.M), 0.1f);
        assertEquals(56f, measureHeight(expressive, ControlSize.L), 0.1f);
        assertEquals(96f, measureHeight(expressive, ControlSize.XL), 0.1f);
    }
}
