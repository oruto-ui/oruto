package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.CompositionSubLayer;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.composition.CompositionCurve;
import org.glavo.oruto.scene.composition.CompositionRepeat;
import org.glavo.oruto.scene.composition.CompositionSlot;
import org.glavo.oruto.scene.composition.MotionClipTrack;
import org.glavo.oruto.scene.composition.MotionTransformTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.glavo.oruto.theme.ThemeMotion;
import org.glavo.oruto.base.geometry.Point;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Placeholder loading block with an optional shimmer animation that schedules zero frame wakeups
/// when disabled, unmounted, or under reduced-motion settings.
@NotNullByDefault
public final class SkeletonWidget extends ThemedControl<SkeletonWidget> implements FrameTicker {
    /// Passive behavior because skeleton placeholders are non-interactive.
    @NotNullByDefault
    private static final class Passive implements ControlBehavior<SkeletonWidget> {}

    /// Shimmer cycle duration in nanoseconds (1.6 seconds).
    private static final long CYCLE_NANOS = 1_600_000_000L;

    /// Preferred logical width (ignored when `shape == TEXT`).
    private float width;
    /// Preferred logical height.
    private float height;
    /// Fraction `(0, 1]` of available inline width used when `shape == TEXT`.
    private float widthFraction = 1f;
    /// Corner radius used when `shape == ROUNDED`.
    private float radius = 6f;
    /// Placeholder silhouette.
    private SkeletonShape shape;
    /// Whether shimmer animation is enabled when motion is permitted.
    private boolean animated = true;
    /// Normalized animation progress in `[0, 1)` for fallback skins.
    private float phase;
    /// Stable compositor translation slot for the sweeping shimmer highlight.
    private long shimmerSlot;
    /// Stable compositor clip slot matching the skeleton silhouette.
    private long clipSlot;
    /// Origin retained across unrelated commits while shimmer runs.
    private long shimmerStartNanos;
    /// Whether the last projection enabled independent shimmer composition.
    private boolean shimmering;

    /// Initializes a skeleton placeholder.
    private SkeletonWidget(SkeletonShape shape, float width, float height, float radius, float widthFraction) {
        super(new Passive(), new Skin());
        this.shape = Objects.requireNonNull(shape);
        this.width = width;
        this.height = height;
        this.radius = radius;
        this.widthFraction = widthFraction;
        focusable(false);
        touchSlopEnabled(false);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
    }

    /// Creates a sharp rectangular placeholder.
    public static SkeletonWidget rect(float width, float height) {
        return new SkeletonWidget(SkeletonShape.RECT, positive(width), positive(height), 0f, 1f);
    }

    /// Creates a rounded rectangular placeholder.
    public static SkeletonWidget rounded(float width, float height, float radius) {
        return new SkeletonWidget(SkeletonShape.ROUNDED, positive(width), positive(height), Math.max(0f, radius), 1f);
    }

    /// Creates a circular placeholder.
    public static SkeletonWidget circle(float diameter) {
        float d = positive(diameter);
        return new SkeletonWidget(SkeletonShape.CIRCLE, d, d, d * 0.5f, 1f);
    }

    /// Creates a single text-height rounded bar occupying `widthFraction` (`0 < f <= 1`) of available inline space.
    public static SkeletonWidget textLine(float widthFraction) {
        if (!(widthFraction > 0f && widthFraction <= 1f) || !Float.isFinite(widthFraction)) {
            throw new IllegalArgumentException("widthFraction must be in (0, 1]");
        }
        return new SkeletonWidget(SkeletonShape.TEXT, 180f, 14f, 4f, widthFraction);
    }

    /// Creates a multi-line animated text placeholder stack (`lines >= 1`), narrowing the last line to 68% when `lines >= 2`.
    public static Widget text(int lines) {
        return text(lines, true);
    }

