package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.scroll.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/// One document section. Only its ordinary widget slots enter the mounted tree.
/// A descriptor belongs to at most one mounted viewport at a time.
@NotNullByDefault
public abstract class Sliver {
    /// Unique identity unless replaced by a business key.
    private Object key = new Object();
    /// Current attachment, including during registration of source dependencies.
    private @Nullable SliverHost owner;

    /// Starts with a unique section identity.
    protected Sliver() {}

    /// Keeps a single widget mounted as a document section.
    public static Sliver of(Widget child) { return SliverBox.of(child); }

    /// Stable identity used for reading anchors and seeks.
    public final Object key() { return key; }

    /// Assigns a section identity before attachment.
    public Sliver key(Object value) {
        if (owner != null) throw new IllegalStateException("Cannot rekey a mounted sliver");
        key = Objects.requireNonNull(value);
        return this;
    }

    /// Rejects shared descriptors before the viewport changes its composition.
    final void checkOwner(SliverHost host) {
        if (owner != null && owner != host) throw new IllegalStateException("Sliver already mounted");
    }

    /// Attaches a new section without restarting retained descriptors.
    final void attach(SliverHost host) {
        checkOwner(host);
        if (owner == host) return;
        owner = host;
        try {
            onMount(host);
        } catch (RuntimeException | Error failure) {
            owner = null;
            throw failure;
        }
    }

    /// Releases only this viewport's attachment, including after a partial mount.
    final void detach(SliverHost host) {
        if (owner != host) return;
        owner = null;
        onUnmount();
    }

    /// Requests a new layout when a mounted descriptor changes its configuration.
    protected final void markNeedsLayout() {
        if (owner != null) owner.markNeedsLayout();
    }

    /// Initializes per-mount state before sources are observed.
    protected void onMount(SliverHost host) {}

    /// Reads layout dependencies inside the viewport's tracked effect.
    protected void watchSources() {}

    /// Publishes new snapshots and retained row inputs before layout.
    protected void reconcile(SliverHost host) {}

    /// Drops mount-scoped references.
    protected void onUnmount() {}

    /// Registers this descriptor and any nested sections in document order.
    void register(List<Sliver> descriptors) { descriptors.add(this); }

    /// Resolves cross-axis dependent lengths after capturing the old reading anchor.
    protected void prepareLayout(float crossAxisExtent, ScrollAxis axis) {}

    /// Local layer of a direct slot. Ordinary content stays in document order.
    protected int paintPriority(Widget realizedSlot) { return 0; }

    /// Current logical length including estimates for unrealized content.
    protected abstract double estimatedExtent();

    /// Appends slots in document order without measuring. Returns the unused new-row budget.
    protected abstract int collectSlots(SliverHost host, SliverConstraints constraints,
                                        int realizationBudget, List<Widget> sink);

    /// Measures each collected slot exactly once under the supplied cross-axis constraints.
    protected abstract void measureRealized(LayoutContext cx, BoxConstraints crossConstraints, ScrollAxis axis);

    /// Computes geometry without measuring. May run again after a scroll correction.
    protected SliverGeometry computeGeometry(SliverConstraints constraints) {
        return estimateGeometry(constraints);
    }

    /// Predicts paint overlap for later sections without triggering layout corrections.
    protected SliverGeometry estimateGeometry(SliverConstraints constraints) {
        double extent = estimatedExtent();
        double paint = Math.clamp(extent - constraints.scrollOffset(), 0, constraints.remainingPaintExtent());
        return SliverGeometry.of(extent, paint, paint);
    }

    /// Places the measured slots relative to the viewport's pixel-aligned document origin.
    protected abstract void placeRealized(LayoutContext cx, SliverConstraints constraints, SliverGeometry geometry,
                                         double sliverDocStart, double floatingOrigin, ScrollAxis axis);

    /// Whether a later commit must adjust the slot set for the corrected window.
    protected boolean needsContinuation(SliverConstraints constraints) { return false; }

    /// Whether any slot intersecting {@code constraints} is not currently realized.
    protected boolean hasMissingIn(SliverConstraints constraints) { return false; }

    /// Captures the item at a section-local coordinate.
    protected @Nullable SliverAnchor captureAnchor(double localOffset) { return null; }

    /// Restores a section-local coordinate, returning NaN for an absent item.
    protected double resolveAnchorOffset(Object itemKey, double intraItemOffsetDp) { return Double.NaN; }

    /// Resolves a section seek or a reading anchor within this subtree.
    double locate(Object sectionKey, @Nullable SliverAnchor anchor) {
        if (!key.equals(sectionKey)) return Double.NaN;
        return anchor == null ? 0 : resolveAnchorOffset(anchor.itemKey(), anchor.intraItemOffsetDp());
    }

    /// Finds an absolute document stop, or NaN if the section does not supply stops.
    protected double findSnapStop(double localReference, int direction, float viewportExtent,
                                  double sliverDocStart, double maxScroll) { return Double.NaN; }
}
