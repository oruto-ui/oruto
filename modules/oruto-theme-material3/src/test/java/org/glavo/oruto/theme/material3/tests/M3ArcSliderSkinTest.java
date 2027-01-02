package org.glavo.oruto.theme.material3.tests;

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
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.ArcSliderWidget;
import org.glavo.oruto.widgets.ScaleSection;
import org.glavo.oruto.widgets.Tone;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies Material 3 skin registration, gapped arc rendering, knob rendering, and zero idle tickers.
@NotNullByDefault
final class M3ArcSliderSkinTest {
    /// Ensures Material3Theme.skins() resolves a dedicated M3ArcSliderSkin.
    @Test void dedicatedM3SkinIsRegistered() {
        ControlSkin<ArcSliderWidget> fallback = new ControlSkin<>() {
            @Override public LayoutMetrics measure(ArcSliderWidget c, LayoutContext cx, BoxConstraints limits) {
                return LayoutMetrics.of(0f, 0f);
            }
            @Override public void paint(ArcSliderWidget c, Canvas canvas, Rect box, float scale) {}
        };
        assertNotSame(fallback, Material3Theme.skins().create(ArcSliderWidget.of(0, 100, 50), fallback));
    }

    /// Renders both ring slider and rotary knob across light, dark, expressive, and reduced motion themes.
    @Test void rendersAcrossAppearancesWithZeroIdleTickers() {
        var themes = List.of(
                Material3Theme.light(),
                Material3Theme.dark(),
                Material3Theme.of(ThemeAppearance.LIGHT, Color.argb8(0xFF006A6A),
                        Material3SchemeVariant.EXPRESSIVE, 0.0, Material3MotionScheme.REDUCED, Density.COMFORTABLE));
        for (var theme : themes) {
            try (var h = HeadlessTestPlatform.create(new Size(160, 160), 1f, theme.palette().canvas())) {
                var ring = ArcSliderWidget.of(0, 100, 62)
                        .sections(List.of(ScaleSection.ofTone(0, 70, Tone.POSITIVE), ScaleSection.ofTone(70, 100, Tone.NEGATIVE)))
                        .showValueLabel(true);
                h.mount(ring, theme.environment().with(Environment.REDUCED_MOTION, true));
                h.commit();
                assertNull(h.runtime().lastFailure());
                assertEquals(0, h.runtime().activeTickers());
                h.renderFrame();

                var knob = ArcSliderWidget.knob(-12, 12, 3).centered(true);
                h.mount(knob, theme.environment().with(Environment.REDUCED_MOTION, true));
                h.commit();
                assertNull(h.runtime().lastFailure());
                assertEquals(0, h.runtime().activeTickers());
                h.renderFrame();
            }
        }
    }
}
