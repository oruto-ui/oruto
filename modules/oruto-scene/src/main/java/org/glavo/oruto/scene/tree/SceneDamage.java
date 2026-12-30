package org.glavo.oruto.scene.tree;

import java.util.ArrayList;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.BlendMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Conservative damage in logical coordinates of the current viewport.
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
        return computeDamageRegion(previous, null, current, null);
    }

    /// Compares two presentations, including changes under retained subtrees.
    public static DamageRegion computeDamageRegion(Scene previous, @Nullable EvaluatedPose previousPose,
                                                   Scene current, @Nullable EvaluatedPose currentPose) {
        var before = previousPose == null ? EvaluatedPose.EMPTY : previousPose;
        var after = currentPose == null ? EvaluatedPose.EMPTY : currentPose;
        var size = current.viewportSize();
        var viewport = new Rect(0, 0, size.width(), size.height());
        if (!size.equals(previous.viewportSize()) || previous.scaleFactor() != current.scaleFactor()
                || !previous.backgroundColor().equals(current.backgroundColor())) {
            return DamageRegion.of(viewport);
        }
        if (before.valuesEqual(after)) after = before;
        if (viewport.isEmpty() || (previous.root() == current.root() && before == after)) {
            return DamageRegion.EMPTY;
        }
        var world = new Space(1, 0, 0, 0, 1, 0, viewport);
        var damage = DamageRegion.builder();
        compare(previous.root(), current.root(), world, before, after, damage);
        if (!damage.isEmpty() && current.hasBackdropEffects()) lenses(current.root(), world, after, damage);
        return damage.build().intersect(viewport);
    }

    /// An unchanged lens or blurred layer still depends on earlier siblings. Propagate in paint order.
    private static void lenses(SceneNode node, Space space, EvaluatedPose pose, DamageRegion.Builder damage) {
        if (space.clip.isEmpty()) return;
        switch (node) {
            case GroupNode group -> {
                var children = group.children();
                for (int i = 0; i < children.size(); i++) lenses(children.get(i), space, pose, damage);
            }
            case TransformNode n -> lenses(n.child(), space.transform(n, pose), pose, damage);
            case ClipNode n -> lenses(n.child(), space.clip(n.effectiveClipBounds(pose)), pose, damage);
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
                lenses(n.child(), inner, pose, damage);
            }
            case ScrollNode n -> {
                var v = n.viewport();
                lenses(n.child(), space.clip(v).translate(v.x() - n.scrollX(), v.y() - n.scrollY()), pose, damage);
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

    /// The two presentations share a coordinate space until a decorator changes.
    /// At that point each subtree is projected separately with its own pose.
    private static void compare(SceneNode old, SceneNode next, Space space, EvaluatedPose before,
                                EvaluatedPose after, DamageRegion.Builder damage) {
        if (space.clip.isEmpty() || (old == next && before == after)) {
            return;
        }
        if (old.nodeId() == next.nodeId()) {
            if (old instanceof GroupNode a && next instanceof GroupNode b) {
                compareChildren(a, b, space, before, after, damage);
                return;
            }
            if (old instanceof TransformNode a && next instanceof TransformNode b
                    && a.transform().equals(b.transform()) && a.compositionSlot() == b.compositionSlot()
                    && (a.compositionSlot() == 0 || !after.hasSlotChanged(a.compositionSlot(), before))) {
                compare(a.child(), b.child(), space.transform(a, before), before, after, damage);
                return;
            }
            if (old instanceof ClipNode a && next instanceof ClipNode b
                    && a.clip().equals(b.clip()) && a.compositionSlot() == b.compositionSlot()
                    && (a.compositionSlot() == 0 || !after.hasSlotChanged(a.compositionSlot(), before))) {
                compare(a.child(), b.child(), space.clip(a.effectiveClipBounds(before)), before, after, damage);
                return;
            }
            if (old instanceof LayerNode a && next instanceof LayerNode b
                    && a.spec().equals(b.spec()) && a.compositionSlot() == b.compositionSlot()
                    && (a.compositionSlot() == 0 || !after.hasSlotChanged(a.compositionSlot(), before))) {
                compare(a.child(), b.child(), space.clip(a.spec().bounds()), before, after, damage);
                return;
            }
            if (old instanceof ScrollNode a && next instanceof ScrollNode b
                    && a.viewport().equals(b.viewport()) && a.scrollX() == b.scrollX() && a.scrollY() == b.scrollY()) {
                var v = a.viewport();
                compare(a.child(), b.child(), space.clip(v).translate(v.x() - a.scrollX(), v.y() - a.scrollY()), before, after, damage);
                return;
            }
            if (old instanceof DisplayListNode a && next instanceof DisplayListNode b && a.offset().equals(b.offset())) {
                if (a.equals(b)) return;
                var moved = space.translate(a.offset().x(), a.offset().y());
                var localDiff = new ArrayList<Rect>(4);
                if (a.displayList().diffDamage(b.displayList(), localDiff::add)) {
                    for (int i = 0; i < localDiff.size(); i++) {
                        Rect projected = moved.project(localDiff.get(i));
                        if (!projected.isEmpty()) damage.add(projected);
                    }
                    return;
                }
            }
        }
        extent(old, space, before, damage);
        extent(next, space, after, damage);
    }

    /// Compares stable paint order without building per-group lookup tables.
    private static void compareChildren(GroupNode old, GroupNode next, Space space, EvaluatedPose before,
                                        EvaluatedPose after, DamageRegion.Builder damage) {
        int size = old.children().size();
        if (size != next.children().size()) {
            matchChildren(old, next, space, before, after, damage);
            return;
        }
        for (int i = 0; i < size; i++) {
            if (old.children().get(i).nodeId() != next.children().get(i).nodeId()) {
                matchChildren(old, next, space, before, after, damage);
                return;
            }
        }
        for (int i = 0; i < size; i++) {
            var a = old.children().get(i);
            var b = next.children().get(i);
            if (a != b || before != after) {
                compare(a, b, space, before, after, damage);
            }
        }
    }

    /// Fixed-capacity index for one group of siblings.
    @NotNullByDefault
    private static final class NodeMap {
        /// IDs for occupied slots, including zero.
        private final long[] keys;
        /// A null value marks an unused slot.
        private final @Nullable SceneNode[] values;
        /// Wraps linear probes.
        private final int mask;

        /// Reserves enough slots to keep occupancy at or below half.
        NodeMap(int expectedCount) {
            int capacity = 4;
            while (capacity < 2L * expectedCount) capacity = Math.multiplyExact(capacity, 2);
            keys = new long[capacity];
            values = new @Nullable SceneNode[capacity];
            mask = capacity - 1;
        }

        /// Finds the ID or its first available slot.
        private int slot(long id) {
            long h = id * 0x9E3779B97F4A7C15L;
            h ^= h >>> 32;
            int index = (int) (h ^ (h >>> 16)) & mask;
            while (values[index] != null && keys[index] != id) index = (index + 1) & mask;
            return index;
        }

        /// Rejects duplicate IDs so callers can invalidate the whole group.
        boolean putIfAbsent(long id, SceneNode node) {
            int index = slot(id);
            if (values[index] != null) return false;
            keys[index] = id;
            values[index] = node;
            return true;
        }

        /// Whether a sibling has the requested ID.
        boolean containsKey(long id) {
            return get(id) != null;
        }

        /// Returns the matching sibling, or null when absent.
        @Nullable SceneNode get(long id) {
            return values[slot(id)];
        }
    }

    /// Matches surviving siblings by ID, ignoring shifts due only to insertions and removals.
    private static void matchChildren(GroupNode old, GroupNode next, Space space, EvaluatedPose before,
                                      EvaluatedPose after, DamageRegion.Builder damage) {
        var priorNodes = new NodeMap(old.children().size());
        var nextNodes = new NodeMap(next.children().size());
        for (var child : old.children()) {
            if (!priorNodes.putIfAbsent(child.nodeId(), child)) {
                extent(old, space, before, damage);
                extent(next, space, after, damage);
                return;
            }
        }
        for (var child : next.children()) {
            if (!nextNodes.putIfAbsent(child.nodeId(), child)) {
                extent(old, space, before, damage);
                extent(next, space, after, damage);
                return;
            }
        }
        long[] order = new long[old.children().size()];
        int orderSize = 0;
        for (var child : old.children()) {
            if (nextNodes.containsKey(child.nodeId())) {
                order[orderSize++] = child.nodeId();
            } else {
                extent(child, space, before, damage);
            }
        }
        int index = 0;
        for (var child : next.children()) {
            @Nullable SceneNode prior = priorNodes.get(child.nodeId());
            if (prior == null) {
                extent(child, space, after, damage);
            } else if (order[index++] != child.nodeId()) {
                // Paint order affects overlap even when geometry is unchanged.
                extent(prior, space, before, damage);
                extent(child, space, after, damage);
            } else {
                compare(prior, child, space, before, after, damage);
            }
        }
    }

    /// Projects each changed subtree before union so offscreen leaves cannot bridge a clip.
    private static void extent(SceneNode node, Space space, EvaluatedPose pose, DamageRegion.Builder damage) {
        if (space.clip.isEmpty()) {
            return;
        }
        switch (node) {
            case GroupNode group -> {
                for (var child : group.children()) {
                    extent(child, space, pose, damage);
                }
            }
            case TransformNode n -> extent(n.child(), space.transform(n, pose), pose, damage);
            case ClipNode n -> extent(n.child(), space.clip(n.effectiveClipBounds(pose)), pose, damage);
            case LayerNode n -> {
                var spec = n.spec();
                var inner = space.clip(spec.bounds());
                if (spec.backdropBlurRadius() > 0 || altersBackdropWhenTransparent(spec.blendMode())) {
                    damage.add(inner.clip);
                } else extent(n.child(), inner, pose, damage);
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
        Space transform(TransformNode node, EvaluatedPose pose) {
            int i = node.compositionSlot() == 0 ? -1 : pose.indexOf(node.compositionSlot());
            if (i >= 0 && pose.isTransform(i)) {
                return new Space(a * pose.m00(i) + b * pose.m10(i), a * pose.m01(i) + b * pose.m11(i),
                        tx + a * pose.m02(i) + b * pose.m12(i), c * pose.m00(i) + d * pose.m10(i),
                        c * pose.m01(i) + d * pose.m11(i), ty + c * pose.m02(i) + d * pose.m12(i), clip);
            }
            Affine t = node.transform();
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
