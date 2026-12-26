package org.glavo.oruto.scene.tree;

import org.glavo.oruto.base.geometry.DamageRegion;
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
        return computeDamageRegion(previous, current).bounds();
    }

    /// Tracks separate viewport changes, including dependent backdrops in paint order.
    public static DamageRegion computeDamageRegion(Scene previous, Scene current) {
        var size = current.viewportSize();
        var viewport = new Rect(0, 0, size.width(), size.height());
        if (!size.equals(previous.viewportSize()) || previous.scaleFactor() != current.scaleFactor()
                || !previous.backgroundColor().equals(current.backgroundColor())) {
            return DamageRegion.of(viewport);
        }
        if (previous.root() == current.root() || viewport.isEmpty()) {
            return DamageRegion.EMPTY;
        }
        var world = new Space(1, 0, 0, 0, 1, 0, viewport);
        var damage = DamageRegion.builder();
        compare(previous.root(), current.root(), world, damage);
        if (!damage.isEmpty() && current.hasBackdropEffects()) lenses(current.root(), world, damage);
        return damage.build().intersect(viewport);
    }

    /// An unchanged lens or blurred layer still depends on earlier siblings. Propagate in paint order.
    private static void lenses(SceneNode node, Space space, DamageRegion.Builder damage) {
        if (space.clip.isEmpty()) return;
        switch (node) {
            case GroupNode group -> {
                var children = group.children();
                for (int i = 0; i < children.size(); i++) lenses(children.get(i), space, damage);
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
                    if (damage.intersects(halo)) damage.add(inner.clip);
                }
                lenses(n.child(), inner, damage);
            }
            case ScrollNode n -> {
                var v = n.viewport();
                lenses(n.child(), space.clip(v).translate(v.x() - n.scrollX(), v.y() - n.scrollY()), damage);
            }
            case DisplayListNode n -> {
                var list = n.displayList();
                float unbounded = list.unboundedLensRadius();
                if (unbounded > 0) {
                    float hx = (float) ((Math.abs(space.a) + Math.abs(space.b)) * unbounded);
                    float hy = (float) ((Math.abs(space.c) + Math.abs(space.d)) * unbounded);
                    var halo = new Rect(space.clip.x() - hx, space.clip.y() - hy,
                            space.clip.width() + 2 * hx, space.clip.height() + 2 * hy);
                    if (damage.intersects(halo)) damage.add(space.clip);
                    return;
                }
                var area = list.lensArea();
                if (area.isEmpty()) return;
                var moved = space.translate(n.offset().x(), n.offset().y());
                if (damage.intersects(moved.projectUnclipped(area))) damage.add(moved.project(area));
            }
        }
    }

    /// Descends through unchanged spatial state so a leaf edit does not dirty its siblings.
    private static void compare(SceneNode old, SceneNode next, Space space, DamageRegion.Builder damage) {
        if (old == next || space.clip.isEmpty()) {
            return;
        }
        if (old.nodeId() == next.nodeId()) {
            if (old instanceof GroupNode a && next instanceof GroupNode b) {
                compareChildren(a, b, space, damage);
                return;
            }
            if (old instanceof TransformNode a && next instanceof TransformNode b && a.transform().equals(b.transform())) {
                compare(a.child(), b.child(), space.transform(a.transform()), damage);
                return;
            }
            if (old instanceof ClipNode a && next instanceof ClipNode b && a.clip().equals(b.clip())) {
                compare(a.child(), b.child(), space.clip(a.clip().bounds()), damage);
                return;
            }
            if (old instanceof LayerNode a && next instanceof LayerNode b && a.spec().equals(b.spec())) {
                compare(a.child(), b.child(), space.clip(a.spec().bounds()), damage);
                return;
            }
            if (old instanceof ScrollNode a && next instanceof ScrollNode b
                    && a.viewport().equals(b.viewport()) && a.scrollX() == b.scrollX() && a.scrollY() == b.scrollY()) {
                var v = a.viewport();
                compare(a.child(), b.child(), space.clip(v).translate(v.x() - a.scrollX(), v.y() - a.scrollY()), damage);
                return;
            }
            if (old instanceof DisplayListNode a && next instanceof DisplayListNode b && a.offset().equals(b.offset())) {
                if (a.equals(b)) return;
                @org.jetbrains.annotations.Nullable var delta = a.displayList().externalDamage(b.displayList());
                if (delta != null) {
                    damage.add(space.translate(a.offset().x(), a.offset().y()).project(delta));
                    return;
                }
            }
        }
        extent(old, space, damage);
        extent(next, space, damage);
    }

    /// Compares stable paint order without building per-group lookup tables.
    private static void compareChildren(GroupNode old, GroupNode next, Space space, DamageRegion.Builder damage) {
        int size = old.children().size();
        if (size != next.children().size()) {
            matchChildren(old, next, space, damage);
            return;
        }
        for (int i = 0; i < size; i++) {
            if (old.children().get(i).nodeId() != next.children().get(i).nodeId()) {
                matchChildren(old, next, space, damage);
                return;
            }
        }
        for (int i = 0; i < size; i++) {
            var a = old.children().get(i);
            var b = next.children().get(i);
            if (a != b) {
                compare(a, b, space, damage);
            }
        }
    }

    /// Matches surviving siblings by ID, ignoring shifts due only to insertions and removals.
    private static void matchChildren(GroupNode old, GroupNode next, Space space, DamageRegion.Builder damage) {
        var before = new HashMap<Long, SceneNode>();
        var after = new HashMap<Long, SceneNode>();
        for (var child : old.children()) {
            if (before.put(child.nodeId(), child) != null) {
                extent(old, space, damage);
                extent(next, space, damage);
                return;
            }
        }
        for (var child : next.children()) {
            if (after.put(child.nodeId(), child) != null) {
                extent(old, space, damage);
                extent(next, space, damage);
                return;
            }
        }
        var order = new ArrayList<Long>();
        for (var child : old.children()) {
            if (after.containsKey(child.nodeId())) {
                order.add(child.nodeId());
            } else {
                extent(child, space, damage);
            }
        }
        int index = 0;
        for (var child : next.children()) {
            @Nullable SceneNode prior = before.get(child.nodeId());
            if (prior == null) {
                extent(child, space, damage);
            } else if (order.get(index++) != child.nodeId()) {
                // Paint order affects overlap even when geometry is unchanged.
                extent(prior, space, damage);
                extent(child, space, damage);
            } else {
                compare(prior, child, space, damage);
            }
        }
    }

    /// Projects each changed subtree before union so offscreen leaves cannot bridge a clip.
    private static void extent(SceneNode node, Space space, DamageRegion.Builder damage) {
        if (space.clip.isEmpty()) {
            return;
        }
        switch (node) {
            case GroupNode group -> {
                for (var child : group.children()) {
                    extent(child, space, damage);
                }
            }
            case TransformNode n -> extent(n.child(), space.transform(n.transform()), damage);
            case ClipNode n -> extent(n.child(), space.clip(n.clip().bounds()), damage);
            case LayerNode n -> {
                var spec = n.spec();
                var inner = space.clip(spec.bounds());
                if (spec.backdropBlurRadius() > 0 || altersBackdropWhenTransparent(spec.blendMode())) {
                    damage.add(inner.clip);
                } else extent(n.child(), inner, damage);
            }
            case ScrollNode n -> damage.add(space.project(n.viewport()));
            case DisplayListNode n -> damage.add(n.displayList().hasUnboundedWrites() ? space.clip
                    : space.translate(n.offset().x(), n.offset().y()).project(n.displayList().bounds()));
        }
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
