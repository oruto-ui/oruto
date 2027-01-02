package org.glavo.oruto.theme.material3.component;

import java.time.Duration;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Overlay host displaying queued requests from {@link M3SnackbarController} with Expressive spring
/// entrance, `ActivityMode.VISIBLE`-aware auto-dismiss timers, and automatic bottom-inset avoidance
/// via {@link M3SnackbarHost#M3_SNACKBAR_BOTTOM_INSET}.
@NotNullByDefault
public final class M3SnackbarHostWidget extends Component {
    /// Width threshold switching snackbar alignment from bottom-center to bottom-start.
    static final float EXPANDED_BREAKPOINT = 840f;
    /// Maximum snackbar card width in logical dp.
    static final float MAX_WIDTH = 600f;
    /// Horizontal outer margin in logical dp.
    static final float HORIZONTAL_GUTTER = 16f;

    /// Queue controller supplying the active snackbar entry.
    private final M3SnackbarController controller;
    /// Active deadline handle for the currently displayed entry (if timed).
    private @Nullable DeadlineHandle timer;
    /// Entry currently owning {@link #timer}.
    private @Nullable M3SnackbarController.Entry timedEntry;
    /// Monotonic timestamp (nanos) when {@link #timer} was started.
    private long timerStartedNanos;
    /// Remaining timeout (nanos) preserved while paused under {@code ActivityMode.HIDDEN}.
    private long remainingNanos;
    /// Current foreground {@link EffectScope} while visible, or {@code null} when hidden/unmounted.
    private @Nullable EffectScope foregroundScope;
    /// Latest bottom inset observed during layout (useful for tests and diagnostics).
    private float lastBottomInset = 16f;

    /// Constructs a snackbar host attached to {@code controller}.
    public M3SnackbarHostWidget(M3SnackbarController controller) {
        this.controller = Objects.requireNonNull(controller, "controller");
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
    }

    /// Creates a snackbar host bound to {@code controller}.
    public static M3SnackbarHostWidget of(M3SnackbarController controller) {
        return new M3SnackbarHostWidget(controller);
    }

    /// Returns the bound {@link M3SnackbarController}.
    public M3SnackbarController controller() {
        return controller;
    }

    /// Returns the last bottom inset resolved from {@link M3SnackbarHost#M3_SNACKBAR_BOTTOM_INSET}.
    public float lastBottomInset() {
        return lastBottomInset;
    }

    /// Floats snackbar host overlays above standard page content while an entry is active, staying below modal dialogs.
    @Override
    public boolean isOverlay() {
        return controller.activeEntrySignal().peek() != null;
    }

    /// Matches {@link M3SnackbarWidget} overlay priority.
    @Override
    public int overlayPriority() {
        return 1;
    }

    /// Tracks foreground activation so timers start only while visible and pause cleanly when hidden.
    @Override
    protected void onActivate(EffectScope activeScope) {
        foregroundScope = activeScope;
        @Nullable M3SnackbarController.Entry active = controller.activeEntrySignal().peek();
        if (active != null) {
            if (timedEntry == active && remainingNanos > 0L) {
                armTimer(active, Duration.ofNanos(remainingNanos));
            } else {
                startTimerFor(active);
            }
        }
        activeScope.effect(() -> {
            @Nullable M3SnackbarController.Entry entry = controller.activeEntrySignal().get();
            if (entry != timedEntry) {
                cancelTimer();
                remainingNanos = 0L;
                if (entry != null) {
                    startTimerFor(entry);
                }
            }
        });
    }

    /// Suspends the active auto-dismiss deadline and saves remaining duration on `VISIBLE -> HIDDEN` or unmount.
    @Override
    protected void onDeactivate() {
        pauseTimer();
        foregroundScope = null;
    }

    /// Ensures pending timers are cancelled when unmounted.
    @Override
    protected void onUnmount() {
        cancelTimer();
        timedEntry = null;
        remainingNanos = 0L;
        foregroundScope = null;
        super.onUnmount();
    }

    /// Starts a fresh auto-dismiss deadline for {@code entry} when its duration is positive.
    private void startTimerFor(M3SnackbarController.Entry entry) {
        Duration duration = entry.request.duration().duration();
        if (duration.isZero() || duration.isNegative()) {
            timedEntry = entry;
            remainingNanos = 0L;
            return;
        }
        remainingNanos = duration.toNanos();
        armTimer(entry, duration);
    }

