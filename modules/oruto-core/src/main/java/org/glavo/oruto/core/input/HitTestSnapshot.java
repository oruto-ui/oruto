package org.glavo.oruto.core.input;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.internal.PaintOrder;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.scroll.ScrollableViewport;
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

    /// Absolute document offsets, including any outer scroll viewports.
    @NotNullByDefault
    private record ScrollContext(MountId viewport, double x, double y, @Nullable ScrollContext parent) {}

    /// All parts of the same widget share one scroll context.
    @NotNullByDefault
    private record Position(int index, @Nullable ScrollContext scroll) {}

    /// Captured part declarations shared with focus and semantic projection.
    private final @Unmodifiable Map<Widget, @Unmodifiable List<SubPart>> parts;
    /// Minimum touch diameter in logical units.
    private static final float TOUCH_RADIUS = 22;
    /// Logical publication and native surface generation.
    private final long commitVersion, surfaceGeneration;
    /// Advances once per publication with changed viewport offsets.
    private final long scrollEpoch;
    /// Logical viewport used by the matching scene.
    private final Size viewportSize;
    /// Device pixels per logical unit.
    private final float scaleFactor;
    /// Each widget is immediately followed by its parts in paint order.
    private final @Unmodifiable List<HitTestEntry> entries;
    /// Original navigation order when local stacking changes visual traversal.
    private final @Unmodifiable List<HitTestEntry> documentEntries;
    /// Identity lookup avoids component equality and per-event composite keys.
    private final @Unmodifiable Map<Widget, Position> positions;
    /// Bounds of modal interceptors only.
    private final @Unmodifiable List<Integer> barriers;

    /// Captures all geometry before atomic publication, after layout and snapping.
    public HitTestSnapshot(long commitVersion, long surfaceGeneration, Size viewportSize,
                           float scaleFactor, @Nullable Widget root) {
        this(commitVersion, surfaceGeneration, viewportSize, scaleFactor, root, null);
    }

    /// Open overlays interested in outside presses.
    private final @Unmodifiable List<Widget> overlays;

    /// Open overlays at publication.
    public @Unmodifiable List<Widget> overlays() {
        return overlays;
    }

    /// Compares offsets against the last accepted geometry without retaining the previous frame.
    public HitTestSnapshot(long commitVersion, long surfaceGeneration, Size viewportSize,
                           float scaleFactor, @Nullable Widget root, @Nullable HitTestSnapshot previous) {
        this(commitVersion, surfaceGeneration, viewportSize, scaleFactor, root, previous, null);
    }

    /// Shares the visual ordering of the current projection.
    public HitTestSnapshot(long commitVersion, long surfaceGeneration, Size viewportSize,
                           float scaleFactor, @Nullable Widget root, @Nullable HitTestSnapshot previous,
                           @Nullable PaintOrder precomputedOrder) {
        this.commitVersion = commitVersion;
        this.surfaceGeneration = surfaceGeneration;
        this.viewportSize = viewportSize;
        this.scaleFactor = scaleFactor;
        var list = new ArrayList<HitTestEntry>();
        var descriptors = new IdentityHashMap<Widget, @Unmodifiable List<SubPart>>();
        var index = new IdentityHashMap<Widget, Position>();
        var order = precomputedOrder == null ? new PaintOrder() : precomputedOrder;
        if (root != null) {
            if (precomputedOrder == null) order.index(root);
            collect(root, 0, 0, new Rect(0, 0, viewportSize.width(), viewportSize.height()), false, null,
                    list, descriptors, index, order);
        }
        overlays = order.overlays();
        parts = Collections.unmodifiableMap(descriptors);
        long priorEpoch = previous == null ? 0 : previous.scrollEpoch;
        boolean moved = false;
        boolean localOrder = false;
        var modal = new ArrayList<Integer>();
        for (int i = 0; i < list.size(); i++) {
            var e = list.get(i);
            localOrder |= e.widget().hasLocalPaintPriority();
            if (!moved && e.widget().isViewportClipBoundary()) {
                var current = Objects.requireNonNull(index.get(e.widget()).scroll());
                @Nullable ScrollContext prior = previous == null ? null : previous.context(e.widget());
                moved = prior == null || !prior.viewport().equals(current.viewport())
                        ? current.x() != 0 || current.y() != 0
                        : current.x() != prior.x() || current.y() != prior.y();
            }
            if (e.policy() == HitTestPolicy.MODAL_BARRIER) modal.add(i);
        }
        scrollEpoch = moved ? Math.incrementExact(priorEpoch) : priorEpoch;
        entries = List.copyOf(list);
        positions = Collections.unmodifiableMap(index);
        barriers = List.copyOf(modal);
        if (localOrder && root != null) {
            var document = new ArrayList<HitTestEntry>(entries.size());
            collectDocument(root, document);
            documentEntries = List.copyOf(document);
        } else {
            documentEntries = entries;
        }
    }

    /// Reuses the frozen geometry and keeps each control's parts next to its owner.
    private void collectDocument(Widget widget, List<HitTestEntry> document) {
        int i = Objects.requireNonNull(positions.get(widget)).index();
        while (i < entries.size() && entries.get(i).widget() == widget) document.add(entries.get(i++));
        for (var child : widget.children()) collectDocument(child, document);
    }

    /// Navigation and accessibility order, independent of local viewport elevation.
    public @Unmodifiable List<HitTestEntry> documentEntries() { return documentEntries; }

    /// Applies exactly one translation at each scroll-space boundary.
    private static void collect(Widget widget, double dx, double dy, Rect clip, boolean disabled,
                                @Nullable ScrollContext context, List<HitTestEntry> out,
                                Map<Widget, @Unmodifiable List<SubPart>> descriptors, Map<Widget, Position> index,
                                PaintOrder order) {
        var box = PaintOrder.bounds(widget);
        double x = dx + box.x(), y = dy + box.y();
        var world = new Rect((float) x, (float) y, box.width(), box.height());
        disabled |= widget.isDisabled();
        var policy = widget.hitTestPolicy();
        if (widget instanceof ScrollableViewport viewport) {
            // Epochs follow absolute travel even when placement rebases the document origin.
            @Nullable var hx = viewport.horizontalScrollPosition();
            @Nullable var vy = viewport.verticalScrollPosition();
            context = new ScrollContext(widget.mountId(), hx == null ? 0 : hx.offset(), vy == null ? 0 : vy.offset(), context);
            dx = x - viewport.scrollTranslationX();
            dy = y - viewport.scrollTranslationY();
        } else if (widget.isViewportClipBoundary()) {
            context = new ScrollContext(widget.mountId(), widget.viewportOffsetX(), widget.viewportOffsetY(), context);
            dx = x;
            dy = y;
        }
        index.put(widget, new Position(out.size(), context));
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
                            disabled || widget.isPartDisabled(part.id())
                            || (control.partPseudoStateMask(part.id()) & PseudoState.DISABLED.mask()) != 0,
                            part.touchSlopEnabled()));
                }
            } catch (RuntimeException failure) {
                throw new PartFailure(widget, failure);
            }
        }
        if (widget.isViewportClipBoundary() || widget instanceof Box b && b.clipContent()) clip = clip.intersect(world);
        for (var child : order.children(widget)) {
            collect(child, dx, dy, clip, disabled, context, out, descriptors, index, order);
        }
    }

    /// Monotonic scroll revision shared with the published scene's geometry.
    public long scrollEpoch() {
        return scrollEpoch;
    }

    /// Frozen scroll ancestry for a widget and all of its parts.
    private @Nullable ScrollContext context(Widget widget) {
        @Nullable Position position = positions.get(widget);
        return position == null ? null : position.scroll();
    }

    /// Speculative clicks require resynchronization anywhere inside a scroll viewport.
    public boolean inScrollContext(Widget widget) {
        return context(widget) != null;
    }

    /// An unrelated viewport can advance the global epoch without moving this target.
    boolean sameScrollContext(HitTestSnapshot previous, Widget widget) {
        return Objects.equals(context(widget), previous.context(widget));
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
        @Nullable Position start = positions.get(widget);
        if (start == null) return -1;
        for (int i = start.index(); i < entries.size(); i++) {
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

    /// Tests whether a widget is an ancestor of or equal to the given branch.
    private static boolean within(Widget widget, Widget branch) {
        for (@Nullable Widget w = widget; w != null; w = w.parent()) {
            if (w == branch) return true;
        }
        return false;
    }

    /// Higher barriers also prevent targets behind them from extending touch slop outside the modal.
    private boolean covered(int index, float x, float y) {
        return covered(index, x, y, null);
    }

    /// Tests barriers above the target while optionally ignoring barriers inside an unmounting branch.
    private boolean covered(int index, float x, float y, @Nullable Widget ignoredBranch) {
        for (int i = barriers.size() - 1; i >= 0; i--) {
            int next = barriers.get(i);
            if (next <= index) break;
            var barrier = entries.get(next);
            if (ignoredBranch != null && within(barrier.widget(), ignoredBranch)) continue;
            if (barrier.worldBounds().contains(x, y) && barrier.clipBounds().contains(x, y)) return true;
        }
        return false;
    }

    /// Revalidates live ownership and enabled ancestors for actions, capture and focus.
    public boolean isBlocked(Widget widget, @Nullable PartId part) {
        return isBlocked(widget, part, null);
    }

    /// Revalidates ownership while ignoring modal barriers owned by an unmounting branch.
    public boolean isBlockedIgnoring(Widget widget, @Nullable PartId part, Widget ignoredBranch) {
        return isBlocked(widget, part, ignoredBranch);
    }

    /// Checks live state, part disabled flags, ancestors, and covering modal barriers.
    private boolean isBlocked(Widget widget, @Nullable PartId part, @Nullable Widget ignoredBranch) {
        int index = position(widget, part);
        if (index < 0 || !widget.isMounted()) return true;
        var entry = entries.get(index);
        if (!entry.mountId().equals(widget.mountId()) || entry.disabled()) return true;
        if (part != null && (widget.isPartDisabled(part)
                || widget instanceof Control<?, ?> control
                        && (control.partPseudoStateMask(part) & PseudoState.DISABLED.mask()) != 0)) {
            return true;
        }
        for (@Nullable Widget node = widget; node != null; node = node.parent()) {
            if (node.isDisabled()) return true;
        }
        var bounds = entry.worldBounds();
        var visible = bounds.intersect(entry.clipBounds());
        if (!visible.isEmpty()) {
            if (covered(index, visible.centerX(), visible.centerY(), ignoredBranch)) return true;
        } else if (covered(index, bounds.centerX(), bounds.centerY(), ignoredBranch)) {
            return true;
        } else if (!barriers.isEmpty()) {
            // A scrolled-offscreen widget behind a modal barrier must still be blocked.
            var clip = entry.clipBounds();
            if (!clip.isEmpty() && covered(index, clip.centerX(), clip.centerY(), ignoredBranch)) {
                return true;
            }
        }
        return false;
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

    /// Searches below a prior translucent hit. Direct hits always win over unrelated touch-slop hits,
    /// without allowing an ancestor container or owning control body to override a descendant or part slop hit.
    public int hitIndex(float x, float y, PointerKind kind, int beforeExclusive) {
        int best = -1;
        double distance = Double.POSITIVE_INFINITY;
        for (int i = beforeExclusive - 1; i >= 0; i--) {
            var e = entries.get(i);
            if (e.policy() == HitTestPolicy.PASSTHROUGH || !inside(e, x, y, kind)) continue;
            var b = e.worldBounds();
            boolean direct = kind != PointerKind.TOUCH || !e.touchSlopEnabled()
                    || e.policy() == HitTestPolicy.MODAL_BARRIER || b.contains(x, y);
            if (direct) {
                if (best >= 0 && e.policy() != HitTestPolicy.MODAL_BARRIER
                        && isAncestorOrOwningWidget(e, entries.get(best))) {
                    continue;
                }
                return i;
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

    /// Returns true when candidate is an ancestor widget of target, or the whole widget owning target's part.
    private static boolean isAncestorOrOwningWidget(HitTestEntry candidate, HitTestEntry target) {
        var widget = candidate.widget();
        if (widget == target.widget()) return candidate.partId() == null && target.partId() != null;
        for (@Nullable var p = target.widget().parent(); p != null; p = p.parent()) {
            if (p == widget) return true;
        }
        return false;
    }

    /// Topmost geometric hit, or null outside all interactive regions.
    public @Nullable HitTestEntry hitTest(float x, float y, PointerKind kind) {
        int index = hitIndex(x, y, kind, entries.size());
        return index < 0 ? null : entries.get(index);
    }

    /// Republishes immutable geometry for paint-only updates.
    public HitTestSnapshot withVersion(long version) {
        return new HitTestSnapshot(this, version);
    }

    /// Shares all geometry with the previous publication.
    private HitTestSnapshot(HitTestSnapshot previous, long version) {
        commitVersion = version;
        surfaceGeneration = previous.surfaceGeneration;
        scrollEpoch = previous.scrollEpoch;
        viewportSize = previous.viewportSize;
        scaleFactor = previous.scaleFactor;
        entries = previous.entries;
        documentEntries = previous.documentEntries;
        positions = previous.positions;
        barriers = previous.barriers;
        overlays = previous.overlays;
        parts = previous.parts;
    }
}
