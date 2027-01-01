package org.glavo.oruto.theme.fluent2;

import java.util.List;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.control.CompositionSubLayer;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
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

import static org.glavo.oruto.widgets.SkinDrawing.length;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;

/// Fluent 2 `3dp` rounded ProgressBar with Windows 11 dual-segment compositor indeterminate sweep.
@NotNullByDefault
final class Fluent2ProgressBarSkin implements ControlSkin<ProgressBarWidget>, IndependentCompositionSkin {
    /// Stable compositor clip slots for the two travelling WinUI 3 segments.
    private final long @Unmodifiable [] slots = {
            CompositionSlot.allocate().id(),
            CompositionSlot.allocate().id()
    };
    /// Shared animation origin for both travelling segments.
    private long epoch = Long.MIN_VALUE;

    @Override
    public LayoutMetrics measure(ProgressBarWidget c, LayoutContext cx, BoxConstraints limits) {
        return measureBox(c, limits, 160f, 4f);
    }

    @Override
    public void paint(ProgressBarWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var p = c.theme().palette();
        float span = length(c, box);
        float thick = Math.min(3f, thickness(c, box));
        var trackRect = slot(c, box, 0f, span, thick);
        var rail = c.partShape(ProgressBarWidget.TRACK, RoundedRect.of(trackRect, CornerRadii.all(thick * 0.5f)));
        canvas.fillRoundedRect(rail, c.partBrush(ProgressBarWidget.TRACK, p.borderSubtle()));
        c.paintPartBorder(ProgressBarWidget.TRACK, canvas, rail, 0f, p.border());

        if (c.isIndeterminate() && c.usesIndependentIndicator()) {
            return;
        }
        if (c.isIndeterminate()) {
            // Reduced-motion static fallback bar centered in the track.
            float segW = span * 0.35f;
            var segRect = slot(c, trackRect, (span - segW) * 0.5f, segW, thick);
            var seg = c.partShape(ProgressBarWidget.INDICATOR, RoundedRect.of(segRect, CornerRadii.all(thick * 0.5f)));
            canvas.withClip(rail, clip -> clip.fillRoundedRect(seg,
                    c.partBrush(ProgressBarWidget.INDICATOR, c.isEffectivelyDisabled() ? p.textDisabled() : p.accent())));
            return;
        }
        double ratio = Math.clamp(c.value(), 0d, 1d);
        float fillLen = (float) (span * ratio);
        if (fillLen > 0f) {
            var indRect = slot(c, trackRect, 0f, fillLen, thick);
            var ind = c.partShape(ProgressBarWidget.INDICATOR, RoundedRect.of(indRect, CornerRadii.all(thick * 0.5f)));
            canvas.withClip(rail, clip -> clip.fillRoundedRect(ind,
                    c.partBrush(ProgressBarWidget.INDICATOR, c.isEffectivelyDisabled() ? p.textDisabled() : p.accent())));
        }
    }

    @Override
    public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
            ProgressBarWidget c, Rect bounds, float scale, long nowNanos) {
        if (bounds.isEmpty() || !c.isIndeterminate() || !c.usesIndependentIndicator()) {
            epoch = Long.MIN_VALUE;
            return List.of();
        }
        if (epoch == Long.MIN_VALUE) epoch = nowNanos;
        var p = c.theme().palette();
        float thick = Math.min(3f, thickness(c, bounds));
        var track = slot(c, bounds, 0f, length(c, bounds), thick);
        var local = new Rect(track.x() - bounds.x(), track.y() - bounds.y(), track.width(), track.height());
        var shape = c.partShape(ProgressBarWidget.INDICATOR, rounded(local, thick * 0.5f));
        var bar = c.partBrush(ProgressBarWidget.INDICATOR, c.isEffectivelyDisabled() ? p.textDisabled() : p.accent());
        boolean vertical = c.isVerticalWriting();
        boolean rtl = c.isRtlHorizontal();
        float from = vertical ? track.y() : rtl ? track.maxX() : track.x();
        float to = vertical ? track.maxY() : rtl ? track.x() : track.maxX();
        float delta = to - from;
        float r = thick * 0.5f;
        var easeLong = new CompositionCurve.CubicBezier(0.25f, 0.1f, 0.25f, 1f);
        var easeShort = new CompositionCurve.CubicBezier(0.4f, 0f, 0.2f, 1f);
        long periodNanos = 2_000_000_000L;

        // Primary long leading segment (0% -> 60%).
        var longStart = new ScalarMotion.Keyframes(List.of(
                new ScalarMotion.Keyframe(0f, from - delta * 0.35f, easeLong),
                new ScalarMotion.Keyframe(0.60f, to, easeLong),
                new ScalarMotion.Keyframe(1f, to, new CompositionCurve.Linear())),
                epoch, periodNanos, CompositionRepeat.LOOP);
        var longEnd = new ScalarMotion.Keyframes(List.of(
                new ScalarMotion.Keyframe(0f, from, easeLong),
                new ScalarMotion.Keyframe(0.60f, to + delta * 0.10f, easeLong),
                new ScalarMotion.Keyframe(1f, to, new CompositionCurve.Linear())),
                epoch, periodNanos, CompositionRepeat.LOOP);

        // Secondary short trailing segment (35% -> 100%).
        var shortStart = new ScalarMotion.Keyframes(List.of(
                new ScalarMotion.Keyframe(0f, from - delta * 0.20f, new CompositionCurve.Linear()),
                new ScalarMotion.Keyframe(0.35f, from - delta * 0.20f, easeShort),
                new ScalarMotion.Keyframe(1f, to, easeShort)),
                epoch, periodNanos, CompositionRepeat.LOOP);
        var shortEnd = new ScalarMotion.Keyframes(List.of(
                new ScalarMotion.Keyframe(0f, from, new CompositionCurve.Linear()),
                new ScalarMotion.Keyframe(0.35f, from, easeShort),
                new ScalarMotion.Keyframe(1f, to + delta * 0.15f, easeShort)),
                epoch, periodNanos, CompositionRepeat.LOOP);

        return List.of(
                segmentLayer(1, slots[0], track, vertical, rtl, r, shape, bar, longStart, longEnd),
                segmentLayer(2, slots[1], track, vertical, rtl, r, shape, bar, shortStart, shortEnd));
    }

    private static CompositionSubLayer segmentLayer(int order, long slotId, Rect track, boolean vertical, boolean rtl,
                                                    float r, RoundedRect shape, org.glavo.oruto.scene.Brush bar,
                                                    ScalarMotion start, ScalarMotion end) {
        var minX = vertical ? new ScalarMotion.Constant(track.x()) : rtl ? end : start;
        var maxX = vertical ? new ScalarMotion.Constant(track.maxX()) : rtl ? start : end;
        var minY = vertical ? start : new ScalarMotion.Constant(track.y());
        var maxY = vertical ? end : new ScalarMotion.Constant(track.maxY());
        var clip = new MotionClipTrack(slotId, minX, minY, maxX, maxY, new ScalarMotion.Constant(r));
        return new CompositionSubLayer(order, canvas -> canvas.fillRoundedRect(shape, bar),
                new CompositionBinding(null, null, clip));
    }
}
