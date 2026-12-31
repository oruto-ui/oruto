package org.glavo.oruto.core.component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.internal.CoreInternalAccess;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.core.widgets.Alignment;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.core.widgets.PortalKey;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Named physical layout slot receiving projected {@link PortalWidget} carriers without taking logical ownership.
@NotNullByDefault
public final class PortalTargetWidget extends ContainerWidget {
    /// Physical arrangement mode applied to active projected children.
    @NotNullByDefault
    public enum LayoutMode {
        /// Overlay active projected children at the same origin.
        STACK,
        /// Arrange active projected children horizontally with {@link #gap}.
        ROW,
        /// Arrange active projected children vertically with {@link #gap}.
        COLUMN
    }

    /// Slot key registered with the enclosing {@link PortalRegistry}.
    private final PortalKey key;
    /// Physical arrangement mode.
    private final LayoutMode mode;
    /// Spacing inserted between consecutive active children in {@link LayoutMode#ROW} and {@link LayoutMode#COLUMN}.
    private float gap;
    /// Main-axis distribution for row/column layouts.
    private MainAxisAlignment mainAxisAlignment = MainAxisAlignment.START;
    /// Cross-axis alignment for row/column layouts.
    private CrossAxisAlignment crossAxisAlignment = CrossAxisAlignment.START;
    /// Anchor alignment for {@link LayoutMode#STACK}.
    private Alignment alignment = Alignment.TOP_LEFT;
    /// Optional fallback content shown strictly while zero projected portals are visible.
    private @Nullable WidgetSource emptyFallbackSource;
    /// Retained activity wrapping the optional empty fallback while mounted.
    private @Nullable ActivityWidget fallbackActivity;
    /// Registry active for the current mount.
    private @Nullable PortalRegistry registry;

    /// Constructs a target slot for {@code key} arranged using {@code mode}.
    private PortalTargetWidget(PortalKey key, LayoutMode mode) {
        this.key = Objects.requireNonNull(key, "key");
        this.mode = Objects.requireNonNull(mode, "mode");
    }

    /// Creates a stacked portal target slot for {@code key}.
    public static PortalTargetWidget stack(PortalKey key) {
        return new PortalTargetWidget(key, LayoutMode.STACK);
    }

    /// Creates a horizontal row portal target slot for {@code key}.
    public static PortalTargetWidget row(PortalKey key) {
        return new PortalTargetWidget(key, LayoutMode.ROW);
    }

    /// Creates a vertical column portal target slot for {@code key}.
    public static PortalTargetWidget column(PortalKey key) {
        return new PortalTargetWidget(key, LayoutMode.COLUMN);
    }

    /// Returns the slot key served by this target.
    public PortalKey key() {
        return key;
    }

    /// Returns the layout mode used to arrange active projected children.
    public LayoutMode layoutMode() {
        return mode;
    }