    /// Arms a one-shot deadline on the active foreground scope.
    private void armTimer(M3SnackbarController.Entry entry, Duration delay) {
        if (foregroundScope == null || !isMounted() || !isSubtreeActive()) return;
        cancelTimer();
        timedEntry = entry;
        timerStartedNanos = runtime().deadlines().nowNanos();
        var guard = mountGuard();
        timer = runtime().deadlines().scheduleAfter(foregroundScope, delay, () -> {
            timer = null;
            remainingNanos = 0L;
            if (guard.isAlive() && isSubtreeActive()) {
                controller.completeEntry(entry, M3SnackbarResult.DISMISSED);
            }
        });
    }

    /// Cancels the active deadline while retaining remaining nanos so reactivation resumes accurately.
    private void pauseTimer() {
        if (timer != null) {
            long elapsed = Math.max(0L, runtime().deadlines().nowNanos() - timerStartedNanos);
            remainingNanos = Math.max(1L, remainingNanos - elapsed);
            timer.cancel();
            timer = null;
        }
    }

    /// Cancels the active deadline handle without modifying {@link #timedEntry}.
    private void cancelTimer() {
        if (timer != null) {
            timer.cancel();
            timer = null;
        }
    }

    /// Builds the animated snackbar overlay slot reflecting the active controller entry.
    @Override
    protected Widget build(BuildContext cx) {
        // Re-sync overlay rank when transitioning between idle and active so empty hosts do not participate in overlay elevation.
        watchPaint(controller.activeEntrySignal()::get);
        return SwitchWidget.of(controller.activeEntrySignal(), entry -> {
            if (entry == null) {
                var empty = BoxWidget.create();
                empty.hitTestPolicy(HitTestPolicy.PASSTHROUGH);
                return empty;
            }
            var req = entry.request;
            // Disable inner widget's own timer so this host remains the sole timer owner with ActivityMode pausing.
            var snack = M3SnackbarWidget.of(req.message())
                    .dismissible(req.dismissible())
                    .duration(Duration.ZERO)
                    .onDismiss(() -> controller.completeEntry(entry, M3SnackbarResult.DISMISSED));
            if (req.actionLabel() != null) {
                snack.action(req.actionLabel(),
                        () -> controller.completeEntry(entry, M3SnackbarResult.ACTION_PERFORMED));
            }
            return new AnimatedSlot(snack);
        });
    }

    /// Positions the active snackbar with Expressive spring slide/fade entrance and inset clearance.
    @NotNullByDefault
    private final class AnimatedSlot extends ContainerWidget {
        /// Slide-up/fade progress spring (`0` hidden below lane -> `1` resting).
        private final SpringDriver entrance = Material3MotionScheme.springDriver();
        /// Mounted snackbar widget.
        private final Widget child;

        AnimatedSlot(Widget child) {
            this.child = child;
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
            style(s -> s
                    .bind(StyleKey.OPACITY, () -> Math.clamp(
                            entrance.bind(this, 1f, Material3Tokens.from(environment()).motion().defaultSpatial()),
                            0f, 1f))
                    .bind(StyleKey.TRANSLATE_Y, () -> {
                        float progress = Math.clamp(
                                entrance.bind(this, 1f, Material3Tokens.from(environment()).motion().defaultSpatial()),
                                0f, 1f);
                        return (1f - progress) * 24f;
                    }));
            children(child);
        }

        @Override
        protected void onMount() {
            super.onMount();
            // Seed hidden offset before animating smoothly to 1f (snaps instantly when animations are disabled).
            entrance.snap(0f);
            entrance.animateTo(this, 1f, Material3Tokens.from(environment()).motion().defaultSpatial());
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : limits.minWidth();
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : limits.minHeight();
            float bottomInset = Math.max(0f, environment().get(M3SnackbarHost.M3_SNACKBAR_BOTTOM_INSET));
            lastBottomInset = bottomInset;
            float maxSnackW = Math.min(MAX_WIDTH, Math.max(0f, w - HORIZONTAL_GUTTER * 2f));
            var cm = cx.layout(child, new BoxConstraints(0f, maxSnackW, 0f, Math.max(0f, h - bottomInset)), false);
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float x;
            if (w >= EXPANDED_BREAKPOINT) {
                x = rtl ? Math.max(HORIZONTAL_GUTTER, w - HORIZONTAL_GUTTER - cm.width()) : HORIZONTAL_GUTTER;
            } else {
                x = (w - cm.width()) / 2f;
            }
            float y = Math.max(0f, h - bottomInset - cm.height());
            cx.place(child, x, y);
            var size = limits.constrain(new Size(w, h));
            return LayoutMetrics.of(size.width(), size.height());
        }
    }
}
