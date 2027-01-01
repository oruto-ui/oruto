package org.glavo.oruto.core.input;

import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.ContentClipHost;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.internal.PaintOrder;
import org.glavo.oruto.core.internal.ProjectedTransform;
import org.glavo.oruto.core.internal.ProjectedComposition;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.scene.ClipShape;
import org.glavo.oruto.scene.PathClip;
import org.glavo.oruto.scene.RoundedRectClip;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Frozen transform ancestry and the independent coordinate spaces of all enclosing clips.
@NotNullByDefault
record VisualGeometry(@Nullable Transform transform, Clip clip, boolean elevated) {
    /// One local decorator and the viewport translation of its enclosing scroll space.
    @NotNullByDefault
    private record Transform(ProjectedTransform value, float dx, float dy, @Nullable Transform parent) {}

    /// One child clip, expressed before applying its enclosing visual transforms.
    @NotNullByDefault
    private record Clip(Rect bounds, CornerRadii radii, @Nullable PathClip pathClip, @Nullable Transform transform,
                        @Nullable Clip parent, long slot, float dx, float dy) {
        /// Missing samples retain the same fallback shape as the scene.
        private int sample(@Nullable EvaluatedPose pose) {
            if (slot == 0 || pose == null) return -1;
            int i = pose.indexOf(slot);
            return i >= 0 && pose.isClip(i) ? i : -1;
        }

        /// Projects a sampled rectangle without allocating intermediate shapes.
        long interval(@Nullable EvaluatedPose pose, boolean vertical) {
            int i = sample(pose);
            float x = bounds.x(), y = bounds.y(), w = bounds.width(), h = bounds.height();
            if (i >= 0 && pose != null) {
                x = pose.clipX(i);
                y = pose.clipY(i);
                w = pose.clipWidth(i);
                h = pose.clipHeight(i);
            }
            if (w <= 0 || h <= 0) return pair(0, 0);
            return map(transform, pose, x + dx, y + dy, false, w, h, vertical);
        }

        /// Tests rounded corners in the local coordinate system of the clip.
        boolean contains(float x, float y, @Nullable EvaluatedPose pose) {
            x -= dx;
            y -= dy;
            int i = sample(pose);
            if (i >= 0 && pose != null) {
                float w = pose.clipWidth(i), h = pose.clipHeight(i);
                float u = x - pose.clipX(i), v = y - pose.clipY(i);
                if (!(u >= 0 && u < w && v >= 0 && v < h)) return false;
                float r = Math.min(pose.clipRadius(i), Math.min(w, h) * .5f);
                return corner(Math.min(u, w - u), Math.min(v, h - v), r);
            }
            if (!bounds.contains(x, y)) return false;
            if (pathClip != null) return pathClip.contains(x, y);
            if (radii.isZero()) return true;
            float left = x - bounds.x(), right = bounds.maxX() - x;
            float top = y - bounds.y(), bottom = bounds.maxY() - y;
            return corner(left, top, radii.topLeft()) && corner(right, top, radii.topRight())
                    && corner(right, bottom, radii.bottomRight()) && corner(left, bottom, radii.bottomLeft());
        }

        /// Checks a circular corner only within its quadrant.
        private static boolean corner(float x, float y, float radius) {
            if (x >= radius || y >= radius) return true;
            float a = radius - x, b = radius - y;
            return a * a + b * b <= radius * radius;
        }
    }

    /// The viewport clips all visual motion in screen space.
    static VisualGeometry viewport(Rect bounds) {
        return new VisualGeometry(null, new Clip(bounds, CornerRadii.ZERO, null, null, null, 0, 0, 0), false);
    }

    /// Adds a visual decorator outside the widget's content clip.
    VisualGeometry transformed(ProjectedComposition value, float dx, float dy) {
        var outer = clip;
        @Nullable var next = transform;
        if (value.layout() != null) next = new Transform(value.layout(), dx, dy, next);
        if (value.layoutClip() != null) {
            outer = new Clip(value.layoutClip(), CornerRadii.ZERO, null, next, outer, value.layoutClipSlot(), dx, dy);
        }
        @Nullable var shape = value.clip();
        if (shape != null) {
            var radii = shape instanceof RoundedRectClip r ? r.roundedRect().normalizedRadii() : CornerRadii.ZERO;
            @Nullable PathClip path = shape instanceof PathClip pc ? pc : null;
            outer = new Clip(shape.bounds(), radii, path, next, outer, value.clipSlot(), dx, dy);
        }
        if (value.transform() != null) next = new Transform(value.transform(), dx, dy, next);
        if (value.style() != null) next = new Transform(value.style(), dx, dy, next);
        var result = new VisualGeometry(next, outer, elevated);
        return value.inner() == null ? result : result.transformed(value.inner(), dx, dy);
    }

