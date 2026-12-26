package org.glavo.oruto.scene.tree;

import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.BlendMode;
import java.util.ArrayList;
import java.util.HashMap;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Conservative damage in logical coordinates of the current viewport.
@SuppressWarnings("exports")
@NotNullByDefault
public final class SceneDamage {
    /// No instances.
    private SceneDamage() {
    }

    /// Compares stable IDs and visible content. A version change alone does not cause damage.
    public static Rect computeDamage(Scene previous, Scene current) {
        var size = current.viewportSize();
        var viewport = new Rect(0, 0, size.width(), size.height());
        if (!size.equals(previous.viewportSize()) || previous.scaleFactor() != current.scaleFactor()
                || !previous.backgroundColor().equals(current.backgroundColor())) {
            return viewport;
        }
        if (previous.root() == current.root() || viewport.isEmpty()) {
            return Rect.EMPTY;
        }
        var world = new Space(1, 0, 0, 0, 1, 0, viewport);
        Rect damage = compare(previous.root(), current.root(), world);
        if (!damage.isEmpty() && current.hasBackdropEffects()) damage = lenses(current.root(), world, damage);
        return damage.intersect(viewport);
    }

    /// An unchanged lens or blurred layer still depends on earlier siblings. Propagate in paint order.
    private static Rect lenses(SceneNode node, Space space, Rect damage) {
        if (space.clip.isEmpty()) return damage;
        return switch (node) {
            case GroupNode group -> {
                var children = group.children();
                for (int i = 0; i < children.size(); i++) damage = lenses(children.get(i), space, damage);
                yield damage;
            }
            case TransformNode n -> lenses(n.child(), space.transform(n.transform()), damage);
            case ClipNode n -> lenses(n.child(), space.clip(n.clip().bounds()), damage);
            case LayerNode n -> {
                var inner = space.clip(n.spec().bounds());
                float blur = n.spec().backdropBlurRadius();
                if (blur > 0 && !inner.clip.isEmpty()) {
                    float hx = (float) ((Math.abs(inner.a) + Math.abs(inner.b)) * blur);
                    float hy = (float) ((Math.abs(inner.c) + Math.abs(inner.d)) * blur);
                    var halo = new Rect(inner.clip.x() - hx, inner.clip.y() - hy,
                            inner.clip.width() + 2 * hx, inner.clip.height() + 2 * hy);
                    if (!damage.intersect(halo).isEmpty()) damage = damage.union(inner.clip);
                }
                yield lenses(n.child(), inner, damage);
            }
            case ScrollNode n -> {
                var v = n.viewport();
                yield lenses(n.child(), space.clip(v).translate(v.x() - n.scrollX(), v.y() - n.scrollY()), damage);
            }
            case DisplayListNode n -> {
                var list = n.displayList();
                float unbounded = list.unboundedLensRadius();
                if (unbounded > 0) {
                    float hx = (float) ((Math.abs(space.a) + Math.abs(space.b)) * unbounded);
                    float hy = (float) ((Math.abs(space.c) + Math.abs(space.d)) * unbounded);
                    var halo = new Rect(space.clip.x() - hx, space.clip.y() - hy,
                            space.clip.width() + 2 * hx, space.clip.height() + 2 * hy);
                    yield damage.intersect(halo).isEmpty() ? damage : damage.union(space.clip);
                }
                var area = list.lensArea();
                if (area.isEmpty()) yield damage;
                var moved = space.translate(n.offset().x(), n.offset().y());
                if (damage.intersect(moved.projectUnclipped(area)).isEmpty()) yield damage;
                yield damage.union(moved.project(area));
            }
        };
    }

