package org.glavo.oruto.core.dnd;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.HitTestEntry;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.scroll.ScrollPosition;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Manages edge hot-zone auto-scrolling for the nearest scrollable ancestor during active drags.
@NotNullByDefault
final class DragAutoScroller {
    /// Logical width of the scrollable edge hot-zone used during active drags.
    private static final float EDGE_ZONE_DP = 28f;
    /// Peak auto-scroll speed at the very edge of a scrollable viewport.
    private static final float MAX_SCROLL_DP_PER_SEC = 420f;
    /// Maximum time step clamped per auto-scroll frame tick.
    private static final float MAX_TICK_DT_SEC = 0.05f;
    /// Nanoseconds per second.
    private static final float NANOS_PER_SEC = 1_000_000_000f;

    /// Owning runtime.
    private final UIRuntime runtime;
    /// Owning drag manager.
    private final DragManager owner;
    /// Currently tracked scrollable container for edge auto-scrolling.
    private @Nullable Widget target;
    /// Mount identity of {@link #target}.
    private @Nullable MountId mount;
    /// Horizontal auto-scroll velocity in logical dp per second.
    private float vx;
    /// Vertical auto-scroll velocity in logical dp per second.
    private float vy;
    /// Previous frame timestamp for auto-scroll delta integration.
    private long lastScrollNanos;
    /// Child scope holding the auto-scroll ticker strictly while edge-scrolling.
    private @Nullable EffectScope scope;
    /// Reused ticker attached only while inside a scrollable edge hot-zone.
    private final FrameTicker ticker = new FrameTicker() {
        /// Active strictly while velocity is non-zero during a live drag.
        @Override
        public boolean isActive() {
            return owner.hasActiveDrag() && target != null && (vx != 0f || vy != 0f);
        }

        /// Advances the hovered scroll container and refreshes drop-target geometry after commit.
        @Override
        public void tick(long nanos) {
            step(nanos);
        }
    };

    /// Creates an auto-scroller bound to {@code runtime} and {@code owner}.
    DragAutoScroller(UIRuntime runtime, DragManager owner) {
        this.runtime = runtime;
        this.owner = owner;
    }

    /// Stops auto-scrolling if {@code widget} is the currently tracked scroll container.
    void onUnmount(Widget widget) {
        if (target == widget) stop();
    }

    /// Computes edge hot-zone scroll velocity for the nearest enclosing scrollable container.
    void update(HitTestSnapshot frame, float x, float y, PointerKind kind) {
        if (!owner.hasActiveDrag()) {
            stop();
            return;
        }
        var pose = runtime.visualPose();
        int index = frame.hitIndex(x, y, kind, frame.entries().size(), pose);
        @Nullable Widget start = index < 0 ? null : frame.entries().get(index).widget();
        @Nullable Widget found = null;
        float nextVx = 0f, nextVy = 0f;
        for (@Nullable Widget w = start; w != null; w = w.parent()) {
            if (w instanceof ScrollableViewport viewport) {
                @Nullable HitTestEntry entry = frame.entry(w, null);
                float lx = frame.logicalX(w, null, x, y, pose);
                float ly = frame.logicalY(w, null, x, y, pose);
                if (entry != null && entry.worldBounds().contains(lx, ly)) {
                    Rect b = entry.worldBounds();
                    nextVx = edgeVelocity(lx - b.x(), b.width(), viewport.horizontalScrollPosition());
                    nextVy = edgeVelocity(ly - b.y(), b.height(), viewport.verticalScrollPosition());
                    if (nextVx != 0f || nextVy != 0f) {
                        found = w;
                        break;
                    }
                }
            }
            if (w.hitTestPolicy() == HitTestPolicy.MODAL_BARRIER) break;
        }
        if (found == null) {
            stop();
            return;
        }
        target = found;
        mount = found.mountId();
        vx = nextVx;
        vy = nextVy;
        if (scope == null) {
            lastScrollNanos = 0L;
            scope = new EffectScope();
            runtime.addTicker(scope, ticker);
        }
    }

    /// Detaches the auto-scroll ticker scope immediately so zero idle wakeups remain.
    void stop() {
        target = null;
        mount = null;
        vx = 0f;
        vy = 0f;
        lastScrollNanos = 0L;
        if (scope != null) {
            EffectScope activeScope = scope;
            scope = null;
            activeScope.close();
        }
    }

    /// Returns signed velocity in dp/sec when {@code offset} lies inside the start or end edge hot-zone.
    private static float edgeVelocity(float offset, float extent, @Nullable ScrollPosition position) {
        if (position == null) return 0;
        double current = position.offset() - position.minScrollExtent();
        double max = position.maxScrollExtent() - position.minScrollExtent();
        if (max <= 0.5d || extent <= 0f) return 0f;
        float zone = Math.min(EDGE_ZONE_DP, extent * 0.25f);
        if (zone <= 0f) return 0f;
        if (offset < zone && current > 0d) {
            float factor = 1f - Math.clamp(offset / zone, 0f, 1f);
            return -factor * MAX_SCROLL_DP_PER_SEC;
        }
        float fromEnd = extent - offset;
        if (fromEnd < zone && current < max) {
            float factor = 1f - Math.clamp(fromEnd / zone, 0f, 1f);
            return factor * MAX_SCROLL_DP_PER_SEC;
        }
        return 0f;
    }

    /// Whether the next tick has remaining travel in this direction.
    private static boolean canTravel(@Nullable ScrollPosition position, float velocity) {
        return position != null && (velocity < 0 && position.offset() > position.minScrollExtent()
                || velocity > 0 && position.offset() < position.maxScrollExtent());
    }

    /// Advances the active scroll container for one frame tick and refreshes drop-target geometry after commit.
    private void step(long nanos) {
        @Nullable Widget currentTarget = target;
        @Nullable MountId currentMount = mount;
        if (!owner.hasActiveDrag() || currentTarget == null || currentMount == null
                || !currentTarget.isMounted() || !currentMount.equals(currentTarget.mountId())) {
            stop();
            return;
        }
        if (lastScrollNanos == 0L) {
            lastScrollNanos = nanos;
            return;
        }
        float dt = Math.clamp((nanos - lastScrollNanos) / NANOS_PER_SEC, 0f, MAX_TICK_DT_SEC);
        lastScrollNanos = nanos;
        if (dt <= 0f) return;
        float stepVx = vx;
        float stepVy = vy;
        Object sessionToken = owner.activeToken();
        runtime.scheduleAfterCommit(() -> {
            if (!owner.isSameSession(sessionToken) || currentTarget != target
                    || !currentTarget.isMounted() || !currentMount.equals(currentTarget.mountId())) {
                return;
            }
            if (!(currentTarget instanceof ScrollableViewport viewport)) return;
            boolean moved = viewport.scrollByClamped(stepVx * dt, stepVy * dt);
            boolean canContinue = canTravel(viewport.horizontalScrollPosition(), stepVx)
                    || canTravel(viewport.verticalScrollPosition(), stepVy);
            if (!canContinue) stop();
            if (moved) {
                runtime.scheduleAfterCommit(() -> owner.refreshAfterAutoScroll(sessionToken));
            }
        });
    }
}
