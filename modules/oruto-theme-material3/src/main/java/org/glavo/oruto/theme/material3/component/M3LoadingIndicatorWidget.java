package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.composition.CompositionSpring;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeMotion;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Standalone Material Design 3 Expressive shape-morphing loading indicator cycling across rounded polygons.
/// Reports zero active tickers whenever paused, disabled, unmounted, or under reduced motion.
@NotNullByDefault
public final class M3LoadingIndicatorWidget extends Widget implements OverlayPainter, FrameTicker {
    /// Default 7-shape M3 Expressive morph sequence.
    public static final @Unmodifiable List<M3LoadingShape> DEFAULT_SHAPES = List.of(
            M3LoadingShape.SOFT_BURST,
            M3LoadingShape.COOKIE_9,
            M3LoadingShape.PENTAGON,
            M3LoadingShape.PILL,
            M3LoadingShape.SUNNY,
            M3LoadingShape.COOKIE_4,
            M3LoadingShape.OVAL);
    /// Length of the reusable scratch contour array passed to {@link #evalMorphPath}.
    public static final int MORPH_SCRATCH_LENGTH = M3MorphShapes.PACKED_LENGTH;
    /// Duration per shape morph step (`650ms`).
    static final long STEP_NANOS = 650_000_000L;
    /// Underdamped M3 Expressive morph spring (`stiffness = 200`, `dampingRatio = 0.6`).
    private static final CompositionSpring MORPH_SPRING =
            new CompositionSpring(200f, (float) (2.0 * 0.6 * Math.sqrt(200.0)), 1f, 0.001f);

    /// Whether the indicator is wrapped inside a circular tonal container.
    private boolean contained;
    /// Square indicator diameter in dp (default `48dp`).
    private float sizeDp = 48f;
    /// Active ordered sequence of polygon presets (at least 2).
    private @Unmodifiable List<M3LoadingShape> shapes = DEFAULT_SHAPES;
    /// Optional explicit active shape color override.
    private @Nullable Color indicatorColor;
    /// Optional explicit contained background color override.
    private @Nullable Color containerColor;
    /// Reactive running flag.
    private ReadableBooleanSignal active = Signal.ofBoolean(true);
    /// Reused per-frame interpolation buffer (zero allocation during animation).
    private final float[] scratch = new float[M3MorphShapes.PACKED_LENGTH];
    /// Monotonic timestamp of the first active frame (`0` when reset/idle).
    private long startNanos;
    /// Total elapsed active nanoseconds driving shape step and rotation.
    private long elapsedNanos;

    /// Creates an uncontained `48dp` active loading indicator.
    public M3LoadingIndicatorWidget() {
        focusable(false);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        semanticName("Loading");
    }

    /// Creates a default uncontained loading indicator.
    public static M3LoadingIndicatorWidget create() {
        return new M3LoadingIndicatorWidget();
    }

    /// Creates a contained `48dp` circular loading indicator.
    public static M3LoadingIndicatorWidget contained() {
        return new M3LoadingIndicatorWidget().contained(true);
    }

    /// Creates a loading indicator driven by {@code active}.
    public static M3LoadingIndicatorWidget controlled(ReadableBooleanSignal active) {
        return new M3LoadingIndicatorWidget().active(active);
    }

