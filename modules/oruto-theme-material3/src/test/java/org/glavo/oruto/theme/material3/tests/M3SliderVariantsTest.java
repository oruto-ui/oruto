package org.glavo.oruto.theme.material3.tests;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.material3.M3SliderTrackSize;
import org.glavo.oruto.theme.material3.M3Styles;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.widgets.RangeSliderSkinLayout;
import org.glavo.oruto.widgets.SliderWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies centered slider fill geometry, 5-tier Expressive track thickness, and inset icon rendering.
@NotNullByDefault
final class M3SliderVariantsTest {
    /// Checks neutral `centered(true)`, `origin(double)`, and `size(ControlSize)` state and rendering.
    @Test
    void centeredSliderHandlesNegativeZeroAndPositiveValues() {
        var value = Signal.ofDouble(-25.0);
        var slider = SliderWidget.controlled(-50.0, 50.0, 1.0, value, value::set)
                .centered(true)
                .size(ControlSize.L);

        assertTrue(slider.isCentered());
        assertEquals(0.0, slider.origin(), 1e-6);
        assertEquals(ControlSize.L, slider.size());

        try (var h = HeadlessTestPlatform.create(new Size(320f, 100f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().width(280f).child(slider), Material3Theme.light().environment());
            assertNotNull(h.runtime().lastScene());

            value.set(0.0);
            h.commit();
            assertNotNull(h.runtime().lastScene());

            value.set(35.0);
            h.commit();
            assertNotNull(h.runtime().lastScene());
        }

        // Clamped custom origin.
        var clamped = SliderWidget.of(0.0, 100.0, 1.0, 20.0).origin(250.0);
        assertEquals(100.0, clamped.origin(), 1e-6);
        assertTrue(clamped.isCentered());
        var lowClamped = SliderWidget.of(0.0, 100.0, 1.0, 20.0).origin(-10.0);
        assertEquals(0.0, lowClamped.origin(), 1e-6);
        assertFalse(lowClamped.isCentered());
    }

    /// Checks default unset layout retains `44dp` block extent and all 5 track tiers scale accurately.
    @Test
    void fiveTierTrackThicknessMeasurements() {
        var defaultSlider = SliderWidget.of(0, 100, 1, 50);
        try (var h = HeadlessTestPlatform.create(new Size(320f, 160f), 1f, Color.WHITE)) {
            h.mount(org.glavo.oruto.core.widgets.ColumnWidget.create()
                    .crossAxisAlignment(org.glavo.oruto.core.widgets.CrossAxisAlignment.START)
                    .children(BoxWidget.create().width(240f).child(defaultSlider)), Material3Theme.light().environment());
            assertEquals(44f, Objects.requireNonNull(defaultSlider.layoutGeometry()).logicalBounds().height(), 0.1f);
        }

        float[] expectedHandles = {44f, 44f, 52f, 68f, 108f};
        M3SliderTrackSize[] tiers = M3SliderTrackSize.values();
        for (int i = 0; i < tiers.length; i++) {
            var s = SliderWidget.of(0, 100, 1, 50);
            s.use(M3Styles.sliderTrackSize(tiers[i]));
            try (var h = HeadlessTestPlatform.create(new Size(320f, 160f), 1f, Color.WHITE)) {
                h.mount(org.glavo.oruto.core.widgets.ColumnWidget.create()
                        .crossAxisAlignment(org.glavo.oruto.core.widgets.CrossAxisAlignment.START)
                        .children(BoxWidget.create().width(240f).child(s)), Material3Theme.light().environment());
                float actualH = Objects.requireNonNull(s.layoutGeometry()).logicalBounds().height();
                assertEquals(expectedHandles[i], actualH, 0.1f, "Tier " + tiers[i]);
            }
        }
    }

    /// Checks inset icon renders safely at both low (inactive-track ink) and high (active-track ink) progress.
    @Test
    void insetIconRendersAcrossLowAndHighProgress() {
        var value = Signal.ofDouble(5.0);
        var slider = SliderWidget.controlled(0, 100, 1, value, value::set);
        slider.use(M3Styles.sliderTrackSize(M3SliderTrackSize.M));
        slider.use(M3Styles.sliderInsetIcon(StandardIcon.SETTINGS));

        try (var h = HeadlessTestPlatform.create(new Size(320f, 100f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().width(260f).child(slider), Material3Theme.light().environment());
            assertNotNull(h.runtime().lastScene());

            value.set(85.0);
            h.commit();
            assertNotNull(h.runtime().lastScene());
        }
    }

    /// Checks `M3RangeSliderSkin` respects `M3SliderTrackSize` geometry overrides and inset icons.
    @Test
    void rangeSliderSupportsTrackSizeAndInsetIcon() {
        var range = RangeSlider.of(-50, 50, 1, -20, 25);
        range.use(M3Styles.sliderTrackSize(M3SliderTrackSize.L));
        range.use(M3Styles.sliderInsetIcon(StandardIcon.SETTINGS));
        try (var h = HeadlessTestPlatform.create(new Size(320f, 120f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().width(260f).height(80f).child(range), Material3Theme.light().environment());
            var layout = (RangeSliderSkinLayout) range.skin();
            var geom = layout.geometry(range, new Rect(0f, 0f, 260f, 80f));
            assertEquals(56f, geom.track().height(), 0.1f);
            assertEquals(68f, geom.lower().height(), 0.1f);
            assertNotNull(h.runtime().lastScene());
        }
    }
}
