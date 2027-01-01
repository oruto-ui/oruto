package org.glavo.oruto.core.scroll;

import java.util.ArrayList;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Dispatches four-phase nested scroll events along an owner's logical ancestor chain.
///
/// Pre-phases run outermost-to-innermost; post-phases run innermost-to-outermost.
/// Traversal stops after visiting any {@link ScrollableViewport} ancestor whose
/// {@link ScrollableViewport#scrollChaining()} returns {@code false}.
/// Fast paths allocate zero intermediate collections when zero or one connection is present.
@NotNullByDefault
public final class NestedScrollDispatcher {
    /// Descendant widget initiating nested scroll dispatches.
    private final Widget owner;

    /// Creates a dispatcher walking logical ancestors above {@code owner}.
    public NestedScrollDispatcher(Widget owner) {
        this.owner = Objects.requireNonNull(owner, "owner");
    }

    /// Reports without allocation whether any reachable ancestor installs a {@link NestedScrollConnection}.
    public boolean hasAncestorConnections() {
        for (@Nullable Widget p = owner.logicalParent(); p != null; p = p.logicalParent()) {
            if (p.nestedScrollConnection() != null) return true;
            if (p instanceof ScrollableViewport vp && !vp.scrollChaining()) break;
        }
        return false;
    }

    /// Dispatches pre-scroll travel outermost-to-innermost, returning total clamped consumption.
    public NestedScrollDelta dispatchPreScroll(NestedScrollDelta available, NestedScrollSource source) {
        Objects.requireNonNull(available, "available");
        Objects.requireNonNull(source, "source");
        if (available.isZero()) return NestedScrollDelta.ZERO;
        @Nullable NestedScrollConnection single = null;
        @Nullable ArrayList<NestedScrollConnection> chain = null;
        for (@Nullable Widget p = owner.logicalParent(); p != null; p = p.logicalParent()) {
            @Nullable var conn = p.nestedScrollConnection();
            if (conn != null) {
                if (single == null) {
                    single = conn;
                } else {
                    if (chain == null) {
                        chain = new ArrayList<>(4);
                        chain.add(single);
                    }
                    chain.add(conn);
                }
            }
            if (p instanceof ScrollableViewport vp && !vp.scrollChaining()) break;
        }
        if (single == null) return NestedScrollDelta.ZERO;
        if (chain == null) {
            return single.onPreScroll(available, source).clampConsumed(available);
        }
        NestedScrollDelta total = NestedScrollDelta.ZERO;
        NestedScrollDelta remaining = available;
        for (int i = chain.size() - 1; i >= 0 && !remaining.isZero(); i--) {
            var step = chain.get(i).onPreScroll(remaining, source).clampConsumed(remaining);
            if (!step.isZero()) {
                total = total.plus(step);
                remaining = remaining.minus(step);
            }
        }
        return total;
    }

    /// Dispatches post-scroll travel innermost-to-outermost, returning total clamped ancestor consumption.
    public NestedScrollDelta dispatchPostScroll(NestedScrollDelta consumed, NestedScrollDelta available,
                                                NestedScrollSource source) {
        Objects.requireNonNull(consumed, "consumed");
        Objects.requireNonNull(available, "available");
        Objects.requireNonNull(source, "source");
        NestedScrollDelta totalAncestor = NestedScrollDelta.ZERO;
        NestedScrollDelta totalConsumed = consumed;
        NestedScrollDelta remaining = available;
        for (@Nullable Widget p = owner.logicalParent(); p != null; p = p.logicalParent()) {
            @Nullable var conn = p.nestedScrollConnection();
            if (conn != null) {
                var step = conn.onPostScroll(totalConsumed, remaining, source).clampConsumed(remaining);
                if (!step.isZero()) {
                    totalAncestor = totalAncestor.plus(step);
                    totalConsumed = totalConsumed.plus(step);
                    remaining = remaining.minus(step);
                }
            }
            if (p instanceof ScrollableViewport vp && !vp.scrollChaining()) break;
        }
        return totalAncestor;
    }

    /// Dispatches pre-fling velocity outermost-to-innermost, returning total clamped consumption.
    public NestedScrollVelocity dispatchPreFling(NestedScrollVelocity available) {
        Objects.requireNonNull(available, "available");
        @Nullable NestedScrollConnection single = null;
        @Nullable ArrayList<NestedScrollConnection> chain = null;
        for (@Nullable Widget p = owner.logicalParent(); p != null; p = p.logicalParent()) {
            @Nullable var conn = p.nestedScrollConnection();
            if (conn != null) {
                if (single == null) {
                    single = conn;
                } else {
                    if (chain == null) {
                        chain = new ArrayList<>(4);
                        chain.add(single);
                    }
                    chain.add(conn);
                }
            }
            if (p instanceof ScrollableViewport vp && !vp.scrollChaining()) break;
        }
        if (single == null) return NestedScrollVelocity.ZERO;
        if (chain == null) {
            return single.onPreFling(available).clampConsumed(available);
        }
        NestedScrollVelocity total = NestedScrollVelocity.ZERO;
        NestedScrollVelocity remaining = available;
        for (int i = chain.size() - 1; i >= 0; i--) {
            var step = chain.get(i).onPreFling(remaining).clampConsumed(remaining);
            if (!step.isZero()) {
                total = total.plus(step);
                remaining = remaining.minus(step);
            }
        }
        return total;
    }

    /// Dispatches post-fling residual velocity innermost-to-outermost, returning total clamped ancestor consumption.
    public NestedScrollVelocity dispatchPostFling(NestedScrollVelocity consumed, NestedScrollVelocity available) {
        Objects.requireNonNull(consumed, "consumed");
        Objects.requireNonNull(available, "available");
        NestedScrollVelocity totalAncestor = NestedScrollVelocity.ZERO;
        NestedScrollVelocity totalConsumed = consumed;
        NestedScrollVelocity remaining = available;
        for (@Nullable Widget p = owner.logicalParent(); p != null; p = p.logicalParent()) {
            @Nullable var conn = p.nestedScrollConnection();
            if (conn != null) {
                var step = conn.onPostFling(totalConsumed, remaining).clampConsumed(remaining);
                if (!step.isZero()) {
                    totalAncestor = totalAncestor.plus(step);
                    totalConsumed = totalConsumed.plus(step);
                    remaining = remaining.minus(step);
                }
            }
            if (p instanceof ScrollableViewport vp && !vp.scrollChaining()) break;
        }
        return totalAncestor;
    }
}
