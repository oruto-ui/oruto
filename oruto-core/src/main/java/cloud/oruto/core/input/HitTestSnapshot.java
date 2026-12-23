package cloud.oruto.core.input;

import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.control.Control;
import cloud.oruto.core.control.PartId;
import cloud.oruto.core.control.SubPart;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.ScrollView;
import cloud.oruto.core.widgets.VirtualList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable paint-order index in logical viewport coordinates. Geometry queries never inspect live state.
@SuppressWarnings("exports")
@NotNullByDefault
public final class HitTestSnapshot {
    /// Identifies a skin whose part declaration failed during projection.
    @NotNullByDefault
    public static final class PartFailure extends RuntimeException {
        /// Control to route to its nearest boundary.
        private final Widget owner;

        /// Keeps the original diagnostic available.
        private PartFailure(Widget owner, RuntimeException failure) {
            super(failure);
            this.owner = owner;
        }

        /// Failed control.
        public Widget owner() {
            return owner;
        }

        /// Failure raised by the skin.
        public RuntimeException failure() {
            return (RuntimeException) getCause();
        }
    }

    /// Captured part declarations shared with focus and semantic projection.
    private final @Unmodifiable Map<Widget, @Unmodifiable List<SubPart>> parts;
    /// Minimum touch diameter in logical units.
    private static final float TOUCH_RADIUS = 22;
    /// Logical publication and native surface generation.
    private final long commitVersion, surfaceGeneration;
    /// Logical viewport used by the matching scene.
    private final Size viewportSize;
    /// Device pixels per logical unit.
    private final float scaleFactor;
    /// Each widget is immediately followed by its parts in paint order.
    private final @Unmodifiable List<HitTestEntry> entries;
    /// Identity lookup avoids component equality and per-event composite keys.
    private final @Unmodifiable Map<Widget, Integer> positions;
    /// Bounds of modal interceptors only.
    private final @Unmodifiable List<Integer> barriers;

    /// Captures all geometry before atomic publication, after layout and snapping.
    public HitTestSnapshot(long commitVersion, long surfaceGeneration, Size viewportSize,
                           float scaleFactor, @Nullable Widget root) {
        this.commitVersion = commitVersion;
        this.surfaceGeneration = surfaceGeneration;
        this.viewportSize = viewportSize;
        this.scaleFactor = scaleFactor;
        var list = new ArrayList<HitTestEntry>();
        var descriptors = new IdentityHashMap<Widget, @Unmodifiable List<SubPart>>();
        if (root != null) {
            collect(root, 0, 0, new Rect(0, 0, viewportSize.width(), viewportSize.height()), false, list, descriptors);
        }
        parts = Collections.unmodifiableMap(descriptors);
        var index = new IdentityHashMap<Widget, Integer>();
        var modal = new ArrayList<Integer>();
        for (int i = 0; i < list.size(); i++) {
            var e = list.get(i);
            if (e.partId() == null) index.put(e.widget(), i);
            if (e.policy() == HitTestPolicy.MODAL_BARRIER) modal.add(i);
        }
        entries = List.copyOf(list);
        positions = Collections.unmodifiableMap(index);
        barriers = List.copyOf(modal);
    }

    /// Applies exactly one translation at each scroll-space boundary.
    private static void collect(Widget widget, double dx, double dy, Rect clip, boolean disabled,
                                List<HitTestEntry> out, Map<Widget, @Unmodifiable List<SubPart>> descriptors) {
        var box = Objects.requireNonNull(widget.layoutGeometry()).snappedLogicalBounds();
        double x = dx + box.x(), y = dy + box.y();
        var world = new Rect((float) x, (float) y, box.width(), box.height());
        disabled |= widget.isDisabled();
        var policy = widget.hitTestPolicy();
        out.add(new HitTestEntry(widget, widget.mountId(), null, world, clip, policy, disabled,
                widget.touchSlopEnabled()));
        if (widget instanceof Control<?, ?> control) {
            try {
                var declarations = control.subParts();
                if (!declarations.isEmpty()) descriptors.put(widget, declarations);
                for (int i = 0; i < declarations.size(); i++) {
                    var part = declarations.get(i);
                    for (int j = 0; j < i; j++) {
                        if (part.id() == declarations.get(j).id()) throw new IllegalArgumentException("Duplicate PartId");
                    }
                    var b = part.localBounds();
                    var bounds = new Rect((float) (x + b.x()), (float) (y + b.y()), b.width(), b.height());
                    out.add(new HitTestEntry(widget, widget.mountId(), part.id(), bounds, clip, policy,
                            disabled, part.touchSlopEnabled()));
                }
            } catch (RuntimeException failure) {
                throw new PartFailure(widget, failure);
            }
        }
        if (widget.isViewportClipBoundary() || widget instanceof Box b && b.clipContent()) clip = clip.intersect(world);
        if (widget instanceof ScrollView scroll) {
            dx = x - scroll.scrollX();
            dy = y - scroll.scrollY();
        } else if (widget instanceof VirtualList<?> list) {
            dx = x;
            dy = y - list.localScrollOffset();
        }
        for (var child : widget.children()) collect(child, dx, dy, clip, disabled, out, descriptors);
    }

