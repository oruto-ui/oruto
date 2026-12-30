package org.glavo.oruto.canvas;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Retained free-coordinate 2D graphics item hosted in a {@link CanvasScene}.
@NotNullByDefault
public abstract class CanvasItem {
    /// Stable unique business identifier.
    private final String id;
    /// Scene-space anchor position.
    private Point position = Point.ZERO;
    /// Item rotation in radians.
    private float rotationRadians;
    /// Horizontal scale factor.
    private float scaleX = 1f;
    /// Vertical scale factor.
    private float scaleY = 1f;
    /// Item-local bounding rectangle.
    private Rect localBounds;
    /// Paint and hit-test priority (higher renders on top).
    private int zOrder;
    /// Visibility flag.
    private boolean visible = true;
    /// Selectability flag.
    private boolean selectable = true;
    /// Drag-movability flag.
    private boolean movable = true;
    /// When true, drawn geometry and hit rect stay constant in logical viewport pixels regardless of zoom.
    private boolean ignoreTransform;
    /// Owning scene for incremental spatial-index maintenance.
    @Nullable CanvasScene owner;
    /// Last indexed world bounds (or anchor point box when {@link #ignoreTransform} is true).
    Rect indexedBounds = Rect.EMPTY;
    /// Stable insertion tie-breaker.
    long insertionOrder;

    /// Creates a retained item with the given unique ID and local bounds.
    protected CanvasItem(String id, Rect localBounds) {
        this.id = Objects.requireNonNull(id, "id");
        this.localBounds = Objects.requireNonNull(localBounds, "localBounds");
    }

    /// Returns this item's unique identifier.
    public final String id() { return id; }

    /// Returns the scene-space anchor position.
    public final Point position() { return position; }

    /// Moves this item and updates its owning scene's spatial index incrementally.
    public final void setPosition(float x, float y) {
        if (position.x() == x && position.y() == y) return;
        var oldIndexed = indexedBounds;
        position = new Point(x, y);
        if (owner != null) {
            owner.onItemBoundsChanged(this, oldIndexed);
        }
    }

    /// Returns rotation in radians.
    public final float rotationRadians() { return rotationRadians; }

    /// Sets rotation in radians.
    public final void setRotationRadians(float radians) {
        rotationRadians = radians;
        if (owner != null) owner.invalidateViews();
    }

    /// Returns horizontal scale.
    public final float scaleX() { return scaleX; }

    /// Returns vertical scale.
    public final float scaleY() { return scaleY; }

    /// Sets local scale factors.
    public final void setScale(float sx, float sy) {
        var oldIndexed = indexedBounds;
        scaleX = sx;
        scaleY = sy;
        if (owner != null) owner.onItemBoundsChanged(this, oldIndexed);
    }

    /// Returns item-local bounding box.
    public final Rect localBounds() { return localBounds; }

    /// Updates local bounds and notifies the owning scene.
    public final void setLocalBounds(Rect bounds) {
        var oldIndexed = indexedBounds;
        localBounds = Objects.requireNonNull(bounds, "bounds");
        if (owner != null) owner.onItemBoundsChanged(this, oldIndexed);
    }

    /// Computes conservative world-space bounds (or anchor point for `ignoreTransform` items).
    public Rect worldBounds() {
        if (ignoreTransform) {
            return new Rect(position.x(), position.y(), 0f, 0f);
        }
        return new Rect(
                position.x() + localBounds.x() * scaleX,
                position.y() + localBounds.y() * scaleY,
                Math.abs(localBounds.width() * scaleX),
                Math.abs(localBounds.height() * scaleY));
    }

    /// Returns paint and hit priority.
    public final int zOrder() { return zOrder; }

    /// Sets paint and hit priority.
    public final void setZOrder(int zOrder) {
        this.zOrder = zOrder;
        if (owner != null) owner.invalidateViews();
    }

    /// Reports visibility.
    public final boolean isVisible() { return visible; }

    /// Sets visibility.
    public final void setVisible(boolean visible) {
        this.visible = visible;
        if (owner != null) owner.invalidateViews();
    }

    /// Reports whether clicks/marquees may select this item.
    public final boolean isSelectable() { return selectable; }

    /// Sets selectability.
    public final void setSelectable(boolean selectable) { this.selectable = selectable; }

    /// Reports whether dragging translates this item.
    public final boolean isMovable() { return movable; }

    /// Sets drag movability.
    public final void setMovable(boolean movable) { this.movable = movable; }

