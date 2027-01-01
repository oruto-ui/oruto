package org.glavo.oruto.core.component;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.RedactionReasons;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.task.SuspenseTracker;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Declarative async coordination boundary supporting either automatic placeholder redaction
/// or hibernating custom fallback replacement with anti-flash timing and {@link SuspenseListWidget} gating.
@NotNullByDefault
public final class SuspenseWidget extends Widget {
    /// Internal anti-flash display state independent of enclosing list gating.
    private enum LocalState {
        /// All tracked resources are settled and any minimum fallback hold has expired.
        IDLE_CONTENT,
        /// Pending resources exist, waiting for {@link #fallbackDelay} before showing fallback.
        DELAYING,
        /// Pending resources exist and fallback/placeholder is eligible to display.
        FALLBACK_SHOWN,
        /// Resources settled, holding fallback until {@link #minFallbackDuration} elapses.
        HOLDING_MIN_DURATION
    }

    /// Protected content subtree.
    private final Widget child;
    /// Optional fallback factory; {@code null} selects automatic {@link RedactionReasons#PLACEHOLDER} mode.
    private final @Nullable Supplier<? extends WidgetSource> fallbackSupplier;
    /// Delay before entering {@link LocalState#FALLBACK_SHOWN}.
    private Duration fallbackDelay = Duration.ZERO;
    /// Minimum duration a shown fallback remains visible after resources settle.
    private Duration minFallbackDuration = Duration.ZERO;
    /// Whether {@link #contentActivity} restores descendant focus on reveal.
    private boolean restoreFocus = true;
    /// Optional observer notified post-commit when effective suspended state changes.
    private @Nullable Consumer<Boolean> onSuspendedChange;

    /// Activity wrapper retaining {@link #child} while hibernated in fallback mode.
    private @Nullable ActivityWidget contentActivity;
    /// Lazily materialized fallback widget active only while displayed.
    private @Nullable Widget fallbackWidget;
    /// Mount-scoped pending resource registry exposed via {@link Environment#SUSPENSE_TRACKER}.
    private @Nullable SuspenseTracker tracker;
    /// Optional enclosing list coordinator captured at mount.
    private @Nullable SuspenseListCoordinator listCoordinator;
    /// Registration slot in {@link #listCoordinator}.
    private @Nullable SuspenseListCoordinator.Slot listSlot;
    /// Active anti-flash delay deadline.
    private @Nullable DeadlineHandle delayHandle;
    /// Active minimum fallback hold deadline.
    private @Nullable DeadlineHandle minDurationHandle;
    /// Monotonic timestamp when fallback first became eligible to display.
    private long fallbackShownAtNanos;
    /// Current anti-flash local state.
    private LocalState localState = LocalState.IDLE_CONTENT;
    /// True once content has been revealed at least once during this mount.
    private boolean hasRevealedOnce;
    /// Active placeholder redaction flag applied in {@link #childEnvironment()}.
    private boolean redactingPlaceholder;
    /// True when placeholder mode is suppressed/collapsed by an enclosing list's tail mode.
    private boolean collapsedBlank;
    /// Cached fallback-mode visibility flags synced with {@link #reconcile()}.
    private boolean contentDisplayed = true;
    /// Cached fallback-mode visibility flag synced with {@link #reconcile()}.
    private boolean fallbackDisplayed;
    /// Last effective suspended state emitted to {@link #onSuspendedChange}.
    private boolean lastReportedSuspended;

    /// Constructs a suspense boundary around {@code child}.
    private SuspenseWidget(Widget child, @Nullable Supplier<? extends WidgetSource> fallbackSupplier) {
        this.child = Objects.requireNonNull(child, "child");
        this.fallbackSupplier = fallbackSupplier;
    }

    /// Creates a boundary that unions {@link RedactionReasons#PLACEHOLDER} onto {@code child} while suspended.
    public static SuspenseWidget placeholder(WidgetSource child) {
        return new SuspenseWidget(Objects.requireNonNull(child, "child").materialize(), null);
    }

    /// Creates a boundary that hides {@code child} in an {@link ActivityWidget} and displays {@code fallback}.
    public static SuspenseWidget of(WidgetSource child, Supplier<? extends WidgetSource> fallback) {
        return new SuspenseWidget(Objects.requireNonNull(child, "child").materialize(),
                Objects.requireNonNull(fallback, "fallback"));
    }

    /// Configures the delay before showing fallback or placeholder redaction.
    public SuspenseWidget fallbackDelay(Duration delay) {
        checkMutation();
        Objects.requireNonNull(delay, "delay");
        if (delay.isNegative()) throw new IllegalArgumentException("fallbackDelay must not be negative: " + delay);
        this.fallbackDelay = delay;
        return this;
    }

    /// Configures the minimum duration a shown fallback remains visible after resources settle.
    public SuspenseWidget minFallbackDuration(Duration duration) {
        checkMutation();
        Objects.requireNonNull(duration, "duration");
        if (duration.isNegative()) {
            throw new IllegalArgumentException("minFallbackDuration must not be negative: " + duration);
        }
        this.minFallbackDuration = duration;
        return this;
    }

