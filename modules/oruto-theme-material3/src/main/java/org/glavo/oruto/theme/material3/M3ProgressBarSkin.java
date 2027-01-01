package org.glavo.oruto.theme.material3;

import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.control.CompositionSubLayer;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.composition.CompositionCurve;
import org.glavo.oruto.scene.composition.CompositionRepeat;
import org.glavo.oruto.scene.composition.CompositionSlot;
import org.glavo.oruto.scene.composition.MotionClipTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.glavo.oruto.theme.ThemeMotion;
import org.glavo.oruto.widgets.IndependentCompositionSkin;
import org.glavo.oruto.widgets.ProgressBarWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.ProgressBarWidget.*;
import static org.glavo.oruto.widgets.SkinDrawing.length;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;

/// Material Design 3 linear progress indicator (`4dp` track, `4dp` gap, stop dot, flat compositor sweep or wavy path).
@NotNullByDefault
final class M3ProgressBarSkin implements ControlSkin<ProgressBarWidget>, IndependentCompositionSkin {
    /// Cached reusable vertex buffer for wavy polyline generation.
    private float[] waveCoords = new float[0];
    /// Cached wave path matching the last sampled geometry.
    private @Nullable Path cachedWavePath;
    /// Cached geometry parameters corresponding to {@link #cachedWavePath}.
    private float lastStart = Float.NaN;
    private float lastEnd = Float.NaN;
    private float lastCross = Float.NaN;
    private float lastWavelength = Float.NaN;
    private float lastAmplitude = Float.NaN;
    private float lastPhase = Float.NaN;
    private boolean lastVertical;
    /// Monotonic phase origin for wavy animation.
    private long wavyStartNanos = Long.MIN_VALUE;
    /// Accumulated elapsed nanoseconds for wavy animation.
    private long wavyElapsedNanos;
    /// Mount scope currently hosting {@link #wavyTicker}, or `null` if unregistered.
    private @Nullable EffectScope tickerScope;
    /// Control bound to {@link #wavyTicker}, or `null` when detached.
    private @Nullable ProgressBarWidget tickerOwner;
    /// Lightweight frame ticker driving wavy phase scroll and indeterminate motion.
    private final FrameTicker wavyTicker = new FrameTicker() {
        @Override
        public boolean isActive() {
            return tickerOwner != null && wavyMoving(tickerOwner);
        }

        @Override
        public void tick(long frameTimeNanos) {
            @Nullable ProgressBarWidget owner = tickerOwner;
            if (owner == null || !wavyMoving(owner)) {
                wavyStartNanos = Long.MIN_VALUE;
                return;
            }
            if (wavyStartNanos == Long.MIN_VALUE) {
                wavyStartNanos = frameTimeNanos;
                return;
            }
            wavyElapsedNanos += Math.max(0L, frameTimeNanos - wavyStartNanos);
            wavyStartNanos = frameTimeNanos;
            owner.runtime().invalidateTickerOwner(owner, DirtyDomain.PAINT);
        }
    };

    /// Releases cached buffers and ticker ownership when the skin is removed.
    @Override
    public void uninstall(ProgressBarWidget c) {
        tickerOwner = null;
        tickerScope = null;
        wavyStartNanos = Long.MIN_VALUE;
        wavyElapsedNanos = 0L;
        cachedWavePath = null;
        lastStart = Float.NaN;
    }

    /// Reports whether wavy animation should actively advance right now.
    private static boolean wavyMoving(ProgressBarWidget c) {
        if (M3Styles.progressStyle(c) != M3ProgressStyle.WAVY) return false;
        if (!c.isMounted() || c.isEffectivelyDisabled() || !c.animationsEnabled()) return false;
        if (c.theme().motion() == ThemeMotion.REDUCED) return false;
        if (tokens(c).motion() == Material3MotionScheme.REDUCED) return false;
        return c.isIndeterminate() || (c.value() > 0f && c.value() < 1f);
    }

    /// Lazily registers {@link #wavyTicker} only while wavy motion is active.
    private void ensureTicker(ProgressBarWidget c) {
        if (!wavyMoving(c)) {
            wavyStartNanos = Long.MIN_VALUE;
            return;
        }
        var scope = c.mountScope();
        if (tickerOwner != c || tickerScope != scope) {
            tickerOwner = c;
            tickerScope = scope;
            wavyStartNanos = Long.MIN_VALUE;
            c.runtime().addTicker(scope, wavyTicker);
        }
    }

    /// Reserves `4dp` for flat bars or `stroke + 2*amplitude + 2dp` for wavy bars so peaks never clip.
    @Override
    public LayoutMetrics measure(ProgressBarWidget c, LayoutContext cx, BoxConstraints limits) {
        float block = M3Styles.progressStyle(c) == M3ProgressStyle.WAVY
                ? M3WavyProgressMath.linearBlockExtent(M3WavyProgressMath.LINEAR_STROKE,
                        M3Styles.progressAmplitude(c, M3WavyProgressMath.LINEAR_AMPLITUDE))
                : 4f;
        return measureBox(c, limits, 160f, block);
    }

    /// Paints the active bar (flat or sinusoidal wavy), `4dp` gap, inactive track, and end stop indicator dot.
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

        if (M3Styles.progressStyle(c) == M3ProgressStyle.WAVY) {
            ensureTicker(c);
            paintWavy(c, canvas, box, width, height, track, activeColor, inactiveColor);
            c.paintPartBorder(TRACK, canvas, trackShape, 0f, colors.outline());
            return;
        }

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

