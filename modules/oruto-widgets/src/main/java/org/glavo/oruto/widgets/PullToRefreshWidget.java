package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.WatchOptions;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.animation.SpringState;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scroll.NestedScrollConnection;
import org.glavo.oruto.core.scroll.NestedScrollDelta;
import org.glavo.oruto.core.scroll.NestedScrollSource;
import org.glavo.oruto.core.scroll.NestedScrollVelocity;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeMotion;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Theme-aware pull-to-refresh container coordinating with descendant scroll viewports
/// through the four-phase {@link NestedScrollConnection} protocol.
///
/// Registers zero tickers while settled at rest or when reduced motion suppresses animation.
@NotNullByDefault
public final class PullToRefreshWidget extends ContainerWidget implements OverlayPainter {
    /// Default pull threshold in dp required to trigger {@link #onRefresh}.
    public static final float DEFAULT_THRESHOLD = 80f;
    /// Default maximum visual pull offset in dp.
    public static final float DEFAULT_MAX_PULL = 140f;
    /// Resting indicator offset in dp while refreshing.
    private static final float RESTING_REFRESH_OFFSET = 56f;
    /// Diameter of the circular indicator badge in dp.
    private static final float INDICATOR_SIZE = 36f;
    /// Subtle drop shadow beneath the indicator badge.
    private static final Shadow INDICATOR_SHADOW = Shadow.outer(0f, 2f, 6f, Color.argb8(0x28000000));

    /// Controlled refreshing state signal.
    private final ReadableBooleanSignal refreshing;
    /// Callback invoked once per gesture released at or beyond {@link #threshold}.
    private final Runnable onRefresh;
    /// Pull threshold in dp.
    private float threshold = DEFAULT_THRESHOLD;
    /// Maximum damped pull offset in dp.
    private float maxPull = DEFAULT_MAX_PULL;
    /// Optional dynamic enabled signal (null means enabled unless {@link #isDisabled()}).
    private @Nullable ReadableBooleanSignal enabledSignal;
    /// Current vertical pull offset in dp in {@code [0, maxPull]}.
    private float pullDistance;
    /// Current indeterminate spinner rotation angle in radians.
    private float spinAngle;
    /// Cumulative elapsed nanoseconds while actively refreshing, forwarded to {@link PullToRefreshIndicatorSkin}.
    private long refreshElapsedNanos;
    /// Single lazily registered ticker driving pull settle and indeterminate spinner frames.
    private @Nullable RefreshTicker ticker;

    /// Constructs a pull-to-refresh container wrapping {@code content}.
    public PullToRefreshWidget(ReadableBooleanSignal refreshing, Runnable onRefresh, Widget content) {
        this.refreshing = Objects.requireNonNull(refreshing, "refreshing");
        this.onRefresh = Objects.requireNonNull(onRefresh, "onRefresh");
        Objects.requireNonNull(content, "content");
        if (refreshing.peek()) {
            this.pullDistance = Math.min(threshold, RESTING_REFRESH_OFFSET);
        }
        nestedScrollConnection(new Connection());
        children(content);
        whenActive(activeScope -> {
            activeScope.watch(refreshing::get, (_, isRefreshing) -> {
                if (isRefreshing) {
                    animatePullTo(restingHeight(), 0f);
                } else {
                    refreshElapsedNanos = 0L;
                    animatePullTo(0f, 0f);
                }
            }, WatchOptions.IMMEDIATE);
            if (enabledSignal != null) {
                var sig = enabledSignal;
                activeScope.watch(sig::get, (_, isEnabled) -> {
                    if (!isEnabled && !refreshing.peek() && pullDistance > 0f) {
                        animatePullTo(0f, 0f);
                    }
                }, WatchOptions.IMMEDIATE);
            }
            activeScope.onDispose(() -> {
                if (ticker != null) {
                    ticker.stop();
                }
            });
        });
    }