    /// Descends through unchanged spatial state so a leaf edit does not dirty its siblings.
    private static Rect compare(SceneNode old, SceneNode next, Space space) {
        if (old == next || space.clip.isEmpty()) {
            return Rect.EMPTY;
        }
        if (old.nodeId() == next.nodeId()) {
            if (old instanceof GroupNode a && next instanceof GroupNode b) {
                return compareChildren(a, b, space);
            }
            if (old instanceof TransformNode a && next instanceof TransformNode b && a.transform().equals(b.transform())) {
                return compare(a.child(), b.child(), space.transform(a.transform()));
            }
            if (old instanceof ClipNode a && next instanceof ClipNode b && a.clip().equals(b.clip())) {
                return compare(a.child(), b.child(), space.clip(a.clip().bounds()));
            }
            if (old instanceof LayerNode a && next instanceof LayerNode b && a.spec().equals(b.spec())) {
                return compare(a.child(), b.child(), space.clip(a.spec().bounds()));
            }
            if (old instanceof ScrollNode a && next instanceof ScrollNode b
                    && a.viewport().equals(b.viewport()) && a.scrollX() == b.scrollX() && a.scrollY() == b.scrollY()) {
                var v = a.viewport();
                return compare(a.child(), b.child(), space.clip(v).translate(v.x() - a.scrollX(), v.y() - a.scrollY()));
            }
            if (old instanceof DisplayListNode a && next instanceof DisplayListNode b && a.offset().equals(b.offset())) {
                if (a.equals(b)) return Rect.EMPTY;
                @org.jetbrains.annotations.Nullable var delta = a.displayList().externalDamage(b.displayList());
                if (delta != null) return space.translate(a.offset().x(), a.offset().y()).project(delta);
            }
        }
        return extent(old, space).union(extent(next, space));
    }

    /// Compares stable paint order without building per-group lookup tables.
    private static Rect compareChildren(GroupNode old, GroupNode next, Space space) {
        int size = old.children().size();
        if (size != next.children().size()) {
            return matchChildren(old, next, space);
        }
        for (int i = 0; i < size; i++) {
            if (old.children().get(i).nodeId() != next.children().get(i).nodeId()) {
                return matchChildren(old, next, space);
            }
        }
        Rect damage = Rect.EMPTY;
        for (int i = 0; i < size; i++) {
            var a = old.children().get(i);
            var b = next.children().get(i);
            if (a != b) {
                damage = damage.union(compare(a, b, space));
            }
        }
        return damage;
    }

    /// Matches surviving siblings by ID, ignoring shifts due only to insertions and removals.
    private static Rect matchChildren(GroupNode old, GroupNode next, Space space) {
        var before = new HashMap<Long, SceneNode>();
        var after = new HashMap<Long, SceneNode>();
        for (var child : old.children()) {
            if (before.put(child.nodeId(), child) != null) {
                return extent(old, space).union(extent(next, space));
            }
        }
        for (var child : next.children()) {
            if (after.put(child.nodeId(), child) != null) {
                return extent(old, space).union(extent(next, space));
            }
        }
        var order = new ArrayList<Long>();
        Rect damage = Rect.EMPTY;
        for (var child : old.children()) {
            if (after.containsKey(child.nodeId())) {
                order.add(child.nodeId());
            } else {
                damage = damage.union(extent(child, space));
            }
        }
        int index = 0;
        for (var child : next.children()) {
            @Nullable SceneNode prior = before.get(child.nodeId());
            if (prior == null) {
                damage = damage.union(extent(child, space));
            } else if (order.get(index++) != child.nodeId()) {
                // Paint order affects overlap even when geometry is unchanged.
                damage = damage.union(extent(prior, space)).union(extent(child, space));
            } else {
                damage = damage.union(compare(prior, child, space));
            }
        }
        return damage;
    }

    /// Projects each changed subtree before union so offscreen leaves cannot bridge a clip.
    private static Rect extent(SceneNode node, Space space) {
        if (space.clip.isEmpty()) {
            return Rect.EMPTY;
        }
        return switch (node) {
            case GroupNode group -> {
                Rect result = Rect.EMPTY;
                for (var child : group.children()) {
                    result = result.union(extent(child, space));
                }
                yield result;
            }
            case TransformNode n -> extent(n.child(), space.transform(n.transform()));
            case ClipNode n -> extent(n.child(), space.clip(n.clip().bounds()));
            case LayerNode n -> {
                var spec = n.spec();
                var inner = space.clip(spec.bounds());
                if (spec.backdropBlurRadius() > 0 || altersBackdropWhenTransparent(spec.blendMode())) {
                    yield inner.clip;
                }
                yield extent(n.child(), inner);
            }
            case ScrollNode n -> space.project(n.viewport());
            case DisplayListNode n -> n.displayList().hasUnboundedWrites() ? space.clip
                    : space.translate(n.offset().x(), n.offset().y()).project(n.displayList().bounds());
        };
    }

