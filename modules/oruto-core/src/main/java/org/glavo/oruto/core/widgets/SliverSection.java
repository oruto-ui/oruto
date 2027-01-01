package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.scroll.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/// A header and its body share one sticky range. The next section pushes the header away.
@NotNullByDefault
public final class SliverSection extends Sliver {
    /// Header followed by body sections in document order.
    private final @Unmodifiable List<Sliver> parts;
    /// Shared geometry for this section's children.
    private final SliverFlow flow;

    /// Requires a header and at least one body section.
    private SliverSection(SliverHeader header, List<? extends Sliver> body) {
        if (body.isEmpty()) throw new IllegalArgumentException("Missing section body");
        var all = new ArrayList<Sliver>();
        all.add(Objects.requireNonNull(header));
        all.addAll(body);
        parts = List.copyOf(all);
        flow = new SliverFlow(parts);
        var descriptors = new ArrayList<Sliver>();
        register(descriptors);
        var keys = new HashSet<>();
        for (var part : descriptors) {
            if (!keys.add(part.key())) throw new IllegalArgumentException("Duplicate section key");
        }
    }

    /// Groups the header and body under a stable section key.
    public static SliverSection of(Object key, SliverHeader header, Sliver... body) {
        return of(key, header, List.of(body));
    }

    /// Groups the header and body under a generated section identity.
    public static SliverSection of(SliverHeader header, Sliver... body) {
        return new SliverSection(header, List.of(body));
    }

    /// Copies the body in document order.
    public static SliverSection of(Object key, SliverHeader header, List<? extends Sliver> body) {
        return new SliverSection(header, body).key(key);
    }

    /// Assigns an address distinct from all nested sections.
    @Override public SliverSection key(Object value) {
        var descriptors = new ArrayList<Sliver>();
        for (var part : parts) part.register(descriptors);
        for (var part : descriptors) {
            if (part.key().equals(value)) throw new IllegalArgumentException("Duplicate section key");
        }
        super.key(value);
        return this;
    }

    /// Registers all descendants for mount, watched sources and retained bindings.
    @Override void register(List<Sliver> descriptors) {
        super.register(descriptors);
        for (var part : parts) part.register(descriptors);
    }

    /// Includes the expanded header and all body estimates.
    @Override protected double estimatedExtent() {
        double total = 0;
        for (var part : parts) total += part.estimatedExtent();
        return total;
    }

    /// Reuses the enclosing viewport's slot sink and remaining budget.
    @Override protected int collectSlots(SliverHost host, SliverConstraints constraints, int budget, List<Widget> sink) {
        return flow.collect(host, constraints, budget, sink);
    }

    /// Measures the header and every realized body cell exactly once.
    @Override protected void measureRealized(LayoutContext cx, BoxConstraints constraints, ScrollAxis axis) {
        for (var part : parts) part.measureRealized(cx, constraints, axis);
    }

    /// Only the section's natural remainder consumes paint and layout in the outer flow.
    @Override protected SliverGeometry computeGeometry(SliverConstraints constraints) {
        double correction = flow.compute(constraints);
        return correction == 0 ? super.computeGeometry(constraints) : SliverGeometry.correction(correction);
    }

    /// Constrains sticky travel to this section's own document end.
    @Override protected void placeRealized(LayoutContext cx, SliverConstraints constraints, SliverGeometry geometry,
                                           double start, double origin, ScrollAxis axis) {
        flow.place(cx, start, origin, axis, start + geometry.scrollExtent());
    }

    /// Requests follow-up layout for corrected windows inside the group.
    @Override protected boolean needsContinuation(SliverConstraints constraints) { return flow.needsContinuation(); }

    /// Detects missing slots strictly inside {@code constraints} across nested sections.
    @Override protected boolean hasMissingIn(SliverConstraints constraints) { return flow.hasMissingIn(constraints); }

    /// Preserves local elevation for the header and nested body descriptors.
    @Override protected int paintPriority(Widget slot) {
        for (var part : parts) {
            int priority = part.paintPriority(slot);
            if (priority > 0) return priority;
        }
        return 0;
    }

    /// Captures the nested section and item without replacing its business identity.
    @Override protected @Nullable SliverAnchor captureAnchor(double local) {
        for (var part : parts) {
            double extent = part.estimatedExtent();
            if (local < extent) return part.captureAnchor(local);
            local -= extent;
        }
        return null;
    }

    /// An item seek using the group key selects the first matching descendant in document order.
    @Override protected double resolveAnchorOffset(Object itemKey, double intra) {
        double start = 0;
        for (var part : parts) {
            double local = part.resolveAnchorOffset(itemKey, intra);
            if (Double.isFinite(local)) return start + local;
            start += part.estimatedExtent();
        }
        return Double.NaN;
    }

    /// Seeks to this group's start or a descendant's section or item.
    @Override double locate(Object sectionKey, @Nullable SliverAnchor anchor) {
        if (key().equals(sectionKey)) return super.locate(sectionKey, anchor);
        double start = 0;
        for (var part : parts) {
            double local = part.locate(sectionKey, anchor);
            if (Double.isFinite(local)) return start + local;
            start += part.estimatedExtent();
        }
        return Double.NaN;
    }

    /// Chooses the nearest compatible stop from any body section.
    @Override protected double findSnapStop(double reference, int direction, float viewport,
                                            double start, double maxScroll) {
        return SliverFlow.stop(parts, start + reference, direction, viewport, start, maxScroll);
    }
}