    /// Creates a pull-to-refresh container wrapping {@code content}.
    public static PullToRefreshWidget of(ReadableBooleanSignal refreshing, Runnable onRefresh, Widget content) {
        return new PullToRefreshWidget(refreshing, onRefresh, content);
    }

    /// Sets the pull distance threshold in dp required to trigger refresh.
    public PullToRefreshWidget threshold(float dp) {
        checkBeforeMount();
        if (!Float.isFinite(dp) || dp <= 0f) {
            throw new IllegalArgumentException("threshold must be positive and finite: " + dp);
        }
        this.threshold = dp;
        if (this.maxPull < dp) this.maxPull = dp;
        return this;
    }

    /// Current pull threshold in dp.
    public float threshold() {
        return threshold;
    }

    /// Sets the maximum damped pull offset in dp.
    public PullToRefreshWidget maxPull(float dp) {
        checkBeforeMount();
        if (!Float.isFinite(dp) || dp < threshold) {
            throw new IllegalArgumentException("maxPull must be finite and >= threshold: " + dp);
        }
        this.maxPull = dp;
        return this;
    }

    /// Current maximum damped pull offset in dp.
    public float maxPull() {
        return maxPull;
    }

    /// Statically enables or disables pull-to-refresh interaction.
    public PullToRefreshWidget enabled(boolean value) {
        checkMutation();
        this.enabledSignal = Signal.ofBoolean(value);
        if (!value && !refreshing.peek() && pullDistance > 0f) {
            animatePullTo(0f, 0f);
        }
        return this;
    }

    /// Reactively enables or disables pull-to-refresh interaction.
    public PullToRefreshWidget enabled(ReadableBooleanSignal signal) {
        checkBeforeMount();
        this.enabledSignal = Objects.requireNonNull(signal, "signal");
        return this;
    }

    /// Current pull distance in logical pixels.
    public float pullDistance() {
        return pullDistance;
    }

    /// Normalized pull progress in {@code [0, 1]} relative to {@link #threshold()}.
    public float progress() {
        return Math.clamp(pullDistance / threshold, 0f, 1f);
    }

    /// Reports whether the controlled refreshing signal is currently {@code true}.
    public boolean isRefreshing() {
        return refreshing.peek();
    }

    /// Reports whether pull gestures are currently enabled.
    private boolean isEffectivelyEnabled() {
        return !SkinDrawing.isEffectivelyDisabled(this) && (enabledSignal == null || enabledSignal.peek());
    }

    /// Resting indicator offset in dp while refreshing.
    private float restingHeight() {
        return Math.min(threshold, RESTING_REFRESH_OFFSET);
    }

    /// Ensures the lazily created ticker is registered on the mount scope so ticker ownership resolves cleanly.
    private RefreshTicker ensureTicker() {
        if (ticker == null) {
            ticker = new RefreshTicker();
            var scope = mountScope();
            scope.onDispose(() -> {
                if (ticker != null) {
                    ticker.stop();
                    ticker = null;
                }
            });
            runtime().addTicker(scope, ticker);
        }
        return ticker;
    }

    /// Reports whether both widget animation policy and active theme motion allow animation.
    private boolean canAnimate() {
        return animationsEnabled() && Theme.from(environment()).motion() != ThemeMotion.REDUCED;
    }

    /// Animates {@link #pullDistance} toward {@code target} (or snaps immediately when reduced motion applies).
    private void animatePullTo(float target, float initialVelocity) {
        boolean shouldSpin = refreshing.peek() && isMounted() && canAnimate();
        if (!isMounted() || !canAnimate()) {
            if (ticker != null) ticker.stop();
            if (pullDistance != target) {
                pullDistance = target;
                markPaintDirtySafe();
            }
            return;
        }
        boolean needsSpring = Math.abs(pullDistance - target) > 0.25f || Math.abs(initialVelocity) > 10f;
        if (!needsSpring && !shouldSpin) {
            if (ticker != null) ticker.stop();
            if (pullDistance != target) {
                pullDistance = target;
                markPaintDirtySafe();
            }
            return;
        }
        var t = ensureTicker();
        if (needsSpring) {
            t.startSpring(pullDistance, target, initialVelocity);
        } else {
            pullDistance = target;
            t.clearSpring();
        }
        t.spinning = shouldSpin;
        t.lastNanos = runtime().frameTimeNanos();
        runtime().notifyTickerActive();
        markPaintDirtySafe();
    }

