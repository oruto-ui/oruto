package org.glavo.oruto.theme.material3;

import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.control.CompositionSubLayer;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.composition.CompositionCurve;
import org.glavo.oruto.scene.composition.CompositionRepeat;
import org.glavo.oruto.scene.composition.CompositionSlot;
import org.glavo.oruto.scene.composition.MotionClipTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.glavo.oruto.widgets.IndependentCompositionSkin;
import org.glavo.oruto.widgets.ProgressBarWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.ProgressBarWidget.*;
import static org.glavo.oruto.widgets.SkinDrawing.length;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;

/// Material Design 3 linear progress indicator (`4dp` track, `4dp` gap, stop dot, compositor indeterminate sweep).
@NotNullByDefault
final class M3ProgressBarSkin implements ControlSkin<ProgressBarWidget>, IndependentCompositionSkin {
    /// Reserves the canonical `4dp` linear progress indicator track thickness.
    @Override
    public LayoutMetrics measure(ProgressBarWidget c, LayoutContext cx, BoxConstraints limits) {
        return measureBox(c, limits, 160f, 4f);
    }

    /// Paints the active bar, `4dp` gap, inactive track, and end stop indicator dot.
    @Override
    public void paint(ProgressBarWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        float width = length(c, box);
        float height = Math.min(4f, thickness(c, box));
        var track = slot(c, box, 0f, width, height);
        var trackShape = c.partShape(TRACK, rounded(track, height / 2f));
        var activeColor = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : colors.primary();
        var inactiveColor = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                : colors.secondaryContainer();

        if (!c.usesIndependentIndicator()) {
            float rawEnd = width * (c.isIndeterminate() ? 0.4f : Math.clamp(c.value(), 0f, 1f));
            // Any positive progress renders at least a 4dp dot so low values remain visible.
            float end = rawEnd > 0f ? Math.max(height, Math.min(width, rawEnd)) : 0f;
            float start = end == 0f ? 0f : end + 4f;
            if (start < width) {
                var rest = slot(c, track, start, width - start, height);
                canvas.fillRoundedRect(c.partShape(TRACK, rounded(rest, height / 2f)), c.partBrush(TRACK, inactiveColor));
            }
            if (end > 0f) {
                var bar = slot(c, track, 0f, end, height);
                canvas.fillRoundedRect(c.partShape(INDICATOR, rounded(bar, height / 2f)), c.partBrush(INDICATOR, activeColor));
            }
            if (start <= width - height && !c.isIndeterminate()) {
                var dot = slot(c, track, width - height, height, height);
                canvas.fillCircle(dot.centerX(), dot.centerY(), height / 2f, Brush.solid(activeColor));
            }
        }
        c.paintPartBorder(TRACK, canvas, trackShape, 0f, colors.outline());
    }

    /// Common clock origin for the five moving clips.
    private long epoch = Long.MIN_VALUE;
    /// Stable clip identities for two bars and the three intervening track sections.
    private final long @Unmodifiable [] slots = {CompositionSlot.allocate().id(), CompositionSlot.allocate().id(),
            CompositionSlot.allocate().id(), CompositionSlot.allocate().id(), CompositionSlot.allocate().id()};

    /// One timed edge in the 1800 ms Material chase.
    @NotNullByDefault
    private record Edge(int start, int end, CompositionCurve curve) {
        /// Holds at the endpoints outside this edge's active interval, optionally offsetting only while moving.
        ScalarMotion motion(long epoch, float from, float to) {
            return motion(epoch, from, to, 0f, false, false);
        }

        /// Offsets track boundaries by `offset` only while the adjacent active bar is non-empty.
        ScalarMotion motion(long epoch, float from, float to, float offset, boolean flushStart, boolean flushEnd) {
            var stops = new java.util.ArrayList<ScalarMotion.Keyframe>();
            var linear = new CompositionCurve.Linear();
            float startVal = flushStart ? from : from + offset;
            float endVal = flushEnd ? to : to + offset;
            if (start > 0) {
                stops.add(new ScalarMotion.Keyframe(0f, startVal, linear));
                if (flushStart) stops.add(new ScalarMotion.Keyframe((start - 0.5f) / 1800f, from, linear));
            }
            stops.add(new ScalarMotion.Keyframe(start / 1800f, from + offset, curve));
            stops.add(new ScalarMotion.Keyframe(end / 1800f, to + offset, linear));
            if (end < 1800) {
                if (flushEnd) stops.add(new ScalarMotion.Keyframe((end + 0.5f) / 1800f, to, linear));
                stops.add(new ScalarMotion.Keyframe(1f, endVal, linear));
            }
            return new ScalarMotion.Keyframes(stops, epoch, 1_800_000_000L, CompositionRepeat.LOOP);
        }
    }

