package org.glavo.oruto.core.scene;

import java.util.List;
import java.util.function.Consumer;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.TextMarqueeConfig;
import org.glavo.oruto.core.widgets.TextMarqueeMode;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutResult;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.core.style.StyleKey.FOREGROUND;

/// Text copies and translation track for a single scrolling label.
@NotNullByDefault
record SceneMarqueeProjector(Consumer<Canvas> paint, MotionTransformTrack track) {
    /// Reuses the previous motion when the viewport and text layout are unchanged.
    static SceneMarqueeProjector project(TextWidget widget, TextLayoutResult layout,
                                         @Nullable MotionTransformTrack previous, long nowNanos) {
        var cfg = widget.marqueeConfig();
        boolean vertical = layout.writingMode().isVertical();
        boolean rtl = !vertical && widget.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float dirX = vertical ? 0f : (rtl ? 1f : -1f);
        float dirY = vertical ? -1f : 0f;
        float naturalInline = widget.marqueeNaturalInline();
        float viewportInline = widget.marqueeViewportInline();
        float baseX = rtl ? -(naturalInline - viewportInline) : 0f;
        float secondOffsetX = cfg.mode() == TextMarqueeMode.CIRCULAR
                ? -dirX * (naturalInline + cfg.circularGapDp()) : 0f;
        float secondOffsetY = cfg.mode() == TextMarqueeMode.CIRCULAR
                ? -dirY * (naturalInline + cfg.circularGapDp()) : 0f;
        var paint = SceneNodePainters.marqueeText(layout, widget.presented(FOREGROUND),
                baseX, secondOffsetX, secondOffsetY);
        var track = previous != null ? previous
                : buildMarqueeTrack(widget.marqueeSlotId(), cfg, dirX, dirY, naturalInline, viewportInline, nowNanos);
        return new SceneMarqueeProjector(paint, track);
    }

    /// Synthesizes a zero-commit {@link MotionTransformTrack} using {@link ScalarMotion.Keyframes}.
    private static MotionTransformTrack buildMarqueeTrack(long slotId, TextMarqueeConfig config,
                                                          float dirX, float dirY,
                                                          float naturalInline, float viewportInline,
                                                          long nowNanos) {
        double dwellSec = config.dwellDuration().toNanos() * 1e-9;
        var linear = new CompositionCurve.Linear();
        ScalarMotion motion;
        if (config.mode() == TextMarqueeMode.PING_PONG) {
            float distance = Math.max(0f, naturalInline - viewportInline);
            float target = (dirX != 0f ? dirX : dirY) * distance;
            double scrollSec = distance / config.speedDpPerSecond();
            double halfSec = Math.max(1e-6, dwellSec + scrollSec + dwellSec);
            long durationNanos = Math.max(1L, Math.round(halfSec * 1e9));
            @Unmodifiable List<ScalarMotion.Keyframe> stops;
            if (dwellSec > 0.0) {
                float dwellFrac = (float) Math.clamp(dwellSec / halfSec, 1e-4, 0.499);
                stops = List.of(
                        new ScalarMotion.Keyframe(0f, 0f, linear),
                        new ScalarMotion.Keyframe(dwellFrac, 0f, linear),
                        new ScalarMotion.Keyframe(1f - dwellFrac, target, linear),
                        new ScalarMotion.Keyframe(1f, target, linear));
            } else {
                stops = List.of(
                        new ScalarMotion.Keyframe(0f, 0f, linear),
                        new ScalarMotion.Keyframe(1f, target, linear));
            }
            motion = new ScalarMotion.Keyframes(stops, nowNanos, durationNanos, CompositionRepeat.PING_PONG);
        } else {
            float cycleDistance = naturalInline + config.circularGapDp();
            float target = (dirX != 0f ? dirX : dirY) * cycleDistance;
            double scrollSec = cycleDistance / config.speedDpPerSecond();
            double totalSec = Math.max(1e-6, dwellSec + scrollSec);
            long durationNanos = Math.max(1L, Math.round(totalSec * 1e9));
            @Unmodifiable List<ScalarMotion.Keyframe> stops;
            if (dwellSec > 0.0) {
                float dwellFrac = (float) Math.clamp(dwellSec / totalSec, 1e-4, 0.999);
                stops = List.of(
                        new ScalarMotion.Keyframe(0f, 0f, linear),
                        new ScalarMotion.Keyframe(dwellFrac, 0f, linear),
                        new ScalarMotion.Keyframe(1f, target, linear));
            } else {
                stops = List.of(
                        new ScalarMotion.Keyframe(0f, 0f, linear),
                        new ScalarMotion.Keyframe(1f, target, linear));
            }
            motion = new ScalarMotion.Keyframes(stops, nowNanos, durationNanos, CompositionRepeat.LOOP);
        }
        return dirX != 0f
                ? MotionTransformTrack.translation(slotId, motion, new ScalarMotion.Constant(0f))
                : MotionTransformTrack.translation(slotId, new ScalarMotion.Constant(0f), motion);
    }
}
