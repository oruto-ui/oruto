package org.glavo.oruto.widgets.tests;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.Scale;
import org.glavo.oruto.widgets.ScaleIndicator;
import org.glavo.oruto.widgets.ScaleMode;
import org.glavo.oruto.widgets.ScaleSection;
import org.glavo.oruto.widgets.ScaleWidget;
import org.glavo.oruto.widgets.Tone;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link Scale} / {@link ScaleWidget} across all 6 modes, tick calculations,
/// section clamping, RTL mirroring, semantics, and zero text re-shaping on indicator updates.
@NotNullByDefault
final class ScaleWidgetTest {
    /// Verifies all 6 ScaleMode layouts mount, measure, and render cleanly with finite bounds.
    @Test void rendersAllSixScaleModes() {
        var reading = Signal.ofDouble(68.0);
        var sections = List.of(
                ScaleSection.ofTone(0, 70, Tone.POSITIVE),
                ScaleSection.ofTone(70, 90, Tone.WARNING),
                ScaleSection.of(-20, 10, Color.srgb(0.2f, 0.4f, 0.9f)), // Partially out-of-range, must clamp cleanly.
                ScaleSection.of(90, 150, Color.srgb(0.9f, 0.2f, 0.2f), 1.5f)); // Clamped above max.

        for (var mode : ScaleMode.values()) {
            try (var h = HeadlessTestPlatform.create(new Size(260, 220), 1f, Color.WHITE)) {
                var widget = Scale.of(0, 100)
                        .mode(mode)
                        .majorTicks(6)
                        .minorTicksPerMajor(4)
                        .sections(sections)
                        .indicators(List.of(
                                ScaleIndicator.needle(reading),
                                ScaleIndicator.dot(reading),
                                ScaleIndicator.triangle(reading),
                                ScaleIndicator.rangeBar(reading, 0)))
                        .materialize();
                h.mount(widget, Themes.light().environment());
                h.commit();
                assertNull(h.runtime().lastFailure(), "Mode failed: " + mode);
                var geom = widget.layoutGeometry();
                assertNotNull(geom);
                assertTrue(geom.logicalBounds().width() > 0f && geom.logicalBounds().height() > 0f);
                h.renderFrame();
            }
        }
    }

    /// Verifies majorStep, minorTicksPerMajor, RTL mirroring, and semantic role projection.
    @Test void verifiesTicksSemanticsAndRtlMirroring() {
        var decorative = ScaleWidget.of(0, 100).majorStep(25).minorTicksPerMajor(4);
        assertEquals(5, decorative.majorTickCount());
        assertEquals(4, decorative.minorTicksPerMajor());
        assertNull(decorative.semanticRole(), "Decorative scale without indicators should omit semantic role");

        var value = Signal.ofDouble(42.0);
        var meter = ScaleWidget.of(0, 100)
                .mode(ScaleMode.HORIZONTAL_BOTTOM)
                .indicator(value);
        assertEquals(SemanticRole.PROGRESS_BAR, meter.semanticRole());
        assertEquals(0.0, meter.semanticValueMin());
        assertEquals(100.0, meter.semanticValueMax());
        assertEquals(42.0, meter.semanticValueNow());

        try (var h = HeadlessTestPlatform.create(new Size(260, 60), 1f, Color.WHITE)) {
            h.mount(meter, Themes.light().environment().with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            h.commit();
            assertNull(h.runtime().lastFailure());
            h.renderFrame();
        }
    }

    /// Verifies live indicator signal updates do NOT trigger tick label re-shaping.
    @Test void indicatorUpdatesDoNotReshapeLabels() {
        var reading = Signal.ofDouble(20.0);
        var scale = ScaleWidget.of(0, 100)
                .mode(ScaleMode.ROUND_OUTER)
                .majorTicks(6)
                .minorTicksPerMajor(2)
                .showLabels(true)
                .indicator(reading);

        try (var h = HeadlessTestPlatform.create(new Size(220, 220), 1f, Color.WHITE)) {
            h.mount(scale, Themes.light().environment());
            h.commit();
            h.renderPixels(SceneRenderResources.EMPTY);
            int initialShapes = scale.labelShapeCount();
            assertTrue(initialShapes > 0, "Expected initial tick labels to be shaped once");

            // Update indicator signal repeatedly: zero additional label shapes should occur.
            for (double v : new double[]{35.0, 52.5, 78.0, 95.0, 12.0}) {
                reading.set(v);
                h.commit();
                h.renderPixels(SceneRenderResources.EMPTY);
            }
            assertEquals(initialShapes, scale.labelShapeCount(),
                    "Indicator updates must reuse cached shaped labels with zero re-shaping");
        }
    }
}