    /// Enables or disables the circular `primaryContainer` backdrop.
    public M3LoadingIndicatorWidget contained(boolean value) {
        checkMutation();
        if (contained != value) {
            contained = value;
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Sets the indicator diameter in dp (minimum `24dp`).
    public M3LoadingIndicatorWidget size(float dp) {
        checkMutation();
        if (!Float.isFinite(dp)) throw new IllegalArgumentException("Invalid indicator size: " + dp);
        sizeDp = Math.max(24f, dp);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets the morph sequence (requires at least 2 shapes).
    public M3LoadingIndicatorWidget shapes(List<M3LoadingShape> values) {
        checkMutation();
        Objects.requireNonNull(values, "values");
        if (values.size() < 2) throw new IllegalArgumentException("Loading indicator requires at least 2 shapes");
        shapes = List.copyOf(values);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets an optional explicit foreground shape color override.
    public M3LoadingIndicatorWidget indicatorColor(@Nullable Color value) {
        checkMutation();
        indicatorColor = value;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets an optional explicit circular container color override.
    public M3LoadingIndicatorWidget containerColor(@Nullable Color value) {
        checkMutation();
        containerColor = value;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Binds the reactive active signal controlling animation.
    public M3LoadingIndicatorWidget active(ReadableBooleanSignal signal) {
        checkMutation();
        active = Objects.requireNonNull(signal, "signal");
        if (isMounted()) markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns whether the indicator is contained inside a circular container.
    public boolean isContained() { return contained; }

    /// Returns the indicator diameter in dp.
    public float sizeDp() { return sizeDp; }

    /// Returns the active shape sequence.
    public @Unmodifiable List<M3LoadingShape> shapes() { return shapes; }

    /// Evaluates a morphed and rotated M3 Expressive polygon path centered at {@code (cx, cy)}.
    /// Reuses {@code scratch} (must have length at least {@link #MORPH_SCRATCH_LENGTH}) for zero per-frame allocations.
    public static org.glavo.oruto.scene.Path evalMorphPath(List<M3LoadingShape> shapes, long elapsedNanos,
                                                           boolean animate, float cx, float cy,
                                                           float shapeRadius, float extraAngleRad,
                                                           float[] scratch) {
        if (shapes.isEmpty()) {
            throw new IllegalArgumentException("shapes must not be empty");
        }
        float[] from;
        float[] to;
        float morphT;
        float angleRad;
        if (!animate || shapes.size() == 1) {
            from = M3MorphShapes.of(shapes.getFirst());
            to = from;
            morphT = 0f;
            angleRad = extraAngleRad;
        } else {
            long stepIndex = Math.max(0L, elapsedNanos) / STEP_NANOS;
            long stepElapsed = Math.max(0L, elapsedNanos) % STEP_NANOS;
            double seconds = stepElapsed * 1e-9;
            float rawSpring = MORPH_SPRING.evaluatePosition(0f, 1f, 0f, seconds);
            morphT = Math.clamp(rawSpring, -0.15f, 1.15f);
            int count = shapes.size();
            from = M3MorphShapes.of(shapes.get((int) (stepIndex % count)));
            to = M3MorphShapes.of(shapes.get((int) ((stepIndex + 1L) % count)));
            float stepFrac = stepElapsed / (float) STEP_NANOS;
            angleRad = extraAngleRad + (float) (stepIndex * (Math.PI * 0.75)
                    + stepFrac * (Math.PI * 0.25)
                    + morphT * (Math.PI * 0.5));
        }
        return M3MorphShapes.buildMorphedPath(
                from, to, morphT, cx, cy, shapeRadius,
                (float) Math.cos(angleRad), (float) Math.sin(angleRad), scratch);
    }

    /// Returns the current elapsed active animation time in nanoseconds.
    public long elapsedNanos() { return elapsedNanos; }

    /// Exposes progress-bar semantics.
    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.PROGRESS_BAR;
    }

    /// Registers the frame ticker and reactive active-state observer.
    @Override
    protected void onMount() {
        super.onMount();
        runtime().addTicker(mountScope(), this);
        watchPaint(() -> {
            active.get();
            environment().get(Environment.REDUCED_MOTION);
            environment().get(Environment.ANIMATIONS_ENABLED);
            if (!shouldAnimate()) {
                startNanos = 0L;
            }
        });
    }

    /// Resets timing origin on unmount.
    @Override
    protected void onUnmount() {
        startNanos = 0L;
        elapsedNanos = 0L;
        super.onUnmount();
    }

    /// Reports whether animation should run right now.
    private boolean shouldAnimate() {
        if (!isMounted() || !active.peek() || org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this)) return false;
        if (!animationsEnabled()) return false;
        var env = environment();
        if (Theme.from(env).motion() == ThemeMotion.REDUCED) return false;
        return Material3Tokens.from(env).motion() != Material3MotionScheme.REDUCED;
    }

    /// Reports active frame ticker status (strictly `false` when paused, disabled, or reduced motion).
    @Override
    public boolean isActive() {
        return shouldAnimate();
    }

    /// Advances morph progress using the monotonic frame clock with zero allocations.
    @Override
    public void tick(long frameTimeNanos) {
        if (!shouldAnimate()) {
            startNanos = 0L;
            return;
        }
        if (startNanos == 0L) {
            startNanos = frameTimeNanos;
            return;
        }
        long delta = Math.max(0L, frameTimeNanos - startNanos);
        startNanos = frameTimeNanos;
        elapsedNanos += delta;
        runtime().invalidateTickerOwner(this, DirtyDomain.PAINT);
    }

    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return sizeDp;
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var size = limits.constrain(new Size(sizeDp, sizeDp));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Draws the optional circular container and current morphed/rotated polygon path.
    @Override
    public void paintOverlay(Canvas canvas, Rect box) {
        if (box.isEmpty()) return;
        var tokens = Material3Tokens.from(environment());
        var colors = tokens.colors();
        boolean disabled = org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this);
        float dim = Math.min(box.width(), box.height());
        float cx = box.centerX();
        float cy = box.centerY();

        if (contained) {
            Color bg = disabled
                    ? M3StateLayer.overlayColor(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                    : (containerColor != null ? containerColor : colors.primaryContainer());
            canvas.fillCircle(cx, cy, dim * 0.5f, Brush.solid(bg));
        }

        Color fg = disabled
                ? M3StateLayer.overlayColor(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : (indicatorColor != null ? indicatorColor
                : (contained ? colors.onPrimaryContainer() : colors.primary()));

        float shapeRadius = dim * (contained ? (32f / 48f) : (38f / 48f)) * 0.5f;
        var path = evalMorphPath(shapes, elapsedNanos, shouldAnimate(), cx, cy, shapeRadius, 0f, scratch);
        canvas.fillPath(path, org.glavo.oruto.scene.FillRule.NON_ZERO, Brush.solid(fg));
    }
}