    /// Whether a blend mode modifies backdrop pixels even where layer alpha is zero.
    private static boolean altersBackdropWhenTransparent(BlendMode mode) {
        return switch (mode) {
            case CLEAR, SRC, SRC_IN, DST_IN, SRC_OUT -> true;
            default -> false;
        };
    }

    /// Accumulates translations in double precision until they are relative to the viewport.
    @NotNullByDefault
    private record Space(double a, double b, double tx, double c, double d, double ty, Rect clip) {
        /// Concatenates a translation without narrowing the scroll offset.
        Space translate(double x, double y) {
            return new Space(a, b, tx + a * x + b * y, c, d, ty + c * x + d * y, clip);
        }

        /// Maps child coordinates directly to the viewport.
        Space transform(Affine t) {
            return new Space(a * t.m00() + b * t.m10(), a * t.m01() + b * t.m11(),
                    tx + a * t.m02() + b * t.m12(), c * t.m00() + d * t.m10(),
                    c * t.m01() + d * t.m11(), ty + c * t.m02() + d * t.m12(), clip);
        }

        /// Adds a local clip without changing the coordinate basis.
        Space clip(@Nullable Rect box) {
            return box == null ? this : new Space(a, b, tx, c, d, ty, project(box));
        }

        /// Rounds the minimum edge outwards.
        private static float lower(double value) {
            float f = (float) value;
            return f > value ? Math.nextDown(f) : f;
        }

        /// Rounds the maximum edge outwards.
        private static float upper(double value) {
            float f = (float) value;
            return f < value ? Math.nextUp(f) : f;
        }

        /// Bounds the two transformed axis vectors without intersecting the active clip.
        Rect projectUnclipped(Rect box) {
            if (box.isEmpty()) {
                return Rect.EMPTY;
            }
            double x = tx + a * box.x() + b * box.y();
            double y = ty + c * box.x() + d * box.y();
            double ax = a * box.width(), bx = b * box.height();
            double cy = c * box.width(), dy = d * box.height();
            double left = x + Math.min(0, ax) + Math.min(0, bx);
            double right = x + Math.max(0, ax) + Math.max(0, bx);
            double top = y + Math.min(0, cy) + Math.min(0, dy);
            double bottom = y + Math.max(0, cy) + Math.max(0, dy);
            if (right <= left || bottom <= top) {
                return Rect.EMPTY;
            }
            return Rect.ofLTRB(lower(left), lower(top), upper(right), upper(bottom));
        }

        /// Bounds the two transformed axis vectors and intersects before narrowing.
        Rect project(Rect box) {
            if (box.isEmpty()) {
                return Rect.EMPTY;
            }
            double x = tx + a * box.x() + b * box.y();
            double y = ty + c * box.x() + d * box.y();
            double ax = a * box.width(), bx = b * box.height();
            double cy = c * box.width(), dy = d * box.height();
            double left = Math.max(clip.x(), x + Math.min(0, ax) + Math.min(0, bx));
            double right = Math.min(clip.maxX(), x + Math.max(0, ax) + Math.max(0, bx));
            double top = Math.max(clip.y(), y + Math.min(0, cy) + Math.min(0, dy));
            double bottom = Math.min(clip.maxY(), y + Math.max(0, cy) + Math.max(0, dy));
            if (right <= left || bottom <= top) {
                return Rect.EMPTY;
            }
            return Rect.ofLTRB(lower(left), lower(top), upper(right), upper(bottom));
        }
    }
}