    /// Descriptor frozen at the same version as its hit bounds.
    public @Nullable SubPart part(Widget widget, PartId id) {
        @Nullable @Unmodifiable List<SubPart> list = parts.get(widget);
        if (list != null) {
            for (int i = 0; i < list.size(); i++) if (list.get(i).id() == id) return list.get(i);
        }
        return null;
    }

    /// Version of the matching immutable scene.
    public long commitVersion() {
        return commitVersion;
    }

    /// Physical surface identity at publication.
    public long surfaceGeneration() {
        return surfaceGeneration;
    }

    /// Logical dimensions of the surface.
    public Size viewportSize() {
        return viewportSize;
    }

    /// Device mapping shared with layout.
    public float scaleFactor() {
        return scaleFactor;
    }

    /// Includes transparent wrappers for coordinate-free navigation.
    public @Unmodifiable List<HitTestEntry> entries() {
        return entries;
    }

    /// Finds the published position of one captured generation or part.
    private int position(Widget widget, @Nullable PartId part) {
        @Nullable Integer start = positions.get(widget);
        if (start == null) return -1;
        for (int i = start; i < entries.size(); i++) {
            var entry = entries.get(i);
            if (entry.widget() != widget) break;
            if (entry.partId() == part) return i;
        }
        return -1;
    }

    /// Returns null when the requested widget or part was not projected.
    public @Nullable HitTestEntry entry(Widget widget, @Nullable PartId part) {
        int index = position(widget, part);
        return index < 0 ? null : entries.get(index);
    }

    /// Higher barriers also prevent targets behind them from extending touch slop outside the modal.
    private boolean covered(int index, float x, float y) {
        for (int i = barriers.size() - 1; i >= 0; i--) {
            int next = barriers.get(i);
            if (next <= index) break;
            var barrier = entries.get(next);
            if (barrier.worldBounds().contains(x, y) && barrier.clipBounds().contains(x, y)) return true;
        }
        return false;
    }

    /// Revalidates live ownership and enabled ancestors for actions, capture and focus.
    public boolean isBlocked(Widget widget, @Nullable PartId part) {
        int index = position(widget, part);
        if (index < 0 || !widget.isMounted()) return true;
        var entry = entries.get(index);
        if (!entry.mountId().equals(widget.mountId()) || entry.disabled()) return true;
        for (@Nullable Widget node = widget; node != null; node = node.parent()) {
            if (node.isDisabled()) return true;
        }
        var bounds = entry.worldBounds();
        return covered(index, bounds.centerX(), bounds.centerY());
    }

    /// Tests clipped geometry without allocating expanded rectangles.
    public boolean inside(HitTestEntry entry, float x, float y, PointerKind kind) {
        Rect bounds = entry.worldBounds();
        if (!entry.clipBounds().contains(x, y) || bounds.isEmpty()) return false;
        if (bounds.contains(x, y)) return true;
        if (kind != PointerKind.TOUCH || !entry.touchSlopEnabled()
                || entry.policy() == HitTestPolicy.MODAL_BARRIER || !bounds.intersects(entry.clipBounds())) return false;
        float halfW = Math.max(TOUCH_RADIUS, bounds.width() / 2);
        float halfH = Math.max(TOUCH_RADIUS, bounds.height() / 2);
        float dx = x - bounds.centerX(), dy = y - bounds.centerY();
        return dx >= -halfW && dx < halfW && dy >= -halfH && dy < halfH;
    }

    /// Searches below a prior translucent hit. Tied touch distances favor the topmost part.
    public int hitIndex(float x, float y, PointerKind kind, int beforeExclusive) {
        int best = -1;
        double distance = Double.POSITIVE_INFINITY;
        for (int i = beforeExclusive - 1; i >= 0; i--) {
            var e = entries.get(i);
            if (e.policy() == HitTestPolicy.PASSTHROUGH || !inside(e, x, y, kind)) continue;
            var b = e.worldBounds();
            if (kind != PointerKind.TOUCH || !e.touchSlopEnabled() || e.policy() == HitTestPolicy.MODAL_BARRIER) {
                return best < 0 ? i : best;
            }
            if (!b.contains(x, y) && covered(i, b.centerX(), b.centerY())) continue;
            double dx = x - b.centerX(), dy = y - b.centerY();
            double squared = dx * dx + dy * dy;
            if (squared < distance) {
                best = i;
                distance = squared;
            }
        }
        return best;
    }

    /// Topmost geometric hit, or null outside all interactive regions.
    public @Nullable HitTestEntry hitTest(float x, float y, PointerKind kind) {
        int index = hitIndex(x, y, kind, entries.size());
        return index < 0 ? null : entries.get(index);
    }
}
