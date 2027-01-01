package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.animation.SpringState;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.scroll.NestedScrollConnection;
import org.glavo.oruto.core.scroll.NestedScrollDelta;
import org.glavo.oruto.core.scroll.NestedScrollSource;
import org.glavo.oruto.core.scroll.NestedScrollVelocity;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Four-phase nested scroll behavior coordinating {@link M3TopAppBarWidget} height collapse and
/// tonal surface-tint elevation with any descendant scrollable container.
@NotNullByDefault
public final class M3TopAppBarScrollBehavior {
    /// Behavior policy selecting collapse/expand triggers during nested scrolling.
    @NotNullByDefault
    public enum Mode {
        /// Keeps bar height fixed while updating {@code contentOffset} for tonal elevation tint.
        PINNED,
        /// Collapses on scroll-down and immediately expands on scroll-up even mid-list.
        ENTER_ALWAYS,
        /// Collapses on scroll-down and expands only after the inner viewport reaches offset 0.
        EXIT_UNTIL_COLLAPSED
    }

    /// Spring velocity threshold biasing endpoint snapping toward the flick direction (dp/s).
    private static final double SNAP_VELOCITY_THRESHOLD = 200d;

    /// Reactive state shared with the app bar widget.
    private final M3TopAppBarScrollState state;
    /// Active collapse policy.
    private final Mode mode;
    /// Connection installed on the enclosing scaffold or column wrapping bar and body.
    private final NestedScrollConnection connection;
    /// Optional mounted app bar supplying ticker lifetime and reduced-motion preferences.
    private @Nullable Widget owner;
    /// Lazily registered snap ticker animating partially collapsed bars to an endpoint.
    private @Nullable SnapTicker snapTicker;

    /// Creates a behavior backed by {@code state} and {@code mode}.
    private M3TopAppBarScrollBehavior(M3TopAppBarScrollState state, Mode mode) {
        this.state = Objects.requireNonNull(state, "state");
        this.mode = Objects.requireNonNull(mode, "mode");
        this.connection = new Connection();
    }

    /// Creates a pinned behavior that leaves height fixed and tracks {@code contentOffset}.
    public static M3TopAppBarScrollBehavior pinned(M3TopAppBarScrollState state) {
        return new M3TopAppBarScrollBehavior(state, Mode.PINNED);
    }

    /// Creates an enter-always behavior that collapses on scroll-down and expands immediately on scroll-up.
    public static M3TopAppBarScrollBehavior enterAlways(M3TopAppBarScrollState state) {
        return new M3TopAppBarScrollBehavior(state, Mode.ENTER_ALWAYS);
    }

    /// Creates an exit-until-collapsed behavior that collapses first and expands only at the top edge.
    public static M3TopAppBarScrollBehavior exitUntilCollapsed(M3TopAppBarScrollState state) {
        return new M3TopAppBarScrollBehavior(state, Mode.EXIT_UNTIL_COLLAPSED);
    }

    /// Reactive state driven by this behavior.
    public M3TopAppBarScrollState state() {
        return state;
    }

    /// Collapse policy mode.
    public Mode mode() {
        return mode;
    }

    /// Returns the {@link NestedScrollConnection} to install on the enclosing container.
    public NestedScrollConnection nestedScrollConnection() {
        return connection;
    }

    /// Attaches the owning {@link M3TopAppBarWidget} for endpoint snap animation lifetimes.
    void attachOwner(Widget widget) {
        if (this.owner != widget) {
            cancelSnap();
            snapTicker = null;
            this.owner = widget;
        }
    }

    /// Clears owner references when the owning bar unmounts.
    void detachOwner(Widget widget) {
        if (this.owner == widget) {
            cancelSnap();
            snapTicker = null;
            this.owner = null;
        }
    }

    /// Consumes vertical scroll travel into {@code heightOffset}, returning the signed delta absorbed.
    private double consumeHeightOffset(double dy) {
        float prev = state.peekHeightOffset();
        float next = Math.clamp(prev - (float) dy, state.peekHeightOffsetLimit(), 0f);
        if (next == prev) return 0d;
        state.heightOffset(next);
        return prev - next;
    }

    /// Accumulates content overlap offset, snapping cleanly to zero when scrolling past the top edge.
    private void updateContentOffset(NestedScrollDelta consumed, NestedScrollDelta available) {
        if (available.dy() < 0d) {
            state.contentOffset(0f);
        } else if (consumed.dy() != 0d) {
            state.contentOffset(state.peekContentOffset() + (float) consumed.dy());
        }
    }

    /// Stops any active endpoint snap animation immediately.
    private void cancelSnap() {
        if (snapTicker != null) snapTicker.active = false;
    }

