package org.glavo.oruto.core.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.MountGuard;
import org.glavo.oruto.core.component.ActivityModeHost;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Retains a mounted subtree while hibernating layout, painting, hit-testing, focus, effects,
/// tickers, and {@link #activeScope()} whenever switched to {@link ActivityMode#HIDDEN}.
@NotNullByDefault
public final class ActivityWidget extends ContainerWidget implements ActivityModeHost {
    /// Transitions this activity boundary between visible and hibernated modes.
    @Override
    public void setActivityVisible(boolean visible) {
        applyMode(visible ? ActivityMode.VISIBLE : ActivityMode.HIDDEN);
    }

    /// Guarded snapshot of the last descendant holding focus before hibernation.
    @NotNullByDefault
    private record SavedFocus(FocusTarget target, MountGuard guard, FocusOrigin origin, boolean visible) {}

    /// Optional reactive {@link ActivityMode} source.
    private final @Nullable ReadableSignal<ActivityMode> modeSignal;
    /// Optional reactive boolean visibility source mapped to {@link ActivityMode}.
    private final @Nullable ReadableBooleanSignal visibleSignal;
    /// Current activity mode governing descendants.
    private ActivityMode currentMode;
    /// Whether focus is restored to the previously focused descendant on return to {@link ActivityMode#VISIBLE}.
    private boolean restoreFocus = true;
    /// Saved descendant focus target captured prior to hibernation.
    private @Nullable SavedFocus lastFocused;
    /// When true, layout and intrinsic queries still measure the child while keeping it hibernated.
    private boolean measureWhenHidden;

    /// Package-private option used by {@link IndexedStackWidget} to preserve max bounding boxes across switches.
    ActivityWidget measureWhenHidden(boolean enabled) {
        this.measureWhenHidden = enabled;
        return this;
    }

    /// Constructs a retained activity boundary around {@code child}.
    private ActivityWidget(@Nullable ReadableSignal<ActivityMode> modeSignal,
                           @Nullable ReadableBooleanSignal visibleSignal,
                           ActivityMode initialMode,
                           Widget child) {
        this.modeSignal = modeSignal;
        this.visibleSignal = visibleSignal;
        this.currentMode = Objects.requireNonNull(initialMode, "initialMode");
        children(Objects.requireNonNull(child, "child"));
    }

    /// Creates an activity container driven imperatively starting in {@code mode}.
    public static ActivityWidget of(ActivityMode mode, Widget child) {
        return new ActivityWidget(null, null, Objects.requireNonNull(mode, "mode"), child);
    }

    /// Creates an activity container driven reactively by {@code mode}.
    public static ActivityWidget of(ReadableSignal<ActivityMode> mode, Widget child) {
        Objects.requireNonNull(mode, "mode");
        return new ActivityWidget(mode, null, Objects.requireNonNull(mode.peek(), "mode"), child);
    }

    /// Creates an activity container visible whenever {@code visible} is {@code true}.
    public static ActivityWidget visible(ReadableBooleanSignal visible, Widget child) {
        Objects.requireNonNull(visible, "visible");
        return new ActivityWidget(null, visible, visible.peek() ? ActivityMode.VISIBLE : ActivityMode.HIDDEN, child);
    }

    /// Returns the current {@link ActivityMode}.
    public ActivityMode mode() {
        return currentMode;
    }

    /// Package-private helper used by {@link IndexedStackWidget} during reactive propagation.
    void setModeInternal(ActivityMode mode) {
        applyMode(Objects.requireNonNull(mode, "mode"));
    }

    /// Updates the activity mode imperatively, hibernating or reactivating descendants immediately.
    public ActivityWidget mode(ActivityMode mode) {
        checkMutation();
        applyMode(Objects.requireNonNull(mode, "mode"));
        return this;
    }

    /// Controls whether the previously focused descendant regains focus on returning to {@link ActivityMode#VISIBLE}.
    public ActivityWidget restoreFocus(boolean enabled) {
        checkMutation();
        restoreFocus = enabled;
        if (!enabled) lastFocused = null;
        return this;
    }

    /// Reports whether focus restoration on reactivation is enabled.
    public boolean restoreFocus() {
        return restoreFocus;
    }

    /// Applies a mode transition, capturing or restoring descendant focus around activity synchronization.
    private void applyMode(ActivityMode next) {
        if (next == currentMode) return;
        if (!isMounted()) {
            currentMode = next;
            return;
        }
        if (next == ActivityMode.HIDDEN) {
            if (restoreFocus && isSubtreeActive()) {
                var fm = runtime().focusManager();
                var cur = fm.currentFocus();
                if (cur != null && cur.widget() != this && fm.isAncestorOrSelfFocused(this)) {
                    var origin = fm.currentFocusOrigin();
                    lastFocused = new SavedFocus(cur, cur.widget().mountGuard(),
                            origin == null ? FocusOrigin.PROGRAMMATIC : origin, fm.isFocusVisible());
                } else {
                    lastFocused = null;
                }
            } else {
                lastFocused = null;
            }
            currentMode = ActivityMode.HIDDEN;
            syncSubtreeActivity();
        } else {
            currentMode = ActivityMode.VISIBLE;
            syncSubtreeActivity();
            if (restoreFocus && lastFocused != null) {
                var saved = lastFocused;
                lastFocused = null;
                runtime().scheduleAfterCommit(() -> {
                    if (restoreFocus && saved.guard().isAlive() && isSubtreeActive()
                            && currentMode == ActivityMode.VISIBLE) {
                        var fm = runtime().focusManager();
                        if (fm.currentFocus() == null) {
                            fm.requestFocus(saved.target(), saved.origin(), saved.visible());
                        }
                    }
                });
            } else {
                lastFocused = null;
            }
        }
    }

    /// Keeps this activity's own {@code mountScope} unpaused while hibernating its descendants when hidden.
    @Override
    protected boolean childSubtreeActive() {
        return isSubtreeActive() && currentMode == ActivityMode.VISIBLE;
    }

    /// Excludes hidden descendants from painting, hit-testing, focus, and semantics.
    @Override
    public @Unmodifiable List<Widget> activeChildren() {
        return currentMode == ActivityMode.VISIBLE ? super.activeChildren() : List.of();
    }

    /// Skips measuring hidden descendants unless {@link #measureWhenHidden} is enabled.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        if ((currentMode == ActivityMode.HIDDEN && !measureWhenHidden) || children().isEmpty()) {
            return LayoutMetrics.of(limits.minWidth(), limits.minHeight());
        }
        var child = children().getFirst();
        var metrics = cx.layout(child, limits, cx.parentUsesBaseline());
        cx.place(child, 0f, 0f);
        return metrics;
    }

    /// Reports zero intrinsic extent while hidden unless {@link #measureWhenHidden} is enabled.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        if ((currentMode == ActivityMode.HIDDEN && !measureWhenHidden) || children().isEmpty()) {
            return 0f;
        }
        return cx.intrinsic(children().getFirst());
    }

    /// Subscribes to the reactive mode or visibility source on this activity's unpaused mount scope.
    @Override
    protected void onMount() {
    super.onMount();
        if (modeSignal != null) {
            mountScope().effect(() -> applyMode(Objects.requireNonNull(modeSignal.get(), "mode")));
        } else if (visibleSignal != null) {
            mountScope().effect(() -> applyMode(visibleSignal.get() ? ActivityMode.VISIBLE : ActivityMode.HIDDEN));
        }
    }

    /// Drops any retained focus target on unmount.
    @Override
    protected void onUnmount() {
        lastFocused = null;
        super.onUnmount();
    }
}