    /// Paints the pull progress or indeterminate refresh badge above child content.
    @Override
    public void paintOverlay(Canvas canvas, Rect localBounds) {
        if (localBounds.isEmpty() || (pullDistance <= 0.5f && !refreshing.peek())) return;
        var theme = Theme.from(environment());
        @Nullable var indicatorSkin = theme.extension(PullToRefreshIndicatorSkin.class);
        if (indicatorSkin != null) {
            indicatorSkin.paintIndicator(canvas, localBounds, theme, pullDistance, threshold, maxPull,
                    refreshing.peek(), spinAngle, refreshElapsedNanos, canAnimate());
            return;
        }
        float radius = INDICATOR_SIZE * 0.5f;
        float cx = localBounds.centerX();
        float cy = Math.max(radius + 4f, Math.min(pullDistance, maxPull) - radius);
        var badgeRect = new Rect(cx - radius, cy - radius, INDICATOR_SIZE, INDICATOR_SIZE);
        var badgeShape = RoundedRect.of(badgeRect, org.glavo.oruto.base.geometry.CornerRadii.all(radius));
        var palette = theme.palette();
        canvas.drawShadow(badgeShape, INDICATOR_SHADOW);
        canvas.fillCircle(cx, cy, radius, Brush.solid(palette.surface()));
        canvas.strokeCircle(cx, cy, radius - 0.5f, 1f, Brush.solid(palette.border()));

        float arcRadius = radius - 8f;
        boolean spinning = refreshing.peek();
        float startAngle = spinning ? spinAngle : -((float) Math.PI * 0.5f);
        float sweepAngle = spinning
                ? (float) (Math.PI * 1.35)
                : Math.max(0.25f, progress() * (float) (Math.PI * 1.55));
        int segments = Math.max(6, Math.round(sweepAngle / 0.25f));
        var path = Path.builder();
        for (int i = 0; i <= segments; i++) {
            float a = startAngle + sweepAngle * (i / (float) segments);
            float px = cx + (float) Math.cos(a) * arcRadius;
            float py = cy + (float) Math.sin(a) * arcRadius;
            if (i == 0) path.moveTo(px, py);
            else path.lineTo(px, py);
        }
        canvas.strokePath(path.build(), Stroke.width(2.5f), Brush.solid(palette.accent()));
    }