    /// Snaps a partially collapsed bar to expanded ({@code 0}) or collapsed ({@code limit}).
    private void snapToEndpoint(double velocityY) {
        float limit = state.peekHeightOffsetLimit();
        float current = state.peekHeightOffset();
        if (mode == Mode.PINNED || limit >= 0f || current <= limit + 0.01f || current >= -0.01f) {
            return;
        }
        float target;
        if (velocityY > SNAP_VELOCITY_THRESHOLD) {
            target = limit;
        } else if (velocityY < -SNAP_VELOCITY_THRESHOLD) {
            target = 0f;
        } else {
            target = state.peekCollapsedFraction() >= 0.5f ? limit : 0f;
        }
        @Nullable Widget bar = owner;
        if (bar == null || !bar.isMounted() || !bar.animationsEnabled()) {
            cancelSnap();
            state.heightOffset(target);
            return;
        }
        if (snapTicker == null) {
            snapTicker = new SnapTicker(bar);
            bar.runtime().addTicker(bar.mountScope(), snapTicker);
        }
        snapTicker.start(current, target, (float) -velocityY);
        bar.runtime().notifyTickerActive();
    }

    /// Nested scroll connection implementing the active {@link Mode}.
    @NotNullByDefault
    private final class Connection implements NestedScrollConnection {
        /// Intercepts scroll-down (and scroll-up for {@code ENTER_ALWAYS}) before the inner viewport moves.
        @Override
        public NestedScrollDelta onPreScroll(NestedScrollDelta available, NestedScrollSource source) {
            if (mode == Mode.PINNED || available.dy() == 0d || state.peekHeightOffsetLimit() >= 0f) {
                return NestedScrollDelta.ZERO;
            }
            cancelSnap();
            if (mode == Mode.EXIT_UNTIL_COLLAPSED && available.dy() < 0d) {
                return NestedScrollDelta.ZERO;
            }
            double used = consumeHeightOffset(available.dy());
            return used == 0d ? NestedScrollDelta.ZERO : new NestedScrollDelta(0d, used);
        }

        /// Updates {@code contentOffset} and expands {@code EXIT_UNTIL_COLLAPSED} bars at the top edge.
        @Override
        public NestedScrollDelta onPostScroll(NestedScrollDelta consumed, NestedScrollDelta available,
                                              NestedScrollSource source) {
            updateContentOffset(consumed, available);
            if (mode == Mode.EXIT_UNTIL_COLLAPSED && available.dy() < 0d && state.peekHeightOffsetLimit() < 0f) {
                cancelSnap();
                double used = consumeHeightOffset(available.dy());
                return used == 0d ? NestedScrollDelta.ZERO : new NestedScrollDelta(0d, used);
            }
            return NestedScrollDelta.ZERO;
        }

        /// Snaps partially collapsed bars to the nearest endpoint once the fling completes.
        @Override
        public NestedScrollVelocity onPostFling(NestedScrollVelocity consumed, NestedScrollVelocity available) {
            snapToEndpoint(available.vy());
            return NestedScrollVelocity.ZERO;
        }
    }

    /// Zero-idle-cost spring ticker snapping {@code heightOffset} to an endpoint.
    @NotNullByDefault
    private final class SnapTicker implements FrameTicker {
        /// Owning mounted app bar.
        private final Widget bar;
        /// Active spring state advancing {@code heightOffset}.
        private @Nullable SpringState spring;
        /// Last frame timestamp in nanoseconds.
        private long lastNanos;
        /// Target endpoint value.
        private float target;
        /// Whether more frames are needed.
        private boolean active;

        /// Creates an idle snap ticker bound to {@code bar}.
        SnapTicker(Widget bar) {
            this.bar = bar;
        }

        /// Starts snapping from {@code from} toward {@code to} with {@code initialVelocity}.
        void start(float from, float to, float initialVelocity) {
            this.target = to;
            this.spring = new SpringState(SpringSpec.SNAPPY, from, initialVelocity, to);
            this.lastNanos = bar.runtime().frameTimeNanos();
            this.active = !spring.isAtRest();
            if (!active) {
                state.heightOffset(to);
            }
        }

        /// Requests frames only while settling.
        @Override
        public boolean isActive() {
            return active && bar.isMounted() && bar.animationsEnabled();
        }

        /// Advances the spring and defers signal writes until after commit.
        @Override
        public void tick(long now) {
            if (!active || spring == null) return;
            float nextValue;
            if (!bar.animationsEnabled()) {
                active = false;
                spring = null;
                nextValue = target;
            } else {
                float dt = Math.max(0f, (now - lastNanos) / 1_000_000_000f);
                lastNanos = now;
                spring.advance(dt);
                if (spring.isAtRest()) {
                    active = false;
                    spring = null;
                    nextValue = target;
                } else {
                    nextValue = spring.position();
                }
            }
            var guard = bar.mountGuard();
            bar.runtime().scheduleAfterCommit(() -> {
                if (guard.isAlive()) state.heightOffset(nextValue);
            });
            bar.runtime().invalidateTickerOwner(bar, DirtyDomain.LAYOUT);
        }
    }
}