    /// Leading stroke head.
    private static final Edge HEAD = new Edge(0, 750, new CompositionCurve.CubicBezier(.2f, 0f, .8f, 1f));
    /// Leading stroke tail.
    private static final Edge TAIL = new Edge(333, 1183, new CompositionCurve.CubicBezier(.4f, 0f, 1f, 1f));
    /// Trailing stroke head.
    private static final Edge SECOND_HEAD = new Edge(1000, 1567, new CompositionCurve.CubicBezier(0f, 0f, .65f, 1f));
    /// Trailing stroke tail.
    private static final Edge SECOND_TAIL = new Edge(1267, 1800, new CompositionCurve.CubicBezier(.1f, 0f, .45f, 1f));

    /// Drives both strokes and the transparent gaps entirely on the compositor.
    @Override public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
            ProgressBarWidget c, Rect bounds, float scale, long nowNanos) {
        if (bounds.isEmpty() || !c.usesIndependentIndicator()) {
            epoch = Long.MIN_VALUE;
            return List.of();
        }
        if (epoch == Long.MIN_VALUE) epoch = nowNanos;
        var colors = tokens(c).colors();
        float h = Math.min(4f, thickness(c, bounds));
        var track = slot(c, bounds, 0f, length(c, bounds), h);
        var local = new Rect(track.x() - bounds.x(), track.y() - bounds.y(), track.width(), track.height());
        var rail = c.partBrush(TRACK, colors.secondaryContainer());
        var bar = c.partBrush(INDICATOR, colors.primary());
        boolean v = c.isVerticalWriting();
        float from = v ? track.y() : c.isRtlHorizontal() ? track.maxX() : track.x();
        float to = v ? track.maxY() : c.isRtlHorizontal() ? track.x() : track.maxX();
        float gap = Math.copySign(4f, to - from);
        return List.of(
                strip(c, 0, track, local, rail, new ScalarMotion.Constant(from),
                        SECOND_TAIL.motion(epoch, from, to, -gap, true, true)),
                strip(c, 1, track, local, bar, SECOND_TAIL.motion(epoch, from, to), SECOND_HEAD.motion(epoch, from, to)),
                strip(c, 2, track, local, rail, SECOND_HEAD.motion(epoch, from, to, gap, true, true),
                        TAIL.motion(epoch, from, to, -gap, true, true)),
                strip(c, 3, track, local, bar, TAIL.motion(epoch, from, to), HEAD.motion(epoch, from, to)),
                strip(c, 4, track, local, rail, HEAD.motion(epoch, from, to, gap, true, true),
                        new ScalarMotion.Constant(to)));
    }

    /// Clips a full-width drawing between independently timed rounded ends.
    private CompositionSubLayer strip(ProgressBarWidget c, int index, Rect track, Rect local, Brush ink,
                                      ScalarMotion start, ScalarMotion end) {
        boolean v = c.isVerticalWriting();
        float r = thickness(c, track) / 2f;
        var shape = c.partShape(index % 2 == 0 ? TRACK : INDICATOR, rounded(local, r));
        var clip = new MotionClipTrack(slots[index],
                v ? new ScalarMotion.Constant(track.x()) : c.isRtlHorizontal() ? end : start,
                v ? start : new ScalarMotion.Constant(track.y()),
                v ? new ScalarMotion.Constant(track.maxX()) : c.isRtlHorizontal() ? start : end,
                v ? end : new ScalarMotion.Constant(track.maxY()), new ScalarMotion.Constant(r));
        return new CompositionSubLayer(index + 1, canvas -> canvas.fillRoundedRect(shape, ink),
                new CompositionBinding(null, null, clip));
    }
}