    /// Configures spacing between consecutive active children in row or column layouts.
    public PortalTargetWidget gap(float gap) {
        checkMutation();
        if (Float.isNaN(gap) || Float.isInfinite(gap) || gap < 0f) {
            throw new IllegalArgumentException("gap must be finite and >= 0, got " + gap);
        }
        if (this.gap != gap) {
            this.gap = gap;
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Configures main-axis distribution for row or column layouts.
    public PortalTargetWidget mainAxisAlignment(MainAxisAlignment alignment) {
        checkMutation();
        Objects.requireNonNull(alignment, "alignment");
        if (this.mainAxisAlignment != alignment) {
            this.mainAxisAlignment = alignment;
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Configures cross-axis alignment for row or column layouts.
    public PortalTargetWidget crossAxisAlignment(CrossAxisAlignment alignment) {
        checkMutation();
        Objects.requireNonNull(alignment, "alignment");
        if (this.crossAxisAlignment != alignment) {
            this.crossAxisAlignment = alignment;
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Configures anchor alignment for stack layouts.
    public PortalTargetWidget alignment(Alignment alignment) {
        checkMutation();
        Objects.requireNonNull(alignment, "alignment");
        if (this.alignment != alignment) {
            this.alignment = alignment;
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Configures fallback content displayed strictly while no projected portal is visibly active.
    public PortalTargetWidget emptyFallback(@Nullable WidgetSource fallback) {
        checkBeforeMount();
        this.emptyFallbackSource = fallback;
        return this;
    }

    /// Reports whether at least one projected portal carrier inside this target is currently visible.
    public boolean hasVisibleProjected() {
        for (int i = 0, count = children.size(); i < count; i++) {
            if (children.get(i) instanceof MovableContent mc && isCarrierVisible(mc)) {
                return true;
            }
        }
        return false;
    }

    /// Checks whether a projected carrier's inner activity is currently {@link ActivityMode#VISIBLE}.
    private static boolean isCarrierVisible(MovableContent carrier) {
        return !carrier.children.isEmpty()
                && carrier.children.getFirst() instanceof ActivityWidget act
                && act.mode() == ActivityMode.VISIBLE;
    }

    /// Synchronizes empty-fallback visibility and invalidates layout, paint, semantics, and hit testing.
    void onProjectedChanged() {
        syncFallback();
        if (isMounted()) {
            markHitGeometryDirty();
            host().markDirtyInternal(this, DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
        }
    }

    /// Updates the fallback activity strictly based on {@link #hasVisibleProjected()}.
    private void syncFallback() {
        if (fallbackActivity != null && fallbackActivity.isMounted()) {
            CoreInternalAccess.setActivityVisible(fallbackActivity, !hasVisibleProjected());
        }
    }

    /// Reorders projected carriers deterministically by {@code (order, logicalTreeOrder)}.
    void sortProjectedChildren() {
        if (!isMounted() || children.size() <= 1) return;
        var projected = new ArrayList<MovableContent>(children.size());
        var others = new ArrayList<Widget>(1);
        for (int i = 0, count = children.size(); i < count; i++) {
            var child = children.get(i);
            if (child instanceof MovableContent mc && mc.logicalOwner() instanceof PortalWidget) {
                projected.add(mc);
            } else {
                others.add(child);
            }
        }
        if (projected.size() <= 1) return;
        projected.sort(Comparator.comparingInt((MovableContent mc) ->
                        ((PortalWidget) Objects.requireNonNull(mc.logicalOwner())).order())
                .thenComparing((a, b) -> compareLogicalOrder(
                        Objects.requireNonNull(a.logicalOwner()),
                        Objects.requireNonNull(b.logicalOwner()))));
        var next = new ArrayList<Widget>(projected.size() + others.size());
        next.addAll(projected);
        next.addAll(others);
        boolean changed = false;
        for (int i = 0; i < next.size(); i++) {
            if (children.get(i) != next.get(i)) {
                changed = true;
                break;
            }
        }
        if (changed) {
            host().reorderContainerChildren(this, List.copyOf(next));
        }
    }

    /// Compares two widgets by logical document tree order via their lowest common logical ancestor.
    private static int compareLogicalOrder(Widget a, Widget b) {
        if (a == b) return 0;
        int depthA = logicalDepth(a);
        int depthB = logicalDepth(b);
        Widget curA = a;
        Widget curB = b;
        while (depthA > depthB) {
            @Nullable Widget parent = MountTransactionCoordinator.logicalParent(curA);
            if (parent == null) break;
            curA = parent;
            depthA--;
        }
        while (depthB > depthA) {
            @Nullable Widget parent = MountTransactionCoordinator.logicalParent(curB);
            if (parent == null) break;
            curB = parent;
            depthB--;
        }
        while (curA != curB) {
            @Nullable Widget parentA = MountTransactionCoordinator.logicalParent(curA);
            @Nullable Widget parentB = MountTransactionCoordinator.logicalParent(curB);
            if (parentA == null || parentB == null) {
                return Long.compare(a.nodeId(), b.nodeId());
            }
            if (parentA == parentB) {
                int idxA = parentA.children.indexOf(curA);
                int idxB = parentB.children.indexOf(curB);
                if (idxA >= 0 && idxB >= 0 && idxA != idxB) {
                    return Integer.compare(idxA, idxB);
                }
                return Long.compare(a.nodeId(), b.nodeId());
            }
            curA = parentA;
            curB = parentB;
        }
        return Integer.compare(logicalDepth(a), logicalDepth(b));
    }

    /// Counts logical ancestors from {@code node} to the root, crossing portal boundaries.
    private static int logicalDepth(Widget node) {
        int depth = 0;
        for (@Nullable Widget p = MountTransactionCoordinator.logicalParent(node);
             p != null;
             p = MountTransactionCoordinator.logicalParent(p)) {
            depth++;
        }
        return depth;
    }

    /// Exposes only visible projected carriers, or the empty fallback when none are visible.
    @Override
    public @Unmodifiable List<Widget> activeChildren() {
        List<Widget> visible = null;
        for (int i = 0, count = children.size(); i < count; i++) {
            var child = children.get(i);
            if (child instanceof MovableContent mc && isCarrierVisible(mc)) {
                if (visible == null) visible = new ArrayList<>(count);
                visible.add(mc);
            }
        }
        if (visible != null) {
            return List.copyOf(visible);
        }
        if (fallbackActivity != null) {
            return List.of(fallbackActivity);
        }
        return List.of();
    }

    /// Registers this target in the enclosing registry and mounts any configured fallback.
    @Override
    void attach() {
        registry = PortalRegistry.resolve(this);
        registry.registerTarget(key, this);
        if (emptyFallbackSource != null) {
            var fallback = emptyFallbackSource.materialize();
            fallbackActivity = ActivityWidget.of(
                    hasVisibleProjected() ? ActivityMode.HIDDEN : ActivityMode.VISIBLE,
                    fallback);
            host().replace(this, List.of(fallbackActivity));
        }
    }

    /// Synchronizes fallback visibility once frame-1 portal projections settle.
    @Override
    void reconcile() {
        syncFallback();
    }

    /// Unregisters and parks live projected carriers back into their logical owners before child disposal.
    @Override
    void beforeDisposeChildren() {
        if (registry != null) {
            registry.unregisterTarget(key, this);
        }
        if (children.isEmpty()) return;
        var snapshot = List.copyOf(children);
        for (int i = 0; i < snapshot.size(); i++) {
            var child = snapshot.get(i);
            if (child instanceof MovableContent mc && mc.logicalOwner() instanceof PortalWidget owner && owner.isMounted()) {
                host().parkPortalCarrier(this, owner, mc);
                owner.onTargetUnmounted();
            }
        }
    }

    /// Clears target-local references after unmount.
    @Override
    void detach() {
        if (registry != null) {
            registry.unregisterTarget(key, this);
        }
        registry = null;
        fallbackActivity = null;
        clearGenerated();
    }

    /// Lays out only active projected children (or the empty fallback when none are visible).
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var active = activeChildren();
        if (active.isEmpty()) {
            return LayoutMetrics.of(limits.minWidth(), limits.minHeight());
        }
        return switch (mode) {
            case STACK -> measureStack(cx, limits, active);
            case ROW -> measureLinear(cx, limits, active, true);
            case COLUMN -> measureLinear(cx, limits, active, false);
        };
    }

    /// Measures active children stacked at the shared anchor.
    private LayoutMetrics measureStack(LayoutContext cx, BoxConstraints limits, List<Widget> active) {
        var loose = limits.loosen();
        float w = limits.minWidth();
        float h = limits.minHeight();
        for (int i = 0; i < active.size(); i++) {
            var child = active.get(i);
            var m = cx.layout(child, loose, cx.parentUsesBaseline() && i == 0);
            w = Math.max(w, m.width());
            h = Math.max(h, m.height());
        }
        float alphabetic = Float.NaN;
        float central = Float.NaN;
        float ax = alignX(alignment);
        float ay = alignY(alignment);
        for (int i = 0; i < active.size(); i++) {
            var child = active.get(i);
            var m = cx.metrics(child);
            float x = (w - m.width()) * ax;
            float y = (h - m.height()) * ay;
            cx.place(child, x, y);
            if (i == 0) {
                alphabetic = y + m.alphabeticBaseline();
                central = x + m.centralBaseline();
            }
        }
        return new LayoutMetrics(w, h, alphabetic, central);
    }

    /// Maps an {@link Alignment} anchor to its horizontal fraction in {@code [0, 1]}.
    private static float alignX(Alignment alignment) {
        return switch (alignment) {
            case TOP_LEFT, CENTER_LEFT, BOTTOM_LEFT -> 0f;
            case TOP_CENTER, CENTER, BOTTOM_CENTER -> 0.5f;
            case TOP_RIGHT, CENTER_RIGHT, BOTTOM_RIGHT -> 1f;
        };
    }

    /// Maps an {@link Alignment} anchor to its vertical fraction in {@code [0, 1]}.
    private static float alignY(Alignment alignment) {
        return switch (alignment) {
            case TOP_LEFT, TOP_CENTER, TOP_RIGHT -> 0f;
            case CENTER_LEFT, CENTER, CENTER_RIGHT -> 0.5f;
            case BOTTOM_LEFT, BOTTOM_CENTER, BOTTOM_RIGHT -> 1f;
        };
    }

    /// Measures active children in a horizontal row or vertical column with zero gap for hidden entries.
    private LayoutMetrics measureLinear(LayoutContext cx, BoxConstraints limits,
                                        List<Widget> active, boolean horizontal) {
        int count = active.size();
        boolean stretch = crossAxisAlignment == CrossAxisAlignment.STRETCH;
        float crossLimit = horizontal ? limits.maxHeight() : limits.maxWidth();
        boolean boundedCross = Float.isFinite(crossLimit);
        BoxConstraints childLimits = horizontal
                ? new BoxConstraints(0f, limits.maxWidth(), stretch && boundedCross ? crossLimit : 0f, crossLimit)
                : new BoxConstraints(stretch && boundedCross ? crossLimit : 0f, crossLimit, 0f, limits.maxHeight());

        float totalMain = gap * Math.max(0, count - 1);
        float maxCross = horizontal ? limits.minHeight() : limits.minWidth();
        for (int i = 0; i < count; i++) {
            var m = cx.layout(active.get(i), childLimits, false);
            totalMain += horizontal ? m.width() : m.height();
            maxCross = Math.max(maxCross, horizontal ? m.height() : m.width());
        }

        float minMain = horizontal ? limits.minWidth() : limits.minHeight();
        float maxMain = horizontal ? limits.maxWidth() : limits.maxHeight();
        float finalMain = Math.clamp(totalMain, minMain, maxMain);
        float finalCross = Math.clamp(maxCross, horizontal ? limits.minHeight() : limits.minWidth(), crossLimit);
        float free = Math.max(0f, finalMain - totalMain);

        float lead = 0f;
        float extraGap = 0f;
        switch (mainAxisAlignment) {
            case START -> {}
            case CENTER -> lead = free * 0.5f;
            case END -> lead = free;
            case SPACE_BETWEEN -> extraGap = count > 1 ? free / (count - 1) : 0f;
            case SPACE_AROUND -> {
                extraGap = free / count;
                lead = extraGap * 0.5f;
            }
            case SPACE_EVENLY -> {
                extraGap = free / (count + 1);
                lead = extraGap;
            }
        }

        float cursor = lead;
        for (int i = 0; i < count; i++) {
            var child = active.get(i);
            var m = cx.metrics(child);
            float mainExtent = horizontal ? m.width() : m.height();
            float crossExtent = horizontal ? m.height() : m.width();
            float crossOffset = switch (crossAxisAlignment) {
                case CENTER -> (finalCross - crossExtent) * 0.5f;
                case END -> finalCross - crossExtent;
                default -> 0f;
            };
            if (horizontal) {
                cx.place(child, cursor, crossOffset);
            } else {
                cx.place(child, crossOffset, cursor);
            }
            cursor += mainExtent + gap + extraGap;
        }
        return horizontal
                ? LayoutMetrics.of(finalMain, finalCross)
                : LayoutMetrics.of(finalCross, finalMain);
    }

    /// Computes intrinsic size strictly from active children (zero when empty or all hidden).
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        var active = activeChildren();
        if (active.isEmpty()) return 0f;
        boolean mainQuery = switch (mode) {
            case STACK -> false;
            case ROW -> kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
            case COLUMN -> kind == IntrinsicKind.MIN_BLOCK || kind == IntrinsicKind.MAX_BLOCK;
        };
        if (mainQuery) {
            float sum = gap * Math.max(0, active.size() - 1);
            for (int i = 0; i < active.size(); i++) sum += cx.intrinsic(active.get(i));
            return sum;
        }
        float max = 0f;
        for (int i = 0; i < active.size(); i++) max = Math.max(max, cx.intrinsic(active.get(i)));
        return max;
    }
}
