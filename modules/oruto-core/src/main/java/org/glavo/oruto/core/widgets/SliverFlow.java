package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.scroll.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/// Common document, paint and cache accounting for a viewport or a nested section.
@NotNullByDefault
final class SliverFlow {
    /// Final section-local window and placement.
    @NotNullByDefault
    private record Placement(SliverConstraints constraints, SliverGeometry geometry, double start) {}

    /// Sections in document order.
    private final @Unmodifiable List<Sliver> children;
    /// Standalone bars must cover grouped headers as they slide out underneath.
    private final int headerLayer;
    /// Exclusive slot limits in the viewport's single slot list.
    private final int[] ends;
    /// Final geometry after the last correction.
    private final ArrayList<Placement> placements = new ArrayList<>();

    /// Binds a flow to a fixed composition.
    SliverFlow(@Unmodifiable List<Sliver> children) {
        this.children = children;
        ends = new int[children.size()];
        headerLayer = children.stream().anyMatch(section -> section instanceof SliverSection) ? 2 : 1;
    }

    /// Walks the same windows during slot collection and final geometry.
    @NotNullByDefault
    private static final class Cursor {
        /// Enclosing realization and paint bounds.
        private final SliverConstraints parent;
        /// Document start of the next child.
        private double start;
        /// Visible layout space already consumed.
        private double laidOut;
        /// Trailing painted edge including earlier sticky content.
        private double paintEnd;

        /// Prior pinned headers may overlap the leading part of this group.
        Cursor(SliverConstraints parent) {
            this.parent = parent;
            paintEnd = parent.overlap();
        }

        /// Intersects the enclosing cache with the child's local coordinates.
        SliverConstraints window() {
            double local = Math.max(0, parent.scrollOffset() - start);
            double first = Math.max(0, parent.cacheStart() - start);
            double cache = Math.max(0, parent.cacheEnd() - start - first);
            return new SliverConstraints(parent.axis(), local, parent.crossAxisExtent(), parent.viewportExtent(),
                    Math.max(0, parent.remainingPaintExtent() - laidOut), first - local, cache,
                    Math.max(0, paintEnd - laidOut), parent.scrollDirection());
        }

        /// Paint beyond consumed layout becomes overlap for the next section.
        void advance(SliverGeometry geometry) {
            start += geometry.scrollExtent();
            paintEnd = Math.max(paintEnd, laidOut + geometry.paintOrigin() + geometry.paintExtent());
            laidOut += geometry.layoutExtent();
        }
    }

    /// Appends all slots against one budget before any measurement.
    int collect(SliverHost host, SliverConstraints parent, int budget, List<Widget> sink) {
        var cursor = new Cursor(parent);
        for (int i = 0; i < children.size(); i++) {
            var section = children.get(i);
            var window = cursor.window();
            budget = section.collectSlots(host, window, budget, sink);
            ends[i] = sink.size();
            cursor.advance(section.estimateGeometry(window));
        }
        return budget;
    }

    /// Resolves geometry without measuring and forwards any correction to the viewport.
    double compute(SliverConstraints parent) {
        placements.clear();
        var cursor = new Cursor(parent);
        for (var section : children) {
            var window = cursor.window();
            var geometry = section.computeGeometry(window);
            if (geometry.scrollOffsetCorrection() != 0) return geometry.scrollOffsetCorrection();
            placements.add(new Placement(window, geometry, cursor.start));
            cursor.advance(geometry);
        }
        return 0;
    }

    /// Places measured slots. A grouped header cannot travel beyond the group's trailing edge.
    void place(LayoutContext cx, double start, double origin, ScrollAxis axis, double sectionEnd) {
        for (int i = 0; i < children.size(); i++) {
            var section = children.get(i);
            var placement = placements.get(i);
            if (i == 0 && section instanceof SliverHeader header && Double.isFinite(sectionEnd)) {
                header.placeWithin(cx, placement.constraints(), placement.geometry(), start, origin, axis, sectionEnd);
            } else {
                section.placeRealized(cx, placement.constraints(), placement.geometry(), start + placement.start(), origin, axis);
            }
        }
    }

    /// Whether any child needs another commit for its corrected window.
    boolean needsContinuation() {
        for (int i = 0; i < children.size(); i++) {
            if (children.get(i).needsContinuation(placements.get(i).constraints())) return true;
        }
        return false;
    }

    /// Whether any child still has unrealized slots within {@code overrideParent} (for visible-only checks).
    boolean hasMissingIn(SliverConstraints overrideParent) {
        var cursor = new Cursor(overrideParent);
        for (var section : children) {
            var window = cursor.window();
            if (section.hasMissingIn(window)) return true;
            cursor.advance(section.estimateGeometry(window));
        }
        return false;
    }

    /// Publishes elevated slots only within the owning viewport.
    void priorities(@Unmodifiable List<Widget> slots, IdentityHashMap<Widget, Integer> elevated) {
        int slot = 0;
        for (int i = 0; i < children.size(); i++) {
            var section = children.get(i);
            while (slot < ends[i]) {
                var widget = slots.get(slot++);
                int priority = section.paintPriority(widget);
                if (priority > 0) elevated.put(widget, section instanceof SliverHeader ? headerLayer : priority);
            }
        }
    }

    /// Compares absolute stops from all descendants without displacing the reference on a miss.
    static double stop(@Unmodifiable List<Sliver> sections, double reference, int direction, float viewport,
                       double start, double maxScroll) {
        double best = Double.NaN;
        double distance = Double.POSITIVE_INFINITY;
        for (var section : sections) {
            double stop = section.findSnapStop(reference - start, direction, viewport, start, maxScroll);
            double delta = stop - reference;
            if ((direction == 0 || direction * delta > 0) && Math.abs(delta) < distance) {
                best = stop;
                distance = Math.abs(delta);
            }
            start += section.estimatedExtent();
        }
        return best;
    }
}
