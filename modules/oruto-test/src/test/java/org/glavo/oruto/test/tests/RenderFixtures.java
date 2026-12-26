package org.glavo.oruto.test.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.font.GlyphOutlineSink;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.PathSink;
import org.jetbrains.annotations.NotNullByDefault;

/// Shared headless drawing fixtures for the interaction and synchronization prototypes.
@NotNullByDefault
final class RenderFixtures {
    /// Namespaces the fixtures.
    private RenderFixtures() {}

    /// Forwards screen-space contours.
    @NotNullByDefault
    record Outline(PathSink sink) implements GlyphOutlineSink {
        /// Starts a contour.
        @Override
        public void moveTo(float x, float y) {
            sink.moveTo(x, y);
        }

        /// Adds an edge.
        @Override
        public void lineTo(float x, float y) {
            sink.lineTo(x, y);
        }

        /// Adds a quadratic curve.
        @Override
        public void quadTo(float cx, float cy, float x, float y) {
            sink.quadTo(cx, cy, x, y);
        }

        /// Adds a cubic curve.
        @Override
        public void cubicTo(float a, float b, float c, float d, float x, float y) {
            sink.cubicTo(a, b, c, d, x, y);
        }

        /// Closes a contour.
        @Override
        public void closePath() {
            sink.closePath();
        }
    }

    /// A replaceable button skin with an orbiting dot that never goes idle.
    @NotNullByDefault
    static final class Spinner implements ControlSkin<Button>, FrameTicker {
        /// Host for scheduling the next repaint.
        private final UiRuntime runtime;
        /// Button that owns this skin.
        final Button button = Button.of("Loading").skin(this);
        /// Current rotation in radians.
        private double angle;
        /// Number of actual time steps.
        int ticks;

        /// Binds a presentation to the virtual clock.
        Spinner(UiRuntime runtime) {
            this.runtime = runtime;
        }

        /// Reserves an orbit around the center.
        @Override
        public LayoutMetrics measure(Button control, LayoutContext cx, BoxConstraints constraints) {
            Size size = constraints.constrain(new Size(24, 24));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws the current time sample.
        @Override
        public void paint(Button control, Canvas canvas, Rect bounds, float scale) {
            canvas.fillCircle(bounds.centerX() + 8 * (float) Math.cos(angle),
                    bounds.centerY() + 8 * (float) Math.sin(angle), 3, Brush.solid(Color.WHITE));
        }

        /// Demands frames for the entire mount lifetime.
        @Override
        public boolean isActive() {
            return true;
        }

        /// Schedules invalidation outside the guarded propagation phase.
        @Override
        public void tick(long time) {
            ticks++;
            angle = time * 2e-9 * Math.PI;
            runtime.scheduleAfterCommit(() -> button.markDirty(DirtyDomain.PAINT));
        }
    }
}