    /// Creates a multi-line text placeholder stack with explicit animation toggle.
    public static Widget text(int lines, boolean animated) {
        if (lines < 1) throw new IllegalArgumentException("lines must be >= 1");
        var bars = new Widget[lines];
        for (int i = 0; i < lines; i++) {
            float fraction = (lines >= 2 && i == lines - 1) ? 0.68f : 1f;
            bars[i] = textLine(fraction).animated(animated);
        }
        return FlexWidget.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.START)
                .children(bars);
    }

    /// Validates strictly positive finite dimensions.
    private static float positive(float value) {
        if (!(value > 0f) || !Float.isFinite(value)) throw new IllegalArgumentException("Expected positive dimension");
        return value;
    }

    /// Changes the placeholder silhouette.
    public SkeletonWidget shape(SkeletonShape value) {
        checkMutation();
        shape = Objects.requireNonNull(value);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Changes the corner radius for rounded placeholders.
    public SkeletonWidget radius(float value) {
        checkMutation();
        radius = Math.max(0f, value);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Enables or disables shimmer animation.
    public SkeletonWidget animated(boolean enabled) {
        checkMutation();
        if (animated != enabled) {
            animated = enabled;
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Returns whether animation is requested.
    public boolean isAnimated() {
        return animated;
    }

    /// Returns the fraction used for `TEXT` shape width.
    public float widthFraction() {
        return widthFraction;
    }

    /// Current normalized shimmer progress for fallback skins.
    public float phase() {
        return usesIndependentComposition() ? 0f : phase;
    }

    /// Whether shimmer frames should currently be requested.
    private boolean shouldAnimate() {
        return animated
                && isMounted()
                && !isEffectivelyDisabled()
                && !environment().get(Environment.REDUCED_MOTION)
                && org.glavo.oruto.theme.Theme.from(environment()).motion() != ThemeMotion.REDUCED;
    }

    /// Whether the active skin drives the shimmer sweep via {@code compositionSubLayers}.
    boolean usesIndependentComposition() {
        return shouldAnimate() && (skin() instanceof Skin || skin() instanceof IndependentCompositionSkin);
    }

    /// Clears the retained cycle start whenever independent shimmer stops.
    @Override protected @Nullable CompositionBinding compositionBinding(Rect bounds, long nowNanos) {
        if (!usesIndependentComposition()) shimmering = false;
        return null;
    }

    /// Shimmer animation never moves an input target.
    @Override public boolean hasDynamicHitGeometry() {
        return false;
    }

    /// Builds a looping translation clipped to the parent-space rounded skeleton silhouette.
    private CompositionBinding shimmerBinding(Rect bounds, float cornerRadius, float band, long nowNanos) {
        if (!shimmering) {
            shimmerStartNanos = nowNanos;
            shimmering = true;
        }
        var clip = new MotionClipTrack(clipSlot,
                new ScalarMotion.Constant(bounds.x()),
                new ScalarMotion.Constant(bounds.y()),
                new ScalarMotion.Constant(bounds.maxX()),
                new ScalarMotion.Constant(bounds.maxY()),
                new ScalarMotion.Constant(cornerRadius));
        var slide = MotionTransformTrack.translation(shimmerSlot,
                new ScalarMotion.Tween(-band, bounds.width() + band, shimmerStartNanos, CYCLE_NANOS,
                        new CompositionCurve.Linear(), CompositionRepeat.LOOP),
                new ScalarMotion.Constant(0f));
        return new CompositionBinding(slide, null, clip);
    }

    /// Subscribes reactive paint invalidation to theme and reduced-motion changes.
    @Override protected void onMount() {
        super.onMount();
        shimmerSlot = CompositionSlot.allocate().id();
        clipSlot = CompositionSlot.allocate().id();
        shimmering = false;
        boolean[] lastAnimating = {shouldAnimate()};
        watchPaintChange(() -> {
            boolean next = shouldAnimate();
            if (next == lastAnimating[0]) return false;
            lastAnimating[0] = next;
            return true;
        });
        runtime().addTicker(mountScope(), this);
    }

    /// Exposes busy progress role for assistive clients.
    @Override public SemanticRole semanticRole() {
        return SemanticRole.PROGRESS_BAR;
    }

    /// Stops frame requests whenever disabled, reduced-motion, detached, or offloaded to composition.
    @Override public boolean isActive() {
        return shouldAnimate() && !usesIndependentComposition();
    }

    /// Advances the shimmer sweep and schedules repaint.
    @Override public void tick(long frameTimeNanos) {
        phase = Math.floorMod(frameTimeNanos, CYCLE_NANOS) / (float) CYCLE_NANOS;
        runtime().scheduleAfterCommit(() -> markDirty(DirtyDomain.PAINT));
    }

    /// Renders either a calm static fill or a smooth sweeping shimmer gradient.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<SkeletonWidget>, IndependentCompositionSkin {
        /// Computes the clamped corner radius for the active placeholder silhouette.
        private static float cornerRadius(SkeletonWidget c, Rect box) {
            return switch (c.shape) {
                case RECT -> 0f;
                case CIRCLE -> Math.min(box.width(), box.height()) * 0.5f;
                case ROUNDED, TEXT -> Math.min(c.radius, Math.min(box.width(), box.height()) * 0.5f);
            };
        }

        /// Measures explicit geometry or proportional text-line width.
        @Override public LayoutMetrics measure(SkeletonWidget c, LayoutContext cx, BoxConstraints limits) {
            if (c.shape == SkeletonShape.TEXT) {
                var mode = cx.writingMode();
                float maxInline = limits.maxInline(mode);
                float baseInline = Float.isFinite(maxInline) ? maxInline : c.width;
                float inline = Math.max(1f, baseInline * c.widthFraction);
                float block = c.height;
                var size = limits.constrain(mode.isVertical() ? new Size(block, inline) : new Size(inline, block));
                return LayoutMetrics.of(size.width(), size.height());
            }
            var size = limits.constrain(new Size(c.width, c.height));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Paints the rounded/circular/rect placeholder with static or shimmering brush.
        @Override public void paint(SkeletonWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            var outline = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), cornerRadius(c, box));
            if (!c.shouldAnimate() || (c.skin() == this && c.usesIndependentComposition())) {
                canvas.fillRoundedRect(outline, Brush.solid(p.surfaceSubtle()));
                return;
            }
            Color base = p.surfaceSubtle();
            Color highlight = p.surfaceActive();
            float sweepX = box.x() + (c.phase * 2.2f - 0.6f) * box.width();
            float band = Math.max(24f, box.width() * 0.45f);
            var shimmer = Gradient.linear(
                    new Point(sweepX - band, box.y()),
                    new Point(sweepX + band, box.maxY() * 0.25f + box.y() * 0.75f),
                    List.of(new ColorStop(0f, base), new ColorStop(0.5f, highlight), new ColorStop(1f, base)),
                    GradientSpread.CLAMP,
                    GradientInterpolation.SRGB);
            canvas.fillRoundedRect(outline, shimmer);
        }

        /// Lifts the sweeping shimmer highlight onto a silhouette-clipped compositor layer.
        @Override public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
                SkeletonWidget c, Rect bounds, float scale, long nowNanos) {
            if (bounds.isEmpty() || !c.usesIndependentComposition()) return List.of();
            var local = new Rect(0, 0, bounds.width(), bounds.height());
            float r = cornerRadius(c, local);
            float band = Math.max(24f, local.width() * 0.45f);
            Color highlight = c.theme().palette().surfaceActive();
            Color edge = new Color(highlight.space(), highlight.c0(), highlight.c1(), highlight.c2(), 0f);
            var shimmer = Gradient.linear(
                    new Point(-band, 0f),
                    new Point(band, local.height() * 0.25f),
                    List.of(new ColorStop(0f, edge), new ColorStop(0.5f, highlight), new ColorStop(1f, edge)),
                    GradientSpread.CLAMP,
                    GradientInterpolation.SRGB);
            var bandRect = new Rect(-band, 0f, band * 2f, local.height());
            return List.of(new CompositionSubLayer(1,
                    canvas -> canvas.fillRect(bandRect, shimmer),
                    c.shimmerBinding(bounds, r, band, nowNanos)));
        }
    }
}