    /// Controls whether focus returns to the previously focused descendant after fallback reveal.
    public SuspenseWidget restoreFocusOnReveal(boolean enabled) {
        checkMutation();
        this.restoreFocus = enabled;
        if (contentActivity != null) contentActivity.restoreFocus(enabled);
        return this;
    }

    /// Registers a callback invoked post-commit whenever effective suspended state changes.
    public SuspenseWidget onSuspendedChange(@Nullable Consumer<Boolean> listener) {
        checkMutation();
        this.onSuspendedChange = listener;
        return this;
    }

    /// Returns the mount-scoped {@link SuspenseTracker}, or {@code null} when detached.
    public @Nullable SuspenseTracker tracker() {
        return tracker;
    }

    /// Reports whether this boundary is currently displaying fallback/placeholder or waiting on a list gate.
    public boolean isSuspended() {
        return !contentDisplayed;
    }

    /// Requests structural reconciliation on this boundary when mounted.
    void requestReconcile() {
        if (isMounted()) host().structure(this);
    }

    /// Reports whether this boundary is locally ready to reveal.
    private boolean isLocalReady() {
        return localState == LocalState.IDLE_CONTENT;
    }

    /// Advances the anti-flash state machine when {@link #tracker}'s pending count changes.
    private void onPendingCountChanged(int count) {
        if (!isMounted()) return;
        if (count > 0) {
            cancelMinDuration();
            if (localState == LocalState.IDLE_CONTENT) {
                if (fallbackDelay.isZero()) {
                    localState = LocalState.FALLBACK_SHOWN;
                    fallbackShownAtNanos = runtime().deadlines().nowNanos();
                } else {
                    localState = LocalState.DELAYING;
                    delayHandle = runtime().deadlines().scheduleAfter(mountScope(), fallbackDelay,
                            this::onFallbackDelayElapsed);
                }
            } else if (localState == LocalState.HOLDING_MIN_DURATION) {
                localState = LocalState.FALLBACK_SHOWN;
            }
        } else {
            cancelDelay();
            if (localState == LocalState.DELAYING) {
                localState = LocalState.IDLE_CONTENT;
            } else if (localState == LocalState.FALLBACK_SHOWN) {
                long now = runtime().deadlines().nowNanos();
                long minNanos = minFallbackDuration.toNanos();
                long elapsed = now - fallbackShownAtNanos;
                if (!minFallbackDuration.isZero() && minNanos - elapsed > 0L) {
                    localState = LocalState.HOLDING_MIN_DURATION;
                    minDurationHandle = runtime().deadlines().scheduleAt(mountScope(),
                            fallbackShownAtNanos + minNanos, this::onMinFallbackElapsed);
                } else {
                    localState = LocalState.IDLE_CONTENT;
                }
            }
        }
        if (listSlot != null) {
            listSlot.setLocalReady(isLocalReady());
        }
        requestReconcile();
    }

    /// Transitions from {@link LocalState#DELAYING} to {@link LocalState#FALLBACK_SHOWN}.
    private void onFallbackDelayElapsed() {
        delayHandle = null;
        if (!isMounted() || localState != LocalState.DELAYING) return;
        localState = LocalState.FALLBACK_SHOWN;
        fallbackShownAtNanos = runtime().deadlines().nowNanos();
        if (listSlot != null) listSlot.setLocalReady(false);
        requestReconcile();
    }

    /// Transitions from {@link LocalState#HOLDING_MIN_DURATION} to {@link LocalState#IDLE_CONTENT}.
    private void onMinFallbackElapsed() {
        minDurationHandle = null;
        if (!isMounted() || localState != LocalState.HOLDING_MIN_DURATION) return;
        localState = LocalState.IDLE_CONTENT;
        if (listSlot != null) listSlot.setLocalReady(true);
        requestReconcile();
    }

    /// Cancels any armed fallback delay deadline.
    private void cancelDelay() {
        if (delayHandle != null) {
            delayHandle.cancel();
            delayHandle = null;
        }
    }

    /// Cancels any armed minimum fallback duration deadline.
    private void cancelMinDuration() {
        if (minDurationHandle != null) {
            minDurationHandle.cancel();
            minDurationHandle = null;
        }
    }

    /// Injects this boundary's tracker, isolates nested lists, and unions placeholder redaction when active.
    @Override
    protected Environment childEnvironment() {
        Environment env = environment.with(SuspenseListCoordinator.KEY, null);
        if (tracker != null) {
            env = env.with(Environment.SUSPENSE_TRACKER, tracker);
        }
        if (redactingPlaceholder) {
            env = env.with(Environment.REDACTION_REASONS,
                    env.get(Environment.REDACTION_REASONS).union(RedactionReasons.PLACEHOLDER));
        }
        return env;
    }

    /// Returns only the currently visible child for painting, hit-testing, focus, and semantics.
    @Override
    public @Unmodifiable List<Widget> activeChildren() {
        if (fallbackSupplier == null) {
            return collapsedBlank ? List.of() : super.activeChildren();
        }
        if (fallbackDisplayed && fallbackWidget != null) {
            return List.of(fallbackWidget);
        }
        if (contentDisplayed && contentActivity != null) {
            return List.of(contentActivity);
        }
        return List.of();
    }