    /// Elevated flights escape intermediate clips and transforms, but remain in the surface viewport.
    VisualGeometry viewportOnly() {
        var root = clip;
        while (root.parent != null) root = root.parent;
        return new VisualGeometry(null, root, true);
    }

    /// Captures an arbitrary resolved {@link ClipShape} (including exact {@link PathClip} containment).
    VisualGeometry clipped(ClipShape shape) {
        var radii = shape instanceof RoundedRectClip rounded ? rounded.roundedRect().normalizedRadii() : CornerRadii.ZERO;
        @Nullable PathClip path = shape instanceof PathClip pc ? pc : null;
        return new VisualGeometry(transform, new Clip(shape.bounds(), radii, path, transform, clip, 0, 0, 0), elevated);
    }

    /// Captures a scroll viewport or the exact inner shape of a clipping box or custom clip host.
    VisualGeometry clipped(Widget widget, Rect world, float scale) {
        if (!widget.isViewportClipBoundary() && widget instanceof ContentClipHost host) {
            @Nullable var shape = host.resolveContentClip(world, scale);
            if (shape != null) return clipped(shape);
        }
        var bounds = world;
        var radii = CornerRadii.ZERO;
        if (!widget.isViewportClipBoundary() && widget instanceof BoxWidget box) {
            var shape = PaintOrder.contentClip(box, world, scale);
            bounds = shape.bounds();
            if (shape instanceof RoundedRectClip rounded) radii = rounded.roundedRect().normalizedRadii();
        }
        return new VisualGeometry(transform, new Clip(bounds, radii, null, transform, clip, 0, 0, 0), elevated);
    }

    /// Distinguishes static sibling branches from visually transformed branches.
    boolean transformed() { return transform != null || clip.parent != null; }

    /// Keeps two floats on the stack without allocating a geometry object.
    static long pair(float x, float y) {
        return ((long) Float.floatToRawIntBits(x) << 32) | (Float.floatToRawIntBits(y) & 0xffff_ffffL);
    }

    /// First coordinate or lower edge.
    static float x(long pair) { return Float.intBitsToFloat((int) (pair >>> 32)); }

    /// Second coordinate or upper edge.
    static float y(long pair) { return Float.intBitsToFloat((int) pair); }

    /// Composes the parent matrices onto the child's left, returning the full viewport-space affine transform.
    Affine worldTransform(@Nullable EvaluatedPose pose) {
        if (transform == null) return Affine.IDENTITY;
        float a = 1, b = 0, c = 0, d = 0, e = 1, f = 0;
        for (@Nullable var current = transform; current != null; current = current.parent) {
            var value = current.value;
            var m = value.matrix();
            int i = pose == null || value.slot() == 0 ? -1 : pose.indexOf(value.slot());
            float aa, ab, ac, ad, ae, af;
            if (i >= 0 && pose != null && pose.isTransform(i)) {
                aa = pose.m00(i); ab = pose.m01(i); ac = pose.m02(i);
                ad = pose.m10(i); ae = pose.m11(i); af = pose.m12(i);
            } else {
                if (m.isIdentity()) continue;
                aa = m.m00(); ab = m.m01(); ac = m.m02();
                ad = m.m10(); ae = m.m11(); af = m.m12();
            }
            // World rectangles already include scrolling, so conjugate each local matrix by its origin.
            ac += (1 - aa) * current.dx - ab * current.dy;
            af += (1 - ae) * current.dy - ad * current.dx;
            float na = aa * a + ab * d, nb = aa * b + ab * e, nc = aa * c + ab * f + ac;
            d = ad * a + ae * d;
            e = ad * b + ae * e;
            f = ad * c + ae * f + af;
            a = na;
            b = nb;
            c = nc;
        }
        return new Affine(a, b, c, d, e, f);
    }

