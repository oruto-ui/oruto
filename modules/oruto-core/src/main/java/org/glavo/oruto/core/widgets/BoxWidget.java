package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.ContentClipHost;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.scene.ClipShape;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.MeshGradient;
import org.glavo.oruto.scene.NinePatch;
import org.glavo.oruto.scene.RectClip;
import org.glavo.oruto.scene.RoundedRectClip;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A single-child decoration. Explicit dimensions include padding and border.
@NotNullByDefault
public final class BoxWidget extends ContainerWidget implements ContentClipHost {
    /// Explicit lens override, independent of the local style sheet.
    private @Nullable org.glavo.oruto.scene.OpticalGlassSpec glass;

    /// Sets a backdrop lens or returns to the styled value.
    public BoxWidget opticalGlass(@Nullable org.glavo.oruto.scene.OpticalGlassSpec spec) {
        checkMutation();
        glass = spec;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Effective backdrop lens.
    public @Nullable org.glavo.oruto.scene.OpticalGlassSpec opticalGlass() {
        return glass != null ? glass : presented(StyleKey.OPTICAL_GLASS).orElse(null);
    }

    /// Optional 9-patch background rendered above background fills and below borders and children.
    private @Nullable NinePatch ninePatchBackground;
    /// Sampling filter for {@link #ninePatchBackground}.
    private ImageSampling ninePatchSampling = ImageSampling.LINEAR;

    /// Attaches or clears a 9-patch background using linear filtering.
    public BoxWidget ninePatchBackground(@Nullable NinePatch patch) {
        return ninePatchBackground(patch, ImageSampling.LINEAR);
    }

    /// Attaches or clears a 9-patch background with an explicit sampling filter.
    public BoxWidget ninePatchBackground(@Nullable NinePatch patch, ImageSampling sampling) {
        checkMutation();
        Objects.requireNonNull(sampling, "sampling");
        if (!Objects.equals(ninePatchBackground, patch) || ninePatchSampling != sampling) {
            ninePatchBackground = patch;
            ninePatchSampling = sampling;
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Returns the active 9-patch background specification, or `null` when unset.
    public @Nullable NinePatch ninePatchBackground() {
        return ninePatchBackground;
    }

    /// Returns the sampling filter applied to {@link #ninePatchBackground()}.
    public ImageSampling ninePatchSampling() {
        return ninePatchSampling;
    }

    /// Optional mesh gradient background rendered inside the box's rounded outline.
    private @Nullable MeshGradient meshGradientBackground;

    /// Attaches or clears a {@link MeshGradient} background clipped to this box's corner radii.
    public BoxWidget meshGradientBackground(@Nullable MeshGradient gradient) {
        checkMutation();
        if (!Objects.equals(meshGradientBackground, gradient)) {
            meshGradientBackground = gradient;
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Returns the active {@link MeshGradient} background, or {@code null} when unset.
    public @Nullable MeshGradient meshGradientBackground() {
        return meshGradientBackground;
    }

    /// Whether this box derives its corner radii concentrically from {@link Environment#CONTAINER_CORNER_RADII}.
    private boolean concentricCorners;
    /// Optional fallback corner radii used when no ancestor provides {@link Environment#CONTAINER_CORNER_RADII}.
    private @Nullable CornerRadii concentricFallback;
    /// Last deflated corner radii propagated to immediate descendants.
    private @Nullable CornerRadii lastPropagatedRadii;

    /// Enables or disables concentric corner radius inheritance.
    public BoxWidget concentricCorners(boolean enabled) {
        checkMutation();
        if (concentricCorners != enabled) {
            concentricCorners = enabled;
            markDirty(DirtyDomain.PAINT);
            syncChildCornerRadii();
        }
        return this;
    }

    /// Enables concentric corner radius inheritance with a fallback radius when no container ancestor provides one.
    public BoxWidget concentricCorners(float fallbackRadius) {
        return concentricCorners(CornerRadii.all(fallbackRadius));
    }

    /// Enables concentric corner radius inheritance with fallback radii when no container ancestor provides them.
    public BoxWidget concentricCorners(CornerRadii fallback) {
        checkMutation();
        Objects.requireNonNull(fallback, "fallback");
        concentricCorners = true;
        concentricFallback = fallback;
        markDirty(DirtyDomain.PAINT);
        syncChildCornerRadii();
        return this;
    }

    /// Reports whether this box inherits concentric corner radii from its enclosing container.
    public boolean usesConcentricCorners() {
        return concentricCorners;
    }

    /// Resolves effective outer corner radii for this box at {@code scale}.
    public CornerRadii resolvedCornerRadii(float scale) {
        if (concentricCorners) {
            @Nullable CornerRadii outer = environment().get(Environment.CONTAINER_CORNER_RADII);
            if (outer != null) return outer;
            return concentricFallback != null ? concentricFallback : presented(StyleKey.CORNER_RADII);
        }
        return presented(StyleKey.CORNER_RADII);
    }

    /// Computes deflated inner corner radii propagated to child widgets, or null when unrounded.
    private @Nullable CornerRadii computeInnerCornerRadii() {
        float scale = environment().get(Environment.RENDER_SCALE);
        CornerRadii own = resolvedCornerRadii(scale);
        @Nullable CornerRadii inherited = environment().get(Environment.CONTAINER_CORNER_RADII);
        if (own.isZero() && inherited == null) return null;
        float bw = borderWidth().toLogical(scale);
        float padX = bw + presented(StyleKey.PADDING_INLINE);
        float padY = bw + presented(StyleKey.PADDING_BLOCK);
        return own.inset(padX, padY);
    }

    /// Propagates updated deflated corner radii into mounted descendants when changed.
    private void syncChildCornerRadii() {
        if (!isMounted() || children().isEmpty()) return;
        @Nullable CornerRadii next = computeInnerCornerRadii();
        if (!Objects.equals(lastPropagatedRadii, next)) {
            lastPropagatedRadii = next;
            if (runtime().currentPhase() == CommitPhase.REACTIVE_PROPAGATION) {
                // Defer environment revision bump past reactive propagation to avoid phase violations.
                var guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    if (guard.isAlive()) refreshChildEnvironment();
                });
            } else {
                refreshChildEnvironment();
            }
        }
    }

    /// Derives child environment containing deflated {@link Environment#CONTAINER_CORNER_RADII}.
    @Override
    protected Environment childEnvironment() {
        var env = environment();
        float scale = env.get(Environment.RENDER_SCALE);
        CornerRadii own = resolvedCornerRadii(scale);
        @Nullable CornerRadii inherited = env.get(Environment.CONTAINER_CORNER_RADII);
        if (own.isZero() && inherited == null) {
            lastPropagatedRadii = null;
            return env;
        }
        float bw = borderWidth().toLogical(scale);
        float padX = bw + presented(StyleKey.PADDING_INLINE);
        float padY = bw + presented(StyleKey.PADDING_BLOCK);
        CornerRadii inner = own.inset(padX, padY);
        lastPropagatedRadii = inner;
        return env.with(Environment.CONTAINER_CORNER_RADII, inner);
    }

    /// Preferred logical width or NaN for content sizing.
    private float width = Float.NaN;
    /// Preferred logical height or NaN for content sizing.
    private float height = Float.NaN;
    /// Optional minimum logical outer width or NaN when unset.
    private float minWidth = Float.NaN;
    /// Optional maximum logical outer width or NaN when unset.
    private float maxWidth = Float.NaN;
    /// Optional minimum logical outer height or NaN when unset.
    private float minHeight = Float.NaN;
    /// Optional maximum logical outer height or NaN when unset.
    private float maxHeight = Float.NaN;
    /// Optional override of the styled logical border.
    private @Nullable BorderWidth border;
    /// Whether the child is clipped to this box's rounded outline.
    private boolean clip;

    /// Creates an empty content-sized box.
    public BoxWidget() {}

    /// Creates an empty content-sized box.
    public static BoxWidget create() {
        return new BoxWidget();
    }

    /// Rejects invalid explicit extents.
    private static float extent(float value) {
        if (!Float.isFinite(value) || value < 0) throw new IllegalArgumentException("Invalid box extent");
        return value;
    }

    /// Accepts a nonnegative finite bound or {@code Float.NaN} to unset.
    private static float optionalBound(float value) {
        if (Float.isNaN(value)) return Float.NaN;
        if (!Float.isFinite(value) || value < 0) throw new IllegalArgumentException("Invalid box constraint bound");
        return value;
    }

    /// Sets the preferred outer width.
    public BoxWidget width(float value) {
        checkMutation();
        width = extent(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the preferred outer height.
    public BoxWidget height(float value) {
        checkMutation();
        height = extent(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets both preferred outer extents.
    public BoxWidget size(float width, float height) {
        extent(height);
        return width(width).height(height);
    }

    /// Sets the optional minimum logical outer width (`Float.NaN` unsets).
    public BoxWidget minWidth(float value) {
        checkMutation();
        minWidth = optionalBound(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the optional maximum logical outer width (`Float.NaN` unsets).
    public BoxWidget maxWidth(float value) {
        checkMutation();
        maxWidth = optionalBound(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the optional minimum logical outer height (`Float.NaN` unsets).
    public BoxWidget minHeight(float value) {
        checkMutation();
        minHeight = optionalBound(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the optional maximum logical outer height (`Float.NaN` unsets).
    public BoxWidget maxHeight(float value) {
        checkMutation();
        maxHeight = optionalBound(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Configures all four optional outer range bounds atomically (`Float.NaN` unsets an axis bound).
    public BoxWidget constraints(float minW, float maxW, float minH, float maxH) {
        checkMutation();
        minWidth = optionalBound(minW);
        maxWidth = optionalBound(maxW);
        minHeight = optionalBound(minH);
        maxHeight = optionalBound(maxH);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Overrides the styled border with a logical or physical width.
    public BoxWidget borderWidth(BorderWidth width) {
        checkMutation();
        border = Objects.requireNonNull(width);
        markDirty(DirtyDomain.LAYOUT);
        syncChildCornerRadii();
        return this;
    }

    /// Resolves the explicit override before the presented style.
    public BorderWidth borderWidth() {
        return border != null ? border : BorderWidth.dp(presented(StyleKey.BORDER_WIDTH));
    }

    /// Enables clipping of the child without clipping the exterior shadow.
    public BoxWidget clipContent(boolean value) {
        checkMutation();
        if (clip != value) {
            clip = value;
            markHitGeometryDirty();
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Whether the child is clipped.
    public boolean clipContent() {
        return clip;
    }

    /// Resolves the inner clip shape inside the box border and rounded corners when {@link #clipContent()} is enabled.
    @Override
    public @Nullable ClipShape resolveContentClip(Rect worldBounds, float scale) {
        if (!clip || children().isEmpty()) return null;
        float bw = borderWidth().toLogical(scale);
        var inner = bw > 0 ? worldBounds.inset(bw, bw) : worldBounds;
        var r = RoundedRect.of(worldBounds, resolvedCornerRadii(scale)).normalizedRadii();
        var radii = bw > 0 ? new CornerRadii(
                Math.max(0, r.topLeft() - bw),
                Math.max(0, r.topRight() - bw),
                Math.max(0, r.bottomRight() - bw),
                Math.max(0, r.bottomLeft() - bw)) : r;
        return radii.isZero() ? new RectClip(inner) : new RoundedRectClip(RoundedRect.of(inner, radii));
    }

    /// Records the box decoration directly into its base display list.
    @Override
    public Consumer<org.glavo.oruto.scene.Canvas> recordPrimaryPaint(Rect localArea, float scale, boolean ePaper) {
        boolean leaf = children().isEmpty();
        return org.glavo.oruto.core.internal.PrimaryPainters.decoration(
                RoundedRect.of(localArea, resolvedCornerRadii(scale)),
                ePaper || !environment().get(Environment.TRANSPARENCY_ENABLED) ? null : opticalGlass(),
                ePaper ? org.glavo.oruto.core.internal.PrimaryPainters.NO_SHADOW : presented(StyleKey.SHADOW),
                presented(StyleKey.BACKGROUND),
                ninePatchBackground(),
                ninePatchSampling(),
                meshGradientBackground(),
                leaf ? borderWidth().toLogical(scale) : 0f,
                presented(StyleKey.BORDER_COLOR),
                leaf);
    }

    /// Enforces single-child capacity when receiving moved content.
    @Override
    public void validateMovedChild(org.glavo.oruto.core.component.Widget child) {
        if (!children().isEmpty()) {
            throw new IllegalArgumentException("A box accepts only one child");
        }
    }

    /// Materializes and replaces the sole child from a {@link org.glavo.oruto.core.component.WidgetSource}.
    public BoxWidget child(org.glavo.oruto.core.component.WidgetSource source) {
        return children(source.materialize());
    }

    /// Materializes and replaces direct children from {@link org.glavo.oruto.core.component.WidgetSource}s.
    @Override
    public BoxWidget children(org.glavo.oruto.core.component.WidgetSource... sources) {
        if (sources.length > 1) throw new IllegalArgumentException("A box accepts only one child");
        super.children(sources);
        return this;
    }

    /// Installs local declarations.
    @Override
    public BoxWidget style(Consumer<StyleBuilder> configurer) {
        super.style(configurer);
        return this;
    }

    /// Installs a reusable sheet.
    @Override
    public BoxWidget style(StyleSheet sheet) {
        super.style(sheet);
        return this;
    }

    /// Tightens explicit dimensions and optional min/max bounds within the parent's range.
    private BoxConstraints outer(BoxConstraints limits) {
        float minW = limits.minWidth();
        float maxW = limits.maxWidth();
        if (!Float.isNaN(width)) {
            float w = Math.clamp(width, minW, maxW);
            minW = maxW = w;
        } else {
            if (!Float.isNaN(minWidth)) minW = Math.clamp(minWidth, minW, maxW);
            if (!Float.isNaN(maxWidth)) maxW = Math.clamp(maxWidth, minW, maxW);
        }
        float minH = limits.minHeight();
        float maxH = limits.maxHeight();
        if (!Float.isNaN(height)) {
            float h = Math.clamp(height, minH, maxH);
            minH = maxH = h;
        } else {
            if (!Float.isNaN(minHeight)) minH = Math.clamp(minHeight, minH, maxH);
            if (!Float.isNaN(maxHeight)) maxH = Math.clamp(maxHeight, minH, maxH);
        }
        return new BoxConstraints(minW, maxW, minH, maxH);
    }

    /// One side of the logical padding, including the entire stroke.
    private float inset(boolean inline, float scale) {
        return borderWidth().toLogical(scale) + presented(inline ? StyleKey.PADDING_INLINE : StyleKey.PADDING_BLOCK);
    }

    /// Measures content once and translates both baselines through the decoration.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        var limits = outer(constraints);
        boolean vertical = cx.writingMode().isVertical();
        float x = inset(!vertical, cx.scaleFactor());
        float y = inset(vertical, cx.scaleFactor());
        var childMetrics = LayoutMetrics.of(0, 0);
        if (!children().isEmpty()) {
            var child = children().getFirst();
            childMetrics = cx.layout(child, limits.deflate(2 * x, 2 * y), cx.parentUsesBaseline());
            cx.place(child, x, y);
        }
        var size = limits.constrain(new Size(childMetrics.width() + 2 * x, childMetrics.height() + 2 * y));
        return new LayoutMetrics(size.width(), size.height(),
                y + childMetrics.alphabeticBaseline(), x + childMetrics.centralBaseline());
    }

    /// Explicit outer dimensions take precedence; optional min/max bounds clamp natural content size.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        boolean horizontal = inline != cx.writingMode().isVertical();
        float requested = horizontal ? width : height;
        if (!Float.isNaN(requested)) return requested;
        float natural = 2 * inset(inline, cx.scaleFactor()) + (children().isEmpty() ? 0 : cx.intrinsic(children().getFirst()));
        float lo = horizontal ? minWidth : minHeight;
        float hi = horizontal ? maxWidth : maxHeight;
        if (!Float.isNaN(lo)) natural = Math.max(lo, natural);
        if (!Float.isNaN(hi)) natural = Math.min(hi, Math.max(Float.isNaN(lo) ? 0f : lo, natural));
        return natural;
    }

    /// A present child can shift its baseline inside a fixed outer extent.
    @Override
    public boolean exportsDynamicBaseline() {
        return !children().isEmpty();
    }
}
