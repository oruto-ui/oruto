package org.glavo.oruto.scene.tree;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.RectClip;
import org.glavo.oruto.spi.surface.SoftwareCopyRect;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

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

    /// Physical scroll copy operations paired with the conservative post-blit damage that must be repainted.
    @NotNullByDefault
    public record ScrollBlitPlan(@Unmodifiable List<SoftwareCopyRect> copyRects, IntDamageRegion postBlitDamage) {
        /// Freezes the copy operation list.
        public ScrollBlitPlan {
            copyRects = List.copyOf(copyRects);
        }
    }

    /// Tolerance for treating a transformed coordinate or scroll delta as an exact integer physical pixel.
    private static final double INTEGER_EPSILON = 1e-4;
    /// Minimum shifted interior area in physical pixels before emitting a scroll blit.
    private static final long MIN_COPY_AREA_PIXELS = 4096L;

    /// Computes a provably safe scroll blit plan between two consecutive scenes, or {@code null} when
    /// no exact integer scroll blit is safe or beneficial.
    public static @Nullable ScrollBlitPlan computeScrollBlitPlan(
            Scene previous, @Nullable EvaluatedPose previousPose,
            Scene current, @Nullable EvaluatedPose currentPose,
            int surfaceWidth, int surfaceHeight) {
        if (surfaceWidth <= 0 || surfaceHeight <= 0) return null;
        var before = previousPose == null ? EvaluatedPose.EMPTY : previousPose;
        var after = currentPose == null ? EvaluatedPose.EMPTY : currentPose;
        var size = current.viewportSize();
        var viewport = new Rect(0, 0, size.width(), size.height());
        if (viewport.isEmpty() || !size.equals(previous.viewportSize())
                || previous.scaleFactor() != current.scaleFactor()
                || !previous.backgroundColor().equals(current.backgroundColor())
                || previous.root() == current.root()
                || previous.hasBackdropEffects() || current.hasBackdropEffects()) {
            return null;
        }
        if (!before.valuesEqual(after)) return null;
        double scale = current.scaleFactor();
        var rootSpace = new Space(1, 0, 0, 0, 1, 0, viewport);
        @Nullable ScrollCandidate best = findBestScrollCandidate(
                previous.root(), current.root(), rootSpace, before, scale, surfaceWidth, surfaceHeight, true, null);
        if (best == null) return null;

        var surfaceBounds = new IntRect(0, 0, surfaceWidth, surfaceHeight);
        var copyRect = best.copyRect;
        var clip = best.clip;
        var dstRect = copyRect.destinationRect();

        // Newly exposed strips inside the clip viewport after shifting.
        var postBlit = IntDamageRegion.of(clip).subtract(dstRect);

        // Compare scroll child content in the destination (shifted) space so surviving rows match at their new positions.
        var v = best.nextNode.viewport();
        var shiftedChildSpace = best.space.clip(v).translate(v.x() - best.nextNode.scrollX(), v.y() - best.nextNode.scrollY());
        var interiorLogical = DamageRegion.builder();
        if (best.oldNode.child() != best.nextNode.child()) {
            compareScrollChild(best.oldNode.child(), best.nextNode.child(), shiftedChildSpace, before, interiorLogical);
        }
        var interiorPhysical = toPhysicalRegion(interiorLogical.build(), scale, surfaceBounds).intersect(dstRect);
        postBlit = postBlit.union(interiorPhysical);

        // Collect normal damage outside the candidate ScrollNode, plus every node painted strictly above it
        // (both in the previous and current frames) so sticky headers, floating controls, and scrollbars never ghost.
        var outsideLogical = DamageRegion.builder();
        var overlayLogical = DamageRegion.builder();
        var tracker = new BlitWalkState(best.nextNode.nodeId());
        collectOutsideAndOverlays(previous.root(), current.root(), rootSpace, before, tracker, outsideLogical, overlayLogical);
        var outsidePhysical = toPhysicalRegion(outsideLogical.build(), scale, surfaceBounds);
        postBlit = postBlit.union(outsidePhysical);

        var overlayPhysical = toPhysicalRegion(overlayLogical.build(), scale, surfaceBounds).intersect(clip);
        if (!overlayPhysical.isEmpty()) {
            postBlit = postBlit.union(overlayPhysical);
            // Also repaint where old foreground pixels were shifted into by CopyRect.
            for (var r : overlayPhysical.rects()) {
                var shifted = shiftAndClip(r, best.shiftX, best.shiftY, dstRect);
                if (!shifted.isEmpty()) postBlit = postBlit.union(shifted);
            }
        }

        postBlit = postBlit.intersect(surfaceBounds);
        long clipArea = (long) clip.width() * clip.height();
        long clipDirty = postBlit.intersect(clip).totalPixels();
        if (clipDirty * 4L >= clipArea * 3L) {
            return null;
        }
        return new ScrollBlitPlan(List.of(copyRect), postBlit);
    }

    /// Valid integer scroll candidate discovered during scene comparison.
    @NotNullByDefault
    private record ScrollCandidate(ScrollNode oldNode, ScrollNode nextNode, Space space,
                                   IntRect clip, int shiftX, int shiftY, SoftwareCopyRect copyRect) {}

    /// Paint-order state separating nodes behind, inside, and strictly above the chosen {@link ScrollNode}.
    @NotNullByDefault
    private static final class BlitWalkState {
        /// Identifier of the chosen scroll node.
        final long targetId;
        /// Whether traversal has entered the target scroll node.
        boolean entered;
        /// Whether traversal has exited the target scroll node (all subsequent nodes are foreground overlays).
        boolean exited;

        /// Creates a walk state targeting {@code targetId}.
        BlitWalkState(long targetId) {
            this.targetId = targetId;
        }
    }

    /// Checks whether a finite value lies within {@link #INTEGER_EPSILON} of an integer.
    private static boolean isExactInteger(double value) {
        return Double.isFinite(value) && Math.abs(value - Math.rint(value)) <= INTEGER_EPSILON;
    }

    /// Converts a logical damage region to physical integer bounds by rounding outward.
    private static IntDamageRegion toPhysicalRegion(DamageRegion logical, double scale, IntRect surfaceBounds) {
        if (logical.isEmpty()) return IntDamageRegion.EMPTY;
        var out = IntDamageRegion.EMPTY;
        for (var r : logical.rects()) {
            var pr = toPhysicalRect(r, scale, surfaceBounds);
            if (!pr.isEmpty()) out = out.union(pr);
        }
        return out;
    }

    /// Converts a single logical rectangle to physical pixel coordinates by rounding outward and clamping.
    private static IntRect toPhysicalRect(Rect r, double scale, IntRect surfaceBounds) {
        if (r.isEmpty()) return IntRect.EMPTY;
        int left = (int) Math.floor(r.x() * scale);
        int top = (int) Math.floor(r.y() * scale);
        int right = (int) Math.ceil(r.maxX() * scale);
        int bottom = (int) Math.ceil(r.maxY() * scale);
        if (right <= left || bottom <= top) return IntRect.EMPTY;
        int x0 = Math.max(surfaceBounds.x(), left);
        int y0 = Math.max(surfaceBounds.y(), top);
        int x1 = Math.min(surfaceBounds.right(), right);
        int y1 = Math.min(surfaceBounds.bottom(), bottom);
        return x1 <= x0 || y1 <= y0 ? IntRect.EMPTY : new IntRect(x0, y0, x1 - x0, y1 - y0);
    }

    /// Shifts a physical rectangle by {@code (dx, dy)} and intersects it with {@code clip}.
    private static IntRect shiftAndClip(IntRect rect, int dx, int dy, IntRect clip) {
        long x0 = (long) rect.x() + dx;
        long y0 = (long) rect.y() + dy;
        long x1 = x0 + rect.width();
        long y1 = y0 + rect.height();
        int ix0 = (int) Math.max(clip.x(), x0);
        int iy0 = (int) Math.max(clip.y(), y0);
        int ix1 = (int) Math.min(clip.right(), x1);
        int iy1 = (int) Math.min(clip.bottom(), y1);
        return ix1 <= ix0 || iy1 <= iy0 ? IntRect.EMPTY : new IntRect(ix0, iy0, ix1 - ix0, iy1 - iy0);
    }

    /// Searches matching subtrees for the largest safe exact-integer {@link ScrollNode} translation candidate.
    private static @Nullable ScrollCandidate findBestScrollCandidate(
            SceneNode old, SceneNode next, Space space, EvaluatedPose pose, double scale,
            int surfaceWidth, int surfaceHeight, boolean safeAncestors, @Nullable ScrollCandidate best) {
        if (!safeAncestors || space.clip.isEmpty() || old == next || old.nodeId() != next.nodeId()) {
            return best;
        }
        if (old instanceof GroupNode a && next instanceof GroupNode b) {
            var ac = a.children();
            var bc = b.children();
            if (ac.size() == bc.size()) {
                for (int i = 0; i < ac.size(); i++) {
                    if (ac.get(i).nodeId() != bc.get(i).nodeId()) return best;
                }
                for (int i = 0; i < ac.size(); i++) {
                    best = findBestScrollCandidate(ac.get(i), bc.get(i), space, pose, scale,
                            surfaceWidth, surfaceHeight, true, best);
                }
            }
            return best;
        }
        if (old instanceof TransformNode a && next instanceof TransformNode b
                && a.transform().equals(b.transform()) && a.compositionSlot() == b.compositionSlot()) {
            return findBestScrollCandidate(a.child(), b.child(), space.transform(a, pose), pose, scale,
                    surfaceWidth, surfaceHeight, true, best);
        }
        if (old instanceof ClipNode a && next instanceof ClipNode b
                && a.clip().equals(b.clip()) && a.compositionSlot() == b.compositionSlot()) {
            boolean rectClip = a.effectiveClip(pose) instanceof RectClip;
            return findBestScrollCandidate(a.child(), b.child(), space.clip(a.effectiveClipBounds(pose)), pose, scale,
                    surfaceWidth, surfaceHeight, rectClip, best);
        }
        if (old instanceof LayerNode a && next instanceof LayerNode b
                && a.spec().equals(b.spec()) && a.compositionSlot() == b.compositionSlot()) {
            boolean safeLayer = a.effectiveOpacity(pose) == 1f
                    && a.spec().blendMode() == BlendMode.SRC_OVER
                    && a.spec().backdropBlurRadius() == 0f;
            return findBestScrollCandidate(a.child(), b.child(), space.clip(a.spec().bounds()), pose, scale,
                    surfaceWidth, surfaceHeight, safeLayer, best);
        }
        if (old instanceof ScrollNode a && next instanceof ScrollNode b && a.viewport().equals(b.viewport())) {
            boolean pureAxisAligned = space.b == 0.0 && space.c == 0.0 && space.a > 0.0 && space.d > 0.0;
            if (pureAxisAligned && (a.scrollX() != b.scrollX() || a.scrollY() != b.scrollY())) {
                var v = a.viewport();
                var clipped = space.project(v);
                if (!clipped.isEmpty()) {
                    double l = clipped.x() * scale;
                    double t = clipped.y() * scale;
                    double r = clipped.maxX() * scale;
                    double bt = clipped.maxY() * scale;
                    double sx = (a.scrollX() - b.scrollX()) * space.a * scale;
                    double sy = (a.scrollY() - b.scrollY()) * space.d * scale;
                    if (isExactInteger(l) && isExactInteger(t) && isExactInteger(r) && isExactInteger(bt)
                            && isExactInteger(sx) && isExactInteger(sy)) {
                        int clipX = (int) Math.rint(l);
                        int clipY = (int) Math.rint(t);
                        int clipR = (int) Math.rint(r);
                        int clipB = (int) Math.rint(bt);
                        int clipW = clipR - clipX;
                        int clipH = clipB - clipY;
                        int shiftX = (int) Math.rint(sx);
                        int shiftY = (int) Math.rint(sy);
                        if (clipX >= 0 && clipY >= 0 && clipR <= surfaceWidth && clipB <= surfaceHeight
                                && (shiftX != 0 || shiftY != 0)
                                && Math.abs(shiftX) < clipW && Math.abs(shiftY) < clipH) {
                            int copyW = clipW - Math.abs(shiftX);
                            int copyH = clipH - Math.abs(shiftY);
                            long copyArea = (long) copyW * copyH;
                            if (copyArea >= MIN_COPY_AREA_PIXELS) {
                                int srcX = clipX + Math.max(0, -shiftX);
                                int srcY = clipY + Math.max(0, -shiftY);
                                int dstX = clipX + Math.max(0, shiftX);
                                int dstY = clipY + Math.max(0, shiftY);
                                var cr = new SoftwareCopyRect(srcX, srcY, copyW, copyH, dstX, dstY);
                                if (cr.within(surfaceWidth, surfaceHeight)
                                        && (best == null || copyArea > best.copyRect.area())) {
                                    best = new ScrollCandidate(a, b, space,
                                            new IntRect(clipX, clipY, clipW, clipH), shiftX, shiftY, cr);
                                }
                            }
                        }
                    }
                }
            } else if (pureAxisAligned && a.scrollX() == b.scrollX() && a.scrollY() == b.scrollY()) {
                var v = a.viewport();
                return findBestScrollCandidate(a.child(), b.child(),
                        space.clip(v).translate(v.x() - a.scrollX(), v.y() - a.scrollY()),
                        pose, scale, surfaceWidth, surfaceHeight, true, best);
            }
        }
        return best;
    }

    /// Compares scroll content inside the post-scroll coordinate space so entering/leaving rows only damage their bounds.
    private static void compareScrollChild(SceneNode old, SceneNode next, Space nextSpace,
                                           EvaluatedPose pose, DamageRegion.Builder damage) {
        if (nextSpace.clip.isEmpty() || old == next) return;
        if (old.nodeId() == next.nodeId() && old instanceof GroupNode a && next instanceof GroupNode b) {
            var ac = a.children();
            var bc = b.children();
            var priorNodes = new NodeMap(ac.size());
            var nextNodes = new NodeMap(bc.size());
            for (var child : ac) {
                if (!priorNodes.putIfAbsent(child.nodeId(), child)) {
                    damage.add(nextSpace.clip);
                    return;
                }
            }
            for (var child : bc) {
                if (!nextNodes.putIfAbsent(child.nodeId(), child)) {
                    damage.add(nextSpace.clip);
                    return;
                }
            }
            long[] order = new long[ac.size()];
            int orderSize = 0;
            for (var child : ac) {
                if (nextNodes.containsKey(child.nodeId())) {
                    order[orderSize++] = child.nodeId();
                } else {
                    extent(child, nextSpace, pose, damage);
                }
            }
            int idx = 0;
            for (var child : bc) {
                @Nullable SceneNode prior = priorNodes.get(child.nodeId());
                if (prior == null) {
                    extent(child, nextSpace, pose, damage);
                } else if (order[idx++] != child.nodeId()) {
                    extent(prior, nextSpace, pose, damage);
                    extent(child, nextSpace, pose, damage);
                } else {
                    compare(prior, child, nextSpace, pose, pose, damage);
                }
            }
            return;
        }
        compare(old, next, nextSpace, pose, pose, damage);
    }

    /// Collects changed regions outside the chosen {@link ScrollNode} and bounds of every node painted after it.
    private static void collectOutsideAndOverlays(SceneNode old, SceneNode next, Space space, EvaluatedPose pose,
                                                  BlitWalkState state, DamageRegion.Builder outside,
                                                  DamageRegion.Builder overlays) {
        if (space.clip.isEmpty()) return;
        if (!state.entered && old.nodeId() == state.targetId && next.nodeId() == state.targetId
                && old instanceof ScrollNode && next instanceof ScrollNode) {
            state.entered = true;
            state.exited = true;
            return;
        }
        if (state.exited) {
            extent(old, space, pose, overlays);
            if (old != next) extent(next, space, pose, overlays);
            return;
        }
        if (old == next) return;
        if (old.nodeId() == next.nodeId()) {
            if (old instanceof GroupNode a && next instanceof GroupNode b) {
                var ac = a.children();
                var bc = b.children();
                if (ac.size() == bc.size()) {
                    boolean aligned = true;
                    for (int i = 0; i < ac.size(); i++) {
                        if (ac.get(i).nodeId() != bc.get(i).nodeId()) {
                            aligned = false;
                            break;
                        }
                    }
                    if (aligned) {
                        for (int i = 0; i < ac.size(); i++) {
                            collectOutsideAndOverlays(ac.get(i), bc.get(i), space, pose, state, outside, overlays);
                        }
                        return;
                    }
                }
                if (!state.entered) {
                    compareChildren(a, b, space, pose, pose, outside);
                } else {
                    extent(old, space, pose, overlays);
                    extent(next, space, pose, overlays);
                }
                return;
            }
            if (old instanceof TransformNode a && next instanceof TransformNode b
                    && a.transform().equals(b.transform()) && a.compositionSlot() == b.compositionSlot()) {
                collectOutsideAndOverlays(a.child(), b.child(), space.transform(a, pose), pose, state, outside, overlays);
                return;
            }
            if (old instanceof ClipNode a && next instanceof ClipNode b
                    && a.clip().equals(b.clip()) && a.compositionSlot() == b.compositionSlot()) {
                collectOutsideAndOverlays(a.child(), b.child(), space.clip(a.effectiveClipBounds(pose)), pose, state, outside, overlays);
                return;
            }
            if (old instanceof LayerNode a && next instanceof LayerNode b
                    && a.spec().equals(b.spec()) && a.compositionSlot() == b.compositionSlot()) {
                collectOutsideAndOverlays(a.child(), b.child(), space.clip(a.spec().bounds()), pose, state, outside, overlays);
                return;
            }
            if (old instanceof ScrollNode a && next instanceof ScrollNode b
                    && a.viewport().equals(b.viewport()) && a.scrollX() == b.scrollX() && a.scrollY() == b.scrollY()) {
                var v = a.viewport();
                collectOutsideAndOverlays(a.child(), b.child(),
                        space.clip(v).translate(v.x() - a.scrollX(), v.y() - a.scrollY()),
                        pose, state, outside, overlays);
                return;
            }
        }
        compare(old, next, space, pose, pose, outside);
    }
}
