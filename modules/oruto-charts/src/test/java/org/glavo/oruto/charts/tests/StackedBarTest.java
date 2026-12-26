package org.glavo.oruto.charts.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.charts.*;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.AxisSpec;
import org.glavo.oruto.charts.scale.YAxisSlot;
import org.glavo.oruto.charts.trace.BarMode;
import org.glavo.oruto.charts.trace.BarTrace;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.widgets.theme.Themes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies stack accumulation through the public chart model and recorded geometry.
@NotNullByDefault
final class StackedBarTest {
    /// Distinctive bar fill independent of chart chrome.
    private static final Color INK = Color.srgb(1, 0, 1);

    /// Exercises growth, zero, negative one and saturated long keys on both axes.
    @Test void signedStacks() {
        var xs = new double[3000];
        xs[0] = 0;
        xs[1] = -0.0001;
        xs[2] = -1e15;
        xs[3] = 1e15;
        for (int i = 4; i < xs.length; i++) xs[i] = -i;
        var x = DoubleColumn.of(xs);
        for (var mode : BarMode.values()) verify(mode, x);
    }

    /// Each X has two positive and two negative contributions per axis.
    private static void verify(BarMode mode, DoubleColumn x) {
        var axis = AxisSpec.of("").autoscalePadding(0);
        var builder = CartesianPlotModel.builder().barMode(mode).legendPosition(LegendPosition.NONE)
                .xAxis(axis).yAxis(axis).secondaryYAxis(axis);
        int @Unmodifiable [] heights = {2, -3, 20, -40, 5, -7, 80, -60};
        for (int i = 0; i < heights.length; i++) {
            var ys = new double[x.size()];
            java.util.Arrays.fill(ys, heights[i]);
            builder.addTrace(BarTrace.of("Series " + i, x, DoubleColumn.of(ys)).color(INK).cornerRadius(0).barWidthFraction(1)
                    .yAxis(i % 4 < 2 ? YAxisSlot.PRIMARY : YAxisSlot.SECONDARY));
        }
        var model = builder.build();
        var ranges = model.computeAutoRanges(Set.of());
        boolean stack = mode == BarMode.STACK;
        assertEquals(new AxisRange(-1e15 - 0.5, 1e15 + 0.5), ranges.x());
        assertEquals(stack ? new AxisRange(-10, 7) : new AxisRange(-7, 5), ranges.y());
        assertEquals(stack ? new AxisRange(-100, 100) : new AxisRange(-60, 80), ranges.secondaryY());

        var sink = new Bars();
        ChartRenderer.renderDisplayList(model, new Size(800, 480), Themes.light(),
                TestFonts.chain(), Locale.ENGLISH, ChartViewState.DEFAULT).replayFlattened(sink);
        assertEquals(x.size() * heights.length, sink.bars.size());
        for (int i = 0; i < heights.length; i++) {
            var range = i % 4 < 2 ? ranges.y() : Objects.requireNonNull(ranges.secondaryY());
            double base = stack && i >= 4 ? heights[i - 4] : 0;
            float start = project(sink.plot, range, base);
            float end = project(sink.plot, range, base + heights[i]);
            // The tiny X step forces the minimum two-pixel slot.
            float offset = mode == BarMode.GROUP ? -1 + i * 3 : -1;
            for (int j = 0; j < x.size(); j++) {
                var bar = sink.bars.get(i * x.size() + j);
                double fraction = (x.get(j) - ranges.x().min()) / ranges.x().span();
                assertEquals((float) (sink.plot.x() + fraction * sink.plot.width()) + offset, bar.x());
                assertEquals(mode == BarMode.GROUP ? 1.5f : 2f, bar.width());
                assertEquals(Math.min(start, end), bar.y());
                assertEquals(Math.abs(start - end), bar.height());
            }
        }
    }

    /// Maps a reference endpoint to the recorded linear plot.
    private static float project(Rect plot, AxisRange range, double value) {
        return (float) (plot.maxY() - (value - range.min()) / range.span() * plot.height());
    }

    /// Captures bar rectangles while ignoring unrelated decoration and labels.
    @NotNullByDefault
    private static final class Bars implements DisplayListSink {
        /// Bar fills in series order.
        final List<Rect> bars = new ArrayList<>();
        /// Current rectangular plot clip.
        Rect plot = Rect.EMPTY;

        /// Captures the viewport used by the data layer.
        @Override public void pushRectClip(float x, float y, float w, float h) {
            if (bars.isEmpty()) plot = new Rect(x, y, w, h);
        }

        /// Filters out grid lines and axes.
        @Override public void fillRect(float x, float y, float w, float h, Brush brush) {
            if (brush instanceof SolidBrush solid && solid.color().equals(INK)) bars.add(new Rect(x, y, w, h));
        }

        /// Ignores label transforms.
        @Override public void pushTransform(float a, float b, float c, float d, float e, float f) {}
        /// Ignores transform restoration.
        @Override public void popTransform() {}
        /// Ignores rounded clips.
        @Override public void pushRoundedRectClip(float x, float y, float w, float h, float a, float b, float c, float d) {}
        /// Ignores path clips.
        @Override public void pushPathClip(Path path, FillRule rule) {}
        /// Keeps the plot for assertions after playback.
        @Override public void popClip() {}
        /// Ignores composition layers.
        @Override public void pushLayer(float alpha, BlendMode mode, boolean bounded, float x, float y,
                                        float w, float h, float blur) {}
        /// Ignores layer restoration.
        @Override public void popLayer() {}
        /// Ignores the chart background.
        @Override public void fillRoundedRect(float x, float y, float w, float h, float a, float b,
                                              float c, float d, Brush brush) {}
        /// Ignores the chart frame.
        @Override public void strokeRoundedRect(float x, float y, float w, float h, float a, float b,
                                                float c, float d, float width, Brush brush) {}
        /// Ignores shadows.
        @Override public void drawShadow(float x, float y, float w, float h, float a, float b, float c,
                                         float d, float dx, float dy, float blur, float spread, Color color, boolean inset) {}
        /// Ignores path fills.
        @Override public void fillPath(Path path, FillRule rule, Brush brush) {}
        /// Ignores path strokes.
        @Override public void strokePath(Path path, Stroke stroke, Brush brush) {}
        /// Ignores image draws.
        @Override public void drawImage(ImageResourceId id, float x, float y, float w, float h, boolean source,
                                        float sx, float sy, float sw, float sh, ImageSampling sampling, float alpha) {}
        /// Ignores tick labels.
        @Override public void drawGlyphRun(GlyphRun run, float x, float y, Brush brush) {}
        /// Includes bars in retained fragments.
        @Override public void drawDisplayList(DisplayList child) { child.replayFlattened(this); }
    }
}