    /// Measures and places only the active visible child.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var active = activeChildren();
        if (active.isEmpty()) {
            return LayoutMetrics.of(limits.minWidth(), limits.minHeight());
        }
        var target = active.getFirst();
        var metrics = cx.layout(target, limits, cx.parentUsesBaseline());
        cx.place(target, 0f, 0f);
        return metrics;
    }

    /// Reports intrinsic extent strictly from the active visible child.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        var active = activeChildren();
        return active.isEmpty() ? 0f : cx.intrinsic(active.getFirst());
    }

    /// Mounts the protected child with an unpaused tracker and queues Frame-1 reconciliation.
    @Override
    void attach() {
        tracker = SuspenseTracker.create(mountScope(), runtime(), this::onPendingCountChanged);
        localState = LocalState.IDLE_CONTENT;
        hasRevealedOnce = false;
        fallbackShownAtNanos = 0L;
        redactingPlaceholder = false;
        collapsedBlank = false;
        contentDisplayed = true;
        fallbackDisplayed = false;
        lastReportedSuspended = false;

        listCoordinator = environment.get(SuspenseListCoordinator.KEY);
        if (listCoordinator != null) {
            listSlot = listCoordinator.register(this, true);
        }

        Widget initialChild;
        if (fallbackSupplier != null) {
            if (contentActivity == null) {
                contentActivity = ActivityWidget.of(ActivityMode.VISIBLE, child);
            } else {
                org.glavo.oruto.core.internal.CoreInternalAccess.setActivityVisible(contentActivity, true);
            }
            contentActivity.restoreFocus(restoreFocus);
            initialChild = contentActivity;
        } else {
            initialChild = child;
        }
        host().replace(this, List.of(initialChild));
        if (listSlot != null) {
            listSlot.setLocalReady(isLocalReady());
        }
        host().structure(this);
    }

    /// Applies anti-flash and list-gate visibility atomically inside structural reconciliation.
    @Override
    void reconcile() {
        boolean localReady = isLocalReady();
        boolean gateAllowsReveal = listSlot == null || listSlot.allowsReveal();
        boolean gateAllowsFallback = listSlot == null || listSlot.allowsFallback();
        boolean fallbackEligible = localState == LocalState.FALLBACK_SHOWN
                || localState == LocalState.HOLDING_MIN_DURATION
                || (localReady && !gateAllowsReveal && (fallbackDelay.isZero() || fallbackShownAtNanos != 0L));
        boolean displayContent = (localReady && gateAllowsReveal)
                || (hasRevealedOnce && !fallbackEligible && gateAllowsReveal);
        boolean displayFallback = !displayContent && fallbackEligible && gateAllowsFallback;
        if (displayContent) {
            hasRevealedOnce = true;
        }

        boolean visibilityChanged = contentDisplayed != displayContent || fallbackDisplayed != displayFallback;
        contentDisplayed = displayContent;
        fallbackDisplayed = displayFallback;

        if (fallbackSupplier == null) {
            boolean wantRedact = displayFallback;
            boolean wantCollapsed = !displayContent && !displayFallback && !gateAllowsFallback;
            if (wantRedact != redactingPlaceholder) {
                redactingPlaceholder = wantRedact;
                host().refreshEnvironment(this);
            }
            if (wantCollapsed != collapsedBlank) {
                collapsedBlank = wantCollapsed;
                host().markHitGeometryDirty();
                host().markDirtyInternal(this,
                        DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
            }
        } else {
            var activity = Objects.requireNonNull(contentActivity);
            if (displayFallback) {
                org.glavo.oruto.core.internal.CoreInternalAccess.setActivityVisible(activity, false);
                if (fallbackWidget == null) {
                    var supplier = fallbackSupplier;
                    fallbackWidget = host().initialize(() -> supplier.get().materialize());
                }
                if (children.size() != 2 || children.get(1) != fallbackWidget) {
                    host().replace(this, List.of(activity, fallbackWidget));
                }
            } else {
                if (children.size() != 1) {
                    host().replace(this, List.of(activity));
                    fallbackWidget = null;
                }
                org.glavo.oruto.core.internal.CoreInternalAccess.setActivityVisible(activity, displayContent);
            }
            if (visibilityChanged) {
                host().markHitGeometryDirty();
                host().markDirtyInternal(this,
                        DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
            }
        }

        boolean suspended = !displayContent;
        if (suspended != lastReportedSuspended) {
            lastReportedSuspended = suspended;
            @Nullable Consumer<Boolean> listener = onSuspendedChange;
            if (listener != null) {
                runtime().scheduleAfterCommit(() -> listener.accept(suspended));
            }
        }
    }

    /// Cancels anti-flash deadlines, unregisters from any enclosing list, and clears generated links.
    @Override
    void detach() {
        cancelDelay();
        cancelMinDuration();
        if (listCoordinator != null && listSlot != null) {
            listCoordinator.unregister(listSlot);
        }
        listCoordinator = null;
        listSlot = null;
        tracker = null;
        fallbackWidget = null;
        clearGenerated();
    }
}
