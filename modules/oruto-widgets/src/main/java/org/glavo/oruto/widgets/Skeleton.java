package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.widgets.theme.ThemeMotion;
import org.glavo.oruto.base.geometry.Point;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Placeholder loading block with an optional shimmer animation that schedules zero frame wakeups
/// when disabled, unmounted, or under reduced-motion settings.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Skeleton extends SpectrumControl<Skeleton> implements FrameTicker {
    /// Passive behavior because skeleton placeholders are non-interactive.
    @NotNullByDefault
    private static final class Passive implements ControlBehavior<Skeleton> {}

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
    /// Normalized animation progress in `[0, 1)`.
    private float phase;
    /// Child effect scope owning the active `FrameTicker` registration, or null when idle.
    private @Nullable EffectScope tickerScope;

    /// Initializes a skeleton placeholder.
    private Skeleton(SkeletonShape shape, float width, float height, float radius, float widthFraction) {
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
    public static Skeleton rect(float width, float height) {
        return new Skeleton(SkeletonShape.RECT, positive(width), positive(height), 0f, 1f);
    }

    /// Creates a rounded rectangular placeholder.
    public static Skeleton rounded(float width, float height, float radius) {
        return new Skeleton(SkeletonShape.ROUNDED, positive(width), positive(height), Math.max(0f, radius), 1f);
    }

    /// Creates a circular placeholder.
    public static Skeleton circle(float diameter) {
        float d = positive(diameter);
        return new Skeleton(SkeletonShape.CIRCLE, d, d, d * 0.5f, 1f);
    }

    /// Creates a single text-height rounded bar occupying `widthFraction` (`0 < f <= 1`) of available inline space.
    public static Skeleton textLine(float widthFraction) {
        if (!(widthFraction > 0f && widthFraction <= 1f) || !Float.isFinite(widthFraction)) {
            throw new IllegalArgumentException("widthFraction must be in (0, 1]");
        }
        return new Skeleton(SkeletonShape.TEXT, 180f, 14f, 4f, widthFraction);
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
        return Flex.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.START)
                .children(bars);
    }

    /// Validates strictly positive finite dimensions.
    private static float positive(float value) {
        if (!(value > 0f) || !Float.isFinite(value)) throw new IllegalArgumentException("Expected positive dimension");
        return value;
    }

    /// Changes the placeholder silhouette.
    public Skeleton shape(SkeletonShape value) {
        checkMutation();
        shape = Objects.requireNonNull(value);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Changes the corner radius for rounded placeholders.
    public Skeleton radius(float value) {
        checkMutation();
        radius = Math.max(0f, value);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Enables or disables shimmer animation. Disabling immediately releases any active frame ticker.
    public Skeleton animated(boolean enabled) {
        checkMutation();
        if (animated != enabled) {
            animated = enabled;
            if (isMounted()) syncTicker();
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

    /// Whether shimmer frames should currently be requested.
    private boolean shouldAnimate() {
        return animated
                && isMounted()
                && !isEffectivelyDisabled()
                && !environment().get(Environment.REDUCED_MOTION)
                && org.glavo.oruto.widgets.theme.Theme.from(environment()).motion() != ThemeMotion.REDUCED;
    }

    /// Registers or disposes the frame ticker subscription so idle skeletons cause zero wakeups.
    private void syncTicker() {
        boolean want = shouldAnimate();
        if (want && tickerScope == null) {
            var child = mountScope().childScope();
            tickerScope = child;
            runtime().addTicker(child, this);
        } else if (!want && tickerScope != null) {
            tickerScope.close();
            tickerScope = null;
        }
    }

    /// Subscribes ticker management reactively to theme and reduced-motion changes.
    @Override protected void onMount() {
        super.onMount();
        mountScope().effect(() -> {
            environment().get(Environment.REDUCED_MOTION);
            theme();
            syncTicker();
        });
    }

    /// Releases any retained frame ticker registration immediately on unmount.
    @Override protected void onUnmount() {
        if (tickerScope != null) {
            tickerScope.close();
            tickerScope = null;
        }
        super.onUnmount();
    }

    /// Exposes busy progress role for assistive clients.
    @Override public SemanticRole semanticRole() {
        return SemanticRole.PROGRESS_BAR;
    }

    /// Stops frame requests whenever disabled, reduced-motion, or detached.
    @Override public boolean isActive() {
        return shouldAnimate();
    }

    /// Advances the shimmer sweep and schedules repaint.
    @Override public void tick(long frameTimeNanos) {
        phase = Math.floorMod(frameTimeNanos, CYCLE_NANOS) / (float) CYCLE_NANOS;
        runtime().scheduleAfterCommit(() -> markDirty(DirtyDomain.PAINT));
    }

    /// Renders either a calm static fill or a smooth sweeping shimmer gradient.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<Skeleton> {
        /// Measures explicit geometry or proportional text-line width.
        @Override public LayoutMetrics measure(Skeleton c, LayoutContext cx, BoxConstraints limits) {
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
        @Override public void paint(Skeleton c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            float r = switch (c.shape) {
                case RECT -> 0f;
                case CIRCLE -> Math.min(box.width(), box.height()) * 0.5f;
                case ROUNDED, TEXT -> Math.min(c.radius, Math.min(box.width(), box.height()) * 0.5f);
            };
            var outline = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), r);
            if (!c.shouldAnimate()) {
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
    }
}
