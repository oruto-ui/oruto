package org.glavo.oruto.theme.fluent2.tests;

import java.util.List;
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
import org.glavo.oruto.widgets.ArcSliderWidget;
import org.glavo.oruto.widgets.ScaleSection;
import org.glavo.oruto.widgets.Tone;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies Fluent 2 skin registration, ring & knob rendering across appearances, and zero idle tickers.
@NotNullByDefault
final class Fluent2ArcSliderSkinTest {
    /// Ensures Fluent2Theme.skins() resolves a dedicated Fluent2ArcSliderSkin.
    @Test void dedicatedFluent2SkinIsRegistered() {
        ControlSkin<ArcSliderWidget> fallback = new ControlSkin<>() {
            @Override public LayoutMetrics measure(ArcSliderWidget c, LayoutContext cx, BoxConstraints limits) {
                return LayoutMetrics.of(0f, 0f);
            }
            @Override public void paint(ArcSliderWidget c, Canvas canvas, Rect box, float scale) {}
        };
        assertNotSame(fallback, Fluent2Theme.skins().create(ArcSliderWidget.of(0, 100, 50), fallback));
    }

    /// Renders both ring slider and rotary knob across light, dark, and high-contrast themes.
    @Test void rendersAcrossAppearancesWithZeroIdleTickers() {
        for (var theme : List.of(Fluent2Theme.light(), Fluent2Theme.dark(), Fluent2Theme.highContrast())) {
            try (var h = HeadlessTestPlatform.create(new Size(160, 160), 1f, theme.palette().canvas())) {
                var ring = ArcSliderWidget.of(0, 100, 58)
                        .sections(List.of(ScaleSection.ofTone(0, 80, Tone.POSITIVE), ScaleSection.ofTone(80, 100, Tone.WARNING)))
                        .showValueLabel(true);
                h.mount(ring, theme.environment().with(Environment.REDUCED_MOTION, true));
                h.commit();
                assertNull(h.runtime().lastFailure());
                assertEquals(0, h.runtime().activeTickers());
                h.renderFrame();

                var knob = ArcSliderWidget.knob(-100, 100, -25).centered(true);
                h.mount(knob, theme.environment().with(Environment.REDUCED_MOTION, true));
                h.commit();
                assertNull(h.runtime().lastFailure());
                assertEquals(0, h.runtime().activeTickers());
                h.renderFrame();
            }
        }
    }
}
