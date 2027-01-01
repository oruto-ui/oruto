package org.glavo.oruto.core.widgets;

import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.ContentClipHost;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.ClipShape;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.PathClip;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Clips its single child to an arbitrary vector {@link Path} in both rendering and pointer hit testing.
@NotNullByDefault
public final class ClipPathWidget extends ContainerWidget implements ContentClipHost {
    /// Local shape builder evaluated in `(0, 0, width, height)`.
    private Function<Rect, Path> shapeBuilder;
    /// Fill rule applied to both visual clipping and hit containment.
    private FillRule fillRule = FillRule.NON_ZERO;
    /// Whether pointer hit testing enforces the exact path silhouette.
    private boolean clipHitTest = true;
    /// Cached local path keyed on `(cachedWidth, cachedHeight)` to avoid per-frame allocations.
    private float cachedWidth = Float.NaN;
    private float cachedHeight = Float.NaN;
    private @Nullable Path cachedLocalPath;
    /// Cached local-space clip matching {@code cachedLocalPath} and {@code fillRule}.
    private @Nullable PathClip cachedLocalClip;
    /// Cached world-translated clip matching the last resolved bounds origin.
    private float cachedWorldX = Float.NaN;
    private float cachedWorldY = Float.NaN;
    private @Nullable PathClip cachedWorldClip;

    /// Creates a path-clipping container around {@code child}.
    private ClipPathWidget(Function<Rect, Path> shapeBuilder, @Nullable WidgetSource child) {
        this.shapeBuilder = Objects.requireNonNull(shapeBuilder, "shapeBuilder");
        if (child != null) super.children(child);
    }

    /// Creates a path-clipping container around {@code child}.
    public static ClipPathWidget of(Function<Rect, Path> shapeBuilder, WidgetSource child) {
        return new ClipPathWidget(shapeBuilder, Objects.requireNonNull(child, "child"));
    }

    /// Creates a path-clipping container with no initial child.
    public static ClipPathWidget create(Function<Rect, Path> shapeBuilder) {
        return new ClipPathWidget(shapeBuilder, null);
    }

    /// Replaces the shape builder and invalidates the cached path.
    public ClipPathWidget shape(Function<Rect, Path> builder) {
        checkMutation();
        shapeBuilder = Objects.requireNonNull(builder, "builder");
        invalidateCache();
        markHitGeometryDirty();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets the fill rule applied to visual clipping and exact hit testing.
    public ClipPathWidget fillRule(FillRule value) {
        checkMutation();
        Objects.requireNonNull(value, "value");
        if (fillRule != value) {
            fillRule = value;
            cachedLocalClip = null;
            cachedWorldClip = null;
            markHitGeometryDirty();
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Returns the active fill rule.
    public FillRule fillRule() {
        return fillRule;
    }

    /// Configures whether pointer hit testing enforces the clipped silhouette (default {@code true}).
    public ClipPathWidget clipHitTest(boolean enabled) {
        checkMutation();
        if (clipHitTest != enabled) {
            clipHitTest = enabled;
            markHitGeometryDirty();
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    @Override
    public boolean clipsContentHitTest() {
        return clipHitTest;
    }

    private void invalidateCache() {
        cachedWidth = Float.NaN;
        cachedHeight = Float.NaN;
        cachedLocalPath = null;
        cachedLocalClip = null;
        cachedWorldX = Float.NaN;
        cachedWorldY = Float.NaN;
        cachedWorldClip = null;
    }

    /// Resolves and caches the local or world-space {@link PathClip} for {@code worldBounds}.
    @Override
    public @Nullable ClipShape resolveContentClip(Rect worldBounds, float scale) {
        if (worldBounds.isEmpty()) return null;
        float w = worldBounds.width(), h = worldBounds.height();
        if (cachedLocalPath == null || cachedWidth != w || cachedHeight != h) {
            cachedLocalPath = Objects.requireNonNull(shapeBuilder.apply(new Rect(0f, 0f, w, h)), "shape");
            cachedWidth = w;
            cachedHeight = h;
            cachedLocalClip = null;
            cachedWorldClip = null;
        }
        float x = worldBounds.x(), y = worldBounds.y();
        // Keep a dedicated local slot so SceneProjector (origin 0,0) and HitTestSnapshot (world origin)
        // never evict each other inside scroll viewports.
        if (x == 0f && y == 0f) {
            if (cachedLocalClip == null) {
                cachedLocalClip = new PathClip(cachedLocalPath, fillRule);
            }
            return cachedLocalClip;
        }
        if (cachedWorldClip == null || cachedWorldX != x || cachedWorldY != y) {
            cachedWorldClip = new PathClip(cachedLocalPath.transformed(Affine.translate(x, y)), fillRule);
            cachedWorldX = x;
            cachedWorldY = y;
        }
        return cachedWorldClip;
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        if (children().isEmpty()) {
            return LayoutMetrics.of(limits.minWidth(), limits.minHeight());
        }
        var child = children().getFirst();
        var m = cx.layout(child, limits, cx.parentUsesBaseline());
        cx.place(child, 0f, 0f);
        return m;
    }

    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return children().isEmpty() ? 0f : cx.intrinsic(children().getFirst());
    }
}