    /// Composes the parent matrices onto the child's left without allocating. A nonnegative width requests one
    /// projected axis interval. Otherwise the result is a forward or inverse point, with NaN for a singular inverse.
    private static long map(@Nullable Transform scope, @Nullable EvaluatedPose pose,
                            float x, float y, boolean inverse, float width, float height, boolean vertical) {
        float a = 1, b = 0, c = 0, d = 0, e = 1, f = 0;
        for (@Nullable var current = scope; current != null; current = current.parent) {
            var value = current.value;
            var m = value.matrix();
            int i = pose == null || value.slot() == 0 ? -1 : pose.indexOf(value.slot());
            float aa, ab, ac, ad, ae, af;
            if (i >= 0 && pose != null && pose.isTransform(i)) {
                aa = pose.m00(i); ab = pose.m01(i); ac = pose.m02(i);
                ad = pose.m10(i); ae = pose.m11(i); af = pose.m12(i);
            } else {
                if (m.isIdentity()) continue;
                aa = m.m00(); ab = m.m01(); ac = m.m02();
                ad = m.m10(); ae = m.m11(); af = m.m12();
            }
            // World rectangles already include scrolling, so conjugate each local matrix by its origin.
            ac += (1 - aa) * current.dx - ab * current.dy;
            af += (1 - ae) * current.dy - ad * current.dx;
            float na = aa * a + ab * d, nb = aa * b + ab * e, nc = aa * c + ab * f + ac;
            d = ad * a + ae * d;
            e = ad * b + ae * e;
            f = ad * c + ae * f + af;
            a = na;
            b = nb;
            c = nc;
        }
        if (width >= 0) {
            float ax = vertical ? d : a, ay = vertical ? e : b, offset = vertical ? f : c;
            float x0 = ax * x, x1 = ax * (x + width);
            float y0 = ay * y, y1 = ay * (y + height);
            return pair(Math.min(x0, x1) + Math.min(y0, y1) + offset,
                    Math.max(x0, x1) + Math.max(y0, y1) + offset);
        }
        if (!inverse) return pair(a * x + b * y + c, d * x + e * y + f);
        double determinant = (double) a * e - (double) b * d;
        if (!(Math.abs(determinant) >= 1e-9)) return pair(Float.NaN, Float.NaN);
        double dx = (double) x - c, dy = (double) y - f;
        return pair((float) ((e * dx - b * dy) / determinant), (float) ((a * dy - d * dx) / determinant));
    }

    /// Projects the requested logical point to screen coordinates.
    long forward(float x, float y, @Nullable EvaluatedPose pose) {
        return map(transform, pose, x, y, false, -1, -1, false);
    }

    /// Maps from screen coordinates back into the frozen viewport layout.
    long inverse(float x, float y, @Nullable EvaluatedPose pose) {
        return map(transform, pose, x, y, true, -1, -1, false);
    }

    /// Tests every enclosing clip in its own coordinate space.
    boolean accepts(float x, float y, @Nullable EvaluatedPose pose) {
        for (@Nullable var current = clip; current != null; current = current.parent) {
            long point = current.transform == null ? pair(x, y) : map(current.transform, pose, x, y, true, -1, -1, false);
            if (!current.contains(x(point), y(point), pose)) return false;
        }
        return true;
    }

    /// Returns a projected axis interval, optionally intersected with projected ancestor clips.
    private long interval(@Nullable Rect bounds, boolean vertical, boolean clipped, @Nullable EvaluatedPose pose) {
        long result = bounds == null ? pair(Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)
                : map(transform, pose, bounds.x(), bounds.y(), false, bounds.width(), bounds.height(), vertical);
        if (!clipped) return result;
        float min = x(result), max = y(result);
        for (@Nullable var current = clip; current != null; current = current.parent) {
            long range = current.interval(pose, vertical);
            min = Math.max(min, x(range));
            max = Math.min(max, y(range));
        }
        return pair(min, max);
    }

    /// Returns the visual envelope of an arbitrary viewport rectangle.
    Rect project(Rect bounds, boolean clipped, @Nullable EvaluatedPose pose) {
        long horizontal = interval(bounds, false, clipped, pose);
        long vertical = interval(bounds, true, clipped, pose);
        if (clipped && (x(horizontal) >= y(horizontal) || x(vertical) >= y(vertical))) return Rect.EMPTY;
        return Rect.ofLTRB(x(horizontal), x(vertical), y(horizontal), y(vertical));
    }

    /// Returns the visible center, or NaN for an empty intersection. Null selects the clip itself.
    long visibleCenter(@Nullable Rect bounds, @Nullable EvaluatedPose pose) {
        long horizontal = interval(bounds, false, true, pose);
        long vertical = interval(bounds, true, true, pose);
        if (x(horizontal) >= y(horizontal) || x(vertical) >= y(vertical)) return pair(Float.NaN, Float.NaN);
        return pair((x(horizontal) + y(horizontal)) * .5f, (x(vertical) + y(vertical)) * .5f);
    }
}
