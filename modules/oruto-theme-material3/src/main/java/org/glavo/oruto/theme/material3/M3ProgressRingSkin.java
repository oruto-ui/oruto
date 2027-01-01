package org.glavo.oruto.theme.material3;

import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.control.CompositionSubLayer;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.theme.ThemeMotion;
import org.glavo.oruto.widgets.CircularProgressComposition;
import org.glavo.oruto.widgets.ProgressRingWidget;
import org.glavo.oruto.widgets.SkinDrawing;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.WholeControlRotationSkin;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.tokens;

/// Material Design 3 circular progress indicator skin for {@link ProgressRingWidget},
/// featuring `4dp` rounded caps, `4dp` active-to-track stop gaps, flat compositor rotation, and wavy arcs.
@NotNullByDefault
final class M3ProgressRingSkin implements ControlSkin<ProgressRingWidget>, WholeControlRotationSkin {
    /// Stationary reduced-motion fallback arc (`270deg`).
    private static final Path REST_ARC = ProgressRingWidget.buildArcPath(-Math.PI * 0.5, Math.PI, 48);
    /// Reusable Material 3 compositor fan-out sweep.
    private final CircularProgressComposition sweep = CircularProgressComposition.material3();
    /// Cached reusable vertex buffer for wavy circular arc sampling.
    private float[] waveCoords = new float[0];
    /// Cached last sampled wavy arc path.
    private @Nullable Path cachedWavePath;
    /// Cached geometry keys matching {@link #cachedWavePath}.
    private float lastCx = Float.NaN;
    private float lastCy = Float.NaN;
    private float lastRadius = Float.NaN;
    private double lastStart = Double.NaN;
    private double lastSweep = Double.NaN;
    private int lastLobes;
    private float lastAmp = Float.NaN;
    private float lastPhase = Float.NaN;
    /// Monotonic phase origin for wavy circular animation.
    private long wavyStartNanos = Long.MIN_VALUE;
    /// Accumulated elapsed nanoseconds for wavy circular animation.
    private long wavyElapsedNanos;
    /// Scope owning {@link #wavyTicker}.
    private @Nullable EffectScope tickerScope;
    /// Control bound to {@link #wavyTicker}.
    private @Nullable ProgressRingWidget tickerOwner;
    /// Frame ticker advancing wavy arc phase and indeterminate rotation.
    private final FrameTicker wavyTicker = new FrameTicker() {
        @Override
        public boolean isActive() {
            return tickerOwner != null && wavyMoving(tickerOwner);
        }

        @Override
        public void tick(long frameTimeNanos) {
            @Nullable ProgressRingWidget owner = tickerOwner;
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

    /// Releases cached buffers and ticker references on skin removal.
    @Override
    public void uninstall(ProgressRingWidget c) {
        tickerOwner = null;
        tickerScope = null;
        wavyStartNanos = Long.MIN_VALUE;
        wavyElapsedNanos = 0L;
        cachedWavePath = null;
        lastRadius = Float.NaN;
        sweep.reset();
    }

    /// Reserves `40dp` for flat rings or expands by twice the wave amplitude so peaks never clip.
    @Override
    public LayoutMetrics measure(ProgressRingWidget c, LayoutContext cx, BoxConstraints limits) {
        float defaultDiameter = M3Styles.progressStyle(c) == M3ProgressStyle.WAVY
                ? 40f + 2f * M3Styles.progressAmplitude(c, M3WavyProgressMath.CIRCULAR_AMPLITUDE)
                : 40f;
        return c.measureWithCenter(cx, limits, defaultDiameter, 4f);
    }

    /// Reports whether flat compositor indeterminate rotation should run.
    private static boolean moving(ProgressRingWidget c) {
        return M3Styles.progressStyle(c) == M3ProgressStyle.FLAT
                && c.isIndeterminate()
                && !c.isEffectivelyDisabled()
                && c.animationsEnabled()
                && c.theme().motion() != ThemeMotion.REDUCED
                && tokens(c).motion() != Material3MotionScheme.REDUCED;
    }

    /// Reports whether wavy circular animation should actively advance right now.
    private static boolean wavyMoving(ProgressRingWidget c) {
        if (M3Styles.progressStyle(c) != M3ProgressStyle.WAVY) return false;
        if (!c.isMounted() || c.isEffectivelyDisabled() || !c.animationsEnabled()) return false;
        if (c.theme().motion() == ThemeMotion.REDUCED) return false;
        if (tokens(c).motion() == Material3MotionScheme.REDUCED) return false;
        return c.isIndeterminate() || (c.value() > 0f && c.value() < 1f);
    }

    /// Lazily registers {@link #wavyTicker} only while wavy motion is active.
    private void ensureTicker(ProgressRingWidget c) {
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

    private static Brush activeInk(ProgressRingWidget c) {
        var colors = tokens(c).colors();
        if (c.isEffectivelyDisabled()) {
            return Brush.solid(withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA));
        }
        return Brush.solid(c.tone() == Tone.ACCENT ? colors.primary() : SkinDrawing.tone(c.tone(), c.theme().palette()));
    }

    @Override
    public void paint(ProgressRingWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        boolean wavy = M3Styles.progressStyle(c) == M3ProgressStyle.WAVY;
        float stroke = c.resolvedStrokeWidth(4f);
        float maxAmp = wavy ? M3Styles.progressAmplitude(c, M3WavyProgressMath.CIRCULAR_AMPLITUDE) : 0f;
        float radius = Math.min(box.width(), box.height()) * 0.5f - stroke * 0.5f - maxAmp;
        if (radius <= 0f) return;
        var colors = tokens(c).colors();
        var trackInk = Brush.solid(c.isEffectivelyDisabled()
                ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                : colors.secondaryContainer());
        var ink = activeInk(c);

        if (wavy) {
            ensureTicker(c);
            paintWavy(c, canvas, box, radius, stroke, maxAmp, ink, trackInk);
            return;
        }

        if (c.isIndeterminate()) {
            if (c.isTrackVisible()) {
                canvas.strokeCircle(box.centerX(), box.centerY(), radius, stroke, trackInk);
            }
            if (!moving(c)) {
                CircularProgressComposition.drawArc(canvas, box, REST_ARC, ink, radius, stroke);
            }
            return;
        }

        float progress = c.value();
        double start = -Math.PI * 0.5;
        if (progress <= 0f) {
            if (c.isTrackVisible()) {
                canvas.strokeCircle(box.centerX(), box.centerY(), radius, stroke, trackInk);
            }
            return;
        }
        if (progress >= 1f) {
            canvas.strokeCircle(box.centerX(), box.centerY(), radius, stroke, ink);
            return;
        }
        double sweepAngle = progress * Math.TAU;
        // MD3 4dp visual gap (plus half stroke cap on each side) between active arc and track.
        double gapAngle = (stroke + 4.0) / radius;
        if (c.isTrackVisible() && sweepAngle + 2.0 * gapAngle < Math.TAU) {
            double trackStart = start + sweepAngle + gapAngle;
            double trackEnd = start + Math.TAU - gapAngle;
            Path trackArc = ProgressRingWidget.buildArcPath(trackStart, trackEnd, Math.max(4, (int) Math.ceil(64 * (1f - progress))));
            CircularProgressComposition.drawArc(canvas, box, trackArc, trackInk, radius, stroke);
        }
        Path activeArc = ProgressRingWidget.buildArcPath(start, start + sweepAngle, Math.max(4, (int) Math.ceil(64 * progress)));
        CircularProgressComposition.drawArc(canvas, box, activeArc, ink, radius, stroke);
    }

    /// Renders a sinusoidal wavy circular progress arc reusing the cached coordinate buffer.
    private void paintWavy(ProgressRingWidget c, Canvas canvas, Rect box, float radius, float stroke,
                           float maxAmp, Brush ink, Brush trackInk) {
        float wavelength = M3Styles.progressWavelength(c, M3WavyProgressMath.CIRCULAR_WAVELENGTH);
        int lobes = M3WavyProgressMath.circularLobes(radius, wavelength);
        double elapsedSec = wavyMoving(c) ? wavyElapsedNanos / 1_000_000_000.0 : 0.0;
        float phaseRad = (float) (elapsedSec * Math.TAU * 0.75);

        if (c.isIndeterminate()) {
            if (c.isTrackVisible()) {
                canvas.strokeCircle(box.centerX(), box.centerY(), radius, stroke, trackInk);
            }
            double start = -Math.PI * 0.5 + (wavyMoving(c) ? elapsedSec * Math.TAU * 0.65 : 0.0);
            double sweepAngle = Math.PI * 1.15;
            Path arc = waveArc(box.centerX(), box.centerY(), radius, start, sweepAngle, lobes, maxAmp, phaseRad);
            canvas.strokePath(arc, M3WavyProgressMath.roundStroke(stroke), ink);
            return;
        }

        float progress = Math.clamp(c.value(), 0f, 1f);
        if (progress <= 0f) {
            if (c.isTrackVisible()) {
                canvas.strokeCircle(box.centerX(), box.centerY(), radius, stroke, trackInk);
            }
            return;
        }
        if (progress >= 1f) {
            canvas.strokeCircle(box.centerX(), box.centerY(), radius, stroke, ink);
            return;
        }

        double start = -Math.PI * 0.5;
        double sweepAngle = progress * Math.TAU;
        double gapAngle = (stroke + 4.0) / radius;
        if (c.isTrackVisible() && sweepAngle + 2.0 * gapAngle < Math.TAU) {
            double trackStart = start + sweepAngle + gapAngle;
            double trackEnd = start + Math.TAU - gapAngle;
            Path trackArc = ProgressRingWidget.buildArcPath(trackStart, trackEnd,
                    Math.max(4, (int) Math.ceil(64 * (1f - progress))));
            CircularProgressComposition.drawArc(canvas, box, trackArc, trackInk, radius, stroke);
        }
        float effectiveAmp = maxAmp * M3WavyProgressMath.amplitudeScale(progress);
        if (effectiveAmp <= 0.05f) {
            Path activeArc = ProgressRingWidget.buildArcPath(start, start + sweepAngle,
                    Math.max(4, (int) Math.ceil(64 * progress)));
            CircularProgressComposition.drawArc(canvas, box, activeArc, ink, radius, stroke);
            return;
        }
        Path arc = waveArc(box.centerX(), box.centerY(), radius, start, sweepAngle, lobes, effectiveAmp, phaseRad);
        canvas.strokePath(arc, M3WavyProgressMath.roundStroke(stroke), ink);
    }

    /// Reuses {@link #waveCoords} and caches the last sampled circular wave path.
    private Path waveArc(float cx, float cy, float radius, double start, double sweepAngle,
                         int lobes, float amplitude, float phaseRad) {
        if (cachedWavePath != null
                && cx == lastCx && cy == lastCy && radius == lastRadius
                && start == lastStart && sweepAngle == lastSweep
                && lobes == lastLobes && amplitude == lastAmp && phaseRad == lastPhase) {
            return cachedWavePath;
        }
        int needed = (Math.max(8, (int) Math.ceil(radius * sweepAngle / 1.5)) + 1) * 2;
        waveCoords = M3WavyProgressMath.ensureCapacity(waveCoords, needed);
        int count = M3WavyProgressMath.sampleCircularWave(cx, cy, radius, start, sweepAngle,
                lobes, amplitude, phaseRad, waveCoords);
        Path built = M3WavyProgressMath.buildPolyline(waveCoords, count);
        cachedWavePath = built;
        lastCx = cx;
        lastCy = cy;
        lastRadius = radius;
        lastStart = start;
        lastSweep = sweepAngle;
        lastLobes = lobes;
        lastAmp = amplitude;
        lastPhase = phaseRad;
        return built;
    }

    @Override
    public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
            ProgressRingWidget c, Rect bounds, float scale, long nowNanos) {
        if (M3Styles.progressStyle(c) == M3ProgressStyle.WAVY) {
            sweep.reset();
            return List.of();
        }
        float stroke = c.resolvedStrokeWidth(4f);
        float radius = Math.min(bounds.width(), bounds.height()) * 0.5f - stroke * 0.5f;
        return sweep.buildLayers(moving(c), bounds, radius, stroke, activeInk(c), nowNanos);
    }
}