    /// Reports whether geometry and hit-testing remain constant in logical viewport pixels regardless of zoom.
    public final boolean ignoreTransform() { return ignoreTransform; }

    /// Configures zoom-invariant constant-pixel sizing.
    public final void setIgnoreTransform(boolean ignoreTransform) {
        if (this.ignoreTransform == ignoreTransform) return;
        if (owner != null) {
            throw new IllegalStateException("Configure ignoreTransform before adding item to a CanvasScene");
        }
        this.ignoreTransform = ignoreTransform;
    }

    /// Tests whether {@code localPoint} hits this item at {@code levelOfDetail}.
    public boolean hitTest(Point localPoint, float levelOfDetail) {
        return localPoint.x() >= localBounds.x() && localPoint.x() <= localBounds.maxX()
                && localPoint.y() >= localBounds.y() && localPoint.y() <= localBounds.maxY();
    }

    /// Paints this item relative to its local origin.
    public abstract void paint(Canvas canvas, CanvasPaintContext context);

    /// Simple rectangular canvas item with fill and optional stroke.
    @NotNullByDefault
    public static final class RectCanvasItem extends CanvasItem {
        /// Fill color.
        private Color fill;
        /// Optional border color.
        private @Nullable Color stroke;

        /// Creates a rectangle item centered at local origin `(0, 0)..(w, h)`.
        public RectCanvasItem(String id, float x, float y, float width, float height, Color fill, @Nullable Color stroke) {
            super(id, new Rect(0f, 0f, width, height));
            this.fill = Objects.requireNonNull(fill, "fill");
            this.stroke = stroke;
            setPosition(x, y);
        }

        @Override public void paint(Canvas canvas, CanvasPaintContext context) {
            canvas.fillRect(localBounds(), Brush.solid(fill));
            if (context.selected() || stroke != null) {
                var color = context.selected() ? Color.srgb8(37, 99, 235, 255) : stroke;
                canvas.strokeRoundedRect(
                        org.glavo.oruto.base.geometry.RoundedRect.of(localBounds(), org.glavo.oruto.base.geometry.CornerRadii.ZERO),
                        context.selected() ? 2f / Math.max(0.1f, context.zoom()) : 1f,
                        Brush.solid(color));
            }
        }
    }

    /// Vector path item.
    @NotNullByDefault
    public static final class PathCanvasItem extends CanvasItem {
        /// Immutable vector path.
        private final Path path;
        /// Fill brush, if any.
        private final @Nullable Brush fill;
        /// Stroke brush, if any.
        private final @Nullable Brush stroke;
        /// Stroke parameters.
        private final Stroke strokeStyle;

        /// Creates a vector path item.
        public PathCanvasItem(String id, Path path, @Nullable Brush fill, @Nullable Brush stroke, Stroke strokeStyle) {
            super(id, path.controlBounds());
            this.path = Objects.requireNonNull(path, "path");
            this.fill = fill;
            this.stroke = stroke;
            this.strokeStyle = Objects.requireNonNull(strokeStyle, "strokeStyle");
        }

        @Override public void paint(Canvas canvas, CanvasPaintContext context) {
            if (fill != null) canvas.fillPath(path, FillRule.NON_ZERO, fill);
            if (stroke != null) canvas.strokePath(path, strokeStyle, stroke);
        }
    }

    /// Zoom-invariant circular control handle (`ignoreTransform = true`).
    @NotNullByDefault
    public static final class HandleCanvasItem extends CanvasItem {
        /// Handle radius in logical viewport pixels.
        private final float radiusPx;
        /// Fill color.
        private final Color fill;

        /// Creates a constant-pixel-radius handle anchored at `(x, y)`.
        public HandleCanvasItem(String id, float x, float y, float radiusPx, Color fill) {
            super(id, new Rect(-radiusPx, -radiusPx, radiusPx * 2f, radiusPx * 2f));
            this.radiusPx = radiusPx;
            this.fill = Objects.requireNonNull(fill, "fill");
            setIgnoreTransform(true);
            setPosition(x, y);
        }

        /// Constant pixel radius.
        public float radiusPx() { return radiusPx; }

        @Override public boolean hitTest(Point localPoint, float levelOfDetail) {
            float dx = localPoint.x(), dy = localPoint.y();
            return dx * dx + dy * dy <= radiusPx * radiusPx;
        }

        @Override public void paint(Canvas canvas, CanvasPaintContext context) {
            canvas.fillCircle(0f, 0f, radiusPx, Brush.solid(fill));
        }
    }
}