    /// Invalidates paint immediately in interactive phases or defers until after commit.
    private void markPaintDirtySafe() {
        if (!isMounted()) return;
        var phase = runtime().currentPhase();
        if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH
                || phase == CommitPhase.POST_COMMIT_EFFECTS) {
            markDirty(DirtyDomain.PAINT);
        } else {
            var guard = mountGuard();
            runtime().scheduleAfterCommit(() -> {
                if (guard.isAlive()) markDirty(DirtyDomain.PAINT);
            });
        }
    }

    /// Four-phase nested scroll connection managing pull accumulation, unwind, and refresh release.
    @NotNullByDefault
    private final class Connection implements NestedScrollConnection {
        /// Unwinds accumulated pull distance before the inner viewport scrolls downward.
        @Override
        public NestedScrollDelta onPreScroll(NestedScrollDelta available, NestedScrollSource source) {
            if (pullDistance <= 0f || available.dy() <= 0d || refreshing.peek()) {
                return NestedScrollDelta.ZERO;
            }
            if (ticker != null) ticker.clearSpring();
            double consumed = Math.min(pullDistance, available.dy());
            pullDistance = (float) Math.max(0d, pullDistance - consumed);
            markPaintDirtySafe();
            return new NestedScrollDelta(0d, consumed);
        }

        /// Accumulates damped overscroll pull past the inner viewport's top boundary.
        @Override
        public NestedScrollDelta onPostScroll(NestedScrollDelta consumed, NestedScrollDelta available,
                                              NestedScrollSource source) {
            if (!isEffectivelyEnabled() || refreshing.peek()
                    || available.dy() >= 0d || source == NestedScrollSource.FLING) {
                return NestedScrollDelta.ZERO;
            }
            if (ticker != null) ticker.clearSpring();
            double pull = -available.dy();
            float damping = 0.5f * (1f - 0.25f * (pullDistance / maxPull));
            pullDistance = Math.min(maxPull, pullDistance + (float) (pull * damping));
            markPaintDirtySafe();
            return new NestedScrollDelta(0d, available.dy());
        }

        /// Triggers refresh when released past threshold or springs back cleanly to zero.
        @Override
        public NestedScrollVelocity onPostFling(NestedScrollVelocity consumed, NestedScrollVelocity available) {
            if (pullDistance <= 0f || refreshing.peek()) {
                return NestedScrollVelocity.ZERO;
            }
            if (isEffectivelyEnabled() && pullDistance >= threshold) {
                onRefresh.run();
                animatePullTo(refreshing.peek() ? restingHeight() : 0f, 0f);
            } else {
                animatePullTo(0f, 0f);
            }
            return NestedScrollVelocity.ZERO;
        }
    }

    /// Single frame ticker combining pull spring settling and indeterminate refresh rotation.
    @NotNullByDefault
    private final class RefreshTicker implements FrameTicker {
        /// Optional active spring animating {@link #pullDistance}.
        private @Nullable SpringState spring;
        /// Target value for {@link #spring}.
        private float springTarget;
        /// Whether spinner rotation is active.
        private boolean spinning;
        /// Timestamp of the previous tick in nanoseconds.
        private long lastNanos;

        /// Starts or updates the pull spring toward {@code target}.
        void startSpring(float from, float target, float velocity) {
            this.springTarget = target;
            this.spring = new SpringState(SpringSpec.SNAPPY, from, velocity, target);
            this.lastNanos = runtime().frameTimeNanos();
        }

        /// Cancels only the pull spring while preserving optional spinner rotation.
        void clearSpring() {
            this.spring = null;
        }

        /// Stops both spring settling and spinner rotation immediately.
        void stop() {
            this.spring = null;
            this.spinning = false;
        }

        /// Requests frames only while settling or actively spinning with animations enabled.
        @Override
        public boolean isActive() {
            return isMounted() && canAnimate() && (spring != null || spinning);
        }

        /// Advances active spring and/or spinner rotation and stops immediately when idle.
        @Override
        public void tick(long now) {
            if (!isMounted() || !canAnimate()) {
                stop();
                pullDistance = refreshing.peek() ? restingHeight() : 0f;
                runtime().invalidateTickerOwner(PullToRefreshWidget.this, DirtyDomain.PAINT);
                return;
            }
            float dt = Math.max(0f, (now - lastNanos) / 1_000_000_000f);
            lastNanos = now;
            boolean changed = false;
            if (spring != null) {
                spring.advance(dt);
                if (spring.isAtRest()) {
                    pullDistance = springTarget;
                    spring = null;
                } else {
                    pullDistance = Math.clamp(spring.position(), 0f, maxPull);
                }
                changed = true;
            }
            if (spinning) {
                if (!refreshing.peek()) {
                    spinning = false;
                    refreshElapsedNanos = 0L;
                } else {
                    refreshElapsedNanos += Math.max(0L, Math.round(dt * 1_000_000_000d));
                    spinAngle = (spinAngle + dt * (float) (Math.PI * 2.4)) % (float) Math.TAU;
                    changed = true;
                }
            }
            if (changed) {
                runtime().invalidateTickerOwner(PullToRefreshWidget.this, DirtyDomain.PAINT);
            }
        }
    }
}