    /// Renders a wavy linear progress bar with smoothstep amplitude damping and cached coordinate buffers.
    private void paintWavy(ProgressBarWidget c, Canvas canvas, Rect box, float width, float stroke,
                           Rect track, org.glavo.oruto.base.color.Color activeColor,
                           org.glavo.oruto.base.color.Color inactiveColor) {
        boolean vertical = c.isVerticalWriting();
        float wavelength = M3Styles.progressWavelength(c, M3WavyProgressMath.LINEAR_WAVELENGTH);
        float maxAmp = M3Styles.progressAmplitude(c, M3WavyProgressMath.LINEAR_AMPLITUDE);
        float maxFitAmp = Math.max(0f, (thickness(c, box) - stroke) * 0.5f);
        float amplitude = Math.min(maxAmp, maxFitAmp);
        double elapsedSec = wavyMoving(c) ? wavyElapsedNanos / 1_000_000_000.0 : 0.0;
        float phaseRad = (float) (elapsedSec * M3WavyProgressMath.LINEAR_PHASE_SPEED * Math.TAU / wavelength);
        var activeBrush = c.partBrush(INDICATOR, activeColor);
        var trackBrush = c.partBrush(TRACK, inactiveColor);

        float segStart;
        float segEnd;
        float effectiveAmp;
        if (c.isIndeterminate()) {
            float segSpan = width * 0.35f;
            float cycle = (float) ((elapsedSec / 1.8) % 1.0);
            if (!wavyMoving(c)) cycle = 0.25f;
            segStart = Math.max(0f, (width + segSpan) * cycle - segSpan);
            segEnd = Math.min(width, segStart + segSpan);
            effectiveAmp = amplitude;
            // Draw flat inactive rail on both sides outside the 4dp gap.
            float beforeEnd = segStart - 4f;
            if (beforeEnd > 0f) {
                var r = slot(c, track, 0f, beforeEnd, stroke);
                canvas.fillRoundedRect(c.partShape(TRACK, rounded(r, stroke * 0.5f)), trackBrush);
            }
            float afterStart = segEnd + 4f;
            if (afterStart < width) {
                var r = slot(c, track, afterStart, width - afterStart, stroke);
                canvas.fillRoundedRect(c.partShape(TRACK, rounded(r, stroke * 0.5f)), trackBrush);
            }
        } else {
            float progress = Math.clamp(c.value(), 0f, 1f);
            float rawEnd = width * progress;
            float end = rawEnd > 0f ? Math.max(stroke, Math.min(width, rawEnd)) : 0f;
            float gapStart = end == 0f ? 0f : end + 4f;
            if (gapStart < width) {
                var rest = slot(c, track, gapStart, width - gapStart, stroke);
                canvas.fillRoundedRect(c.partShape(TRACK, rounded(rest, stroke * 0.5f)), trackBrush);
            }
            if (gapStart <= width - stroke) {
                var dot = slot(c, track, width - stroke, stroke, stroke);
                canvas.fillCircle(dot.centerX(), dot.centerY(), stroke * 0.5f, Brush.solid(activeColor));
            }
            segStart = 0f;
            segEnd = end;
            effectiveAmp = amplitude * M3WavyProgressMath.amplitudeScale(progress);
        }

        float segSpan = segEnd - segStart;
        if (segSpan <= 0f) return;
        if (effectiveAmp <= 0.05f || segSpan <= stroke) {
            var bar = slot(c, track, segStart, segSpan, stroke);
            canvas.fillRoundedRect(c.partShape(INDICATOR, rounded(bar, stroke * 0.5f)), activeBrush);
            return;
        }
        var activeSlot = slot(c, track, segStart, segSpan, stroke);
        float drawStart = vertical ? activeSlot.y() : activeSlot.x();
        float drawEnd = vertical ? activeSlot.maxY() : activeSlot.maxX();
        float centerCross = vertical ? activeSlot.centerX() : activeSlot.centerY();
        Path wave = wavePath(drawStart, drawEnd, centerCross, vertical, wavelength, effectiveAmp, phaseRad);
        canvas.strokePath(wave, M3WavyProgressMath.roundStroke(stroke), activeBrush);
    }

    /// Reuses {@link #waveCoords} and caches the last sampled wave path to minimize allocations.
    private Path wavePath(float start, float end, float centerCross, boolean vertical,
                          float wavelength, float amplitude, float phaseRad) {
        if (cachedWavePath != null
                && start == lastStart && end == lastEnd && centerCross == lastCross
                && vertical == lastVertical && wavelength == lastWavelength
                && amplitude == lastAmplitude && phaseRad == lastPhase) {
            return cachedWavePath;
        }
        int needed = (Math.max(2, (int) Math.ceil((end - start) / 2f)) + 1) * 2;
        waveCoords = M3WavyProgressMath.ensureCapacity(waveCoords, needed);
        int count = M3WavyProgressMath.sampleLinearWave(start, end, centerCross, vertical,
                wavelength, amplitude, phaseRad, waveCoords);
        Path built = M3WavyProgressMath.buildPolyline(waveCoords, count);
        cachedWavePath = built;
        lastStart = start;
        lastEnd = end;
        lastCross = centerCross;
        lastVertical = vertical;
        lastWavelength = wavelength;
        lastAmplitude = amplitude;
        lastPhase = phaseRad;
        return built;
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

    /// Drives both strokes and the transparent gaps entirely on the compositor when flat.
    @Override public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
            ProgressBarWidget c, Rect bounds, float scale, long nowNanos) {
        if (bounds.isEmpty() || !c.usesIndependentIndicator()
                || M3Styles.progressStyle(c) == M3ProgressStyle.WAVY) {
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
