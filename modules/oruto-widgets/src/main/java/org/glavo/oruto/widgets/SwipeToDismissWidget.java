package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scroll.AnchoredDragConfig;
import org.glavo.oruto.core.scroll.AnchoredDragState;
import org.glavo.oruto.core.scroll.DraggableAnchors;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.widgets.AnimatedSizeWidget;
import org.glavo.oruto.text.TextDirection;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Horizontal swipe-to-dismiss container built on {@link AnchoredDragState} and {@link AnimatedSizeWidget}.
///
/// Honors RTL layout direction, supports vetoable {@code confirmDismiss}, optional height collapse
/// after dismissal, reactive reveal progress signals for action backgrounds, and accessible
/// {@link org.glavo.oruto.core.semantics.SemanticCustomAction} triggers.
@NotNullByDefault
public final class SwipeToDismissWidget extends ContainerWidget {
    /// Internal anchor targets backing {@link #dragState}.
    private enum SwipeAnchor { SETTLED, DISMISSED_START, DISMISSED_END }

    /// Semantic custom action identifiers.
    public static final String ACTION_DISMISS_START = "swipe.dismissStart";
    public static final String ACTION_DISMISS_END = "swipe.dismissEnd";

    /// Anchor-based drag and spring-settling state machine.
    private final AnchoredDragState<SwipeAnchor> dragState;
    /// Logical foreground item content.
    private final Widget content;
    /// Optional background revealed on {@link SwipeDirection#START_TO_END} swipe.
    private @Nullable Widget startBg;
    /// Optional background revealed on {@link SwipeDirection#END_TO_START} swipe.
    private @Nullable Widget endBg;
    /// Reactive start-edge reveal fraction in {@code [0, 1]}.
    private final ReadableFloatSignal startReveal;
    /// Reactive end-edge reveal fraction in {@code [0, 1]}.
    private final ReadableFloatSignal endReveal;
    /// Whether this item has been confirmed dismissed.
    private final BooleanSignal dismissed = Signal.ofBoolean(false);
    /// Inner track hosting backgrounds behind the translating foreground content.
    private final Track track;
    /// Optional animated height-collapse wrapper.
    private final AnimatedSizeWidget sizeWrapper;
    /// Permitted swipe directions.
    private SwipeDirection directions = SwipeDirection.BOTH;
    /// Positional dismiss fraction in {@code (0, 1)}.
    private float dismissThreshold = 0.4f;
    /// Optional veto predicate evaluated before committing dismissal.
    private @Nullable Predicate<SwipeDirection> confirmDismiss;
    /// Optional callback fired once per confirmed dismissal.
    private @Nullable Consumer<SwipeDirection> onDismissed;
    /// Whether dismissed items collapse height to zero via {@link AnimatedSizeWidget}.
    private boolean collapseOnDismiss = true;
    /// Accessible custom action label for {@link SwipeDirection#START_TO_END}.
    private @Nullable String startActionLabel;
    /// Accessible custom action label for {@link SwipeDirection#END_TO_START}.
    private @Nullable String endActionLabel;
    /// Tracks whether {@link #onDismissed} has already fired for the current dismissal.
    private boolean dismissNotified;
    /// Last layout width used for anchor and reveal computation.
    private float lastWidth;
    /// Last RTL direction used for anchor computation.
    private boolean lastRtl;
    /// Last directions used when building anchors.
    private @Nullable SwipeDirection lastAnchorDirections;

    /// Creates a swipe-to-dismiss wrapper around {@code content}.
    private SwipeToDismissWidget(WidgetSource content) {
        this.content = Objects.requireNonNull(content, "content").materialize();
        this.dragState = new AnchoredDragState<>(SwipeAnchor.SETTLED, buildDragConfig(dismissThreshold));
        this.startReveal = new ReadableFloatSignal() {
            @Override public float get() { return computeReveal(dragState.offset().get(), true); }
            @Override public float peek() { return computeReveal(dragState.peekOffset(), true); }
        };
        this.endReveal = new ReadableFloatSignal() {
            @Override public float get() { return computeReveal(dragState.offset().get(), false); }
            @Override public float peek() { return computeReveal(dragState.peekOffset(), false); }
        };
        this.dragState.confirmValueChange(this::allowAnchor);
        this.dragState.onTargetCommit(this::handleTargetCommit);
        this.track = new Track(this);
        this.sizeWrapper = AnimatedSizeWidget.create();
        this.sizeWrapper.children(this.track);
        super.children(this.sizeWrapper);
        WidgetDirectives.anchoredDraggable(this.dragState, ScrollAxis.HORIZONTAL).attach(this);
    }

    /// Creates a swipe-to-dismiss wrapper around {@code content}.
    public static SwipeToDismissWidget of(WidgetSource content) {
        return new SwipeToDismissWidget(content);
    }

    private static AnchoredDragConfig buildDragConfig(float threshold) {
        return new AnchoredDragConfig(
                distance -> distance * threshold,
                AnchoredDragConfig.DEFAULT.velocityThreshold(),
                AnchoredDragConfig.DEFAULT.springSpec(),
                AnchoredDragConfig.DEFAULT.rubberBandFactor());
    }

    private float computeReveal(float off, boolean startSide) {
        if (!Float.isFinite(off) || lastWidth <= 0f) return 0f;
        float signed = lastRtl ? -off : off;
        float raw = startSide ? signed : -signed;
        return raw <= 0f ? 0f : Math.clamp(raw / lastWidth, 0f, 1f);
    }

    private boolean allows(SwipeDirection dir) {
        return switch (dir) {
            case NONE -> false;
            case START_TO_END -> directions == SwipeDirection.START_TO_END || directions == SwipeDirection.BOTH;
            case END_TO_START -> directions == SwipeDirection.END_TO_START || directions == SwipeDirection.BOTH;
            case BOTH -> directions == SwipeDirection.BOTH;
        };
    }

    private boolean allowAnchor(SwipeAnchor anchor) {
        return switch (anchor) {
            case SETTLED -> true;
            case DISMISSED_START -> allows(SwipeDirection.START_TO_END)
                    && (confirmDismiss == null || confirmDismiss.test(SwipeDirection.START_TO_END));
            case DISMISSED_END -> allows(SwipeDirection.END_TO_START)
                    && (confirmDismiss == null || confirmDismiss.test(SwipeDirection.END_TO_START));
        };
    }

    private void handleTargetCommit(SwipeAnchor anchor) {
        if (anchor == SwipeAnchor.SETTLED) {
            dismissNotified = false;
            dismissed.set(false);
            return;
        }
        SwipeDirection dir = anchor == SwipeAnchor.DISMISSED_START
                ? SwipeDirection.START_TO_END
                : SwipeDirection.END_TO_START;
        notifyDismissed(dir);
    }

    private void notifyDismissed(SwipeDirection dir) {
        if (dismissNotified) return;
        dismissNotified = true;
        dismissed.set(true);
        if (collapseOnDismiss) {
            sizeWrapper.markDirty(DirtyDomain.LAYOUT);
        }
        if (onDismissed != null) {
            onDismissed.accept(dir);
        }
    }

    /// Configures permitted swipe directions.
    public SwipeToDismissWidget directions(SwipeDirection value) {
        checkMutation();
        directions = Objects.requireNonNull(value, "value");
        lastAnchorDirections = null;
        syncCustomActions();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Installs a background widget revealed during {@link SwipeDirection#START_TO_END} swipes.
    public SwipeToDismissWidget startBackground(@Nullable Function<ReadableFloatSignal, ? extends WidgetSpec> builder) {
        checkBeforeMount();
        startBg = builder == null ? null : Objects.requireNonNull(builder.apply(startReveal), "startBackground").materialize();
        track.syncChildren();
        return this;
    }

    /// Installs a background widget revealed during {@link SwipeDirection#END_TO_START} swipes.
    public SwipeToDismissWidget endBackground(@Nullable Function<ReadableFloatSignal, ? extends WidgetSpec> builder) {
        checkBeforeMount();
        endBg = builder == null ? null : Objects.requireNonNull(builder.apply(endReveal), "endBackground").materialize();
        track.syncChildren();
        return this;
    }

    /// Sets the fractional travel distance in {@code (0, 1)} required to dismiss without a fling.
    public SwipeToDismissWidget dismissThreshold(float fraction) {
        checkMutation();
        if (!(fraction > 0f && fraction < 1f) || !Float.isFinite(fraction)) {
            throw new IllegalArgumentException("dismissThreshold must be in (0, 1): " + fraction);
        }
        dismissThreshold = fraction;
        dragState.config(buildDragConfig(fraction));
        return this;
    }

    /// Sets an optional predicate invoked before dismissal commits; returning {@code false} springs back.
    public SwipeToDismissWidget confirmDismiss(@Nullable Predicate<SwipeDirection> predicate) {
        checkMutation();
        confirmDismiss = predicate;
        return this;
    }

    /// Sets an optional callback notified once per confirmed dismissal.
    public SwipeToDismissWidget onDismissed(@Nullable Consumer<SwipeDirection> listener) {
        checkMutation();
        onDismissed = listener;
        return this;
    }

    /// Controls whether height collapses smoothly after confirmed dismissal (default {@code true}).
    public SwipeToDismissWidget collapseOnDismiss(boolean enabled) {
        checkMutation();
        collapseOnDismiss = enabled;
        return this;
    }

    /// Sets the accessible custom action label for {@link SwipeDirection#START_TO_END}.
    public SwipeToDismissWidget startActionLabel(@Nullable String label) {
        checkMutation();
        startActionLabel = label;
        syncCustomActions();
        return this;
    }

    /// Sets the accessible custom action label for {@link SwipeDirection#END_TO_START}.
    public SwipeToDismissWidget endActionLabel(@Nullable String label) {
        checkMutation();
        endActionLabel = label;
        syncCustomActions();
        return this;
    }

    /// Programmatically triggers dismissal in {@code direction}, honoring {@link #confirmDismiss}.
    public boolean dismiss(SwipeDirection direction) {
        Objects.requireNonNull(direction, "direction");
        if (!allows(direction)) return false;
        SwipeAnchor target = direction == SwipeDirection.START_TO_END
                ? SwipeAnchor.DISMISSED_START
                : SwipeAnchor.DISMISSED_END;
        if (!allowAnchor(target)) {
            dragState.animateTo(SwipeAnchor.SETTLED);
            return false;
        }
        dragState.animateTo(target);
        notifyDismissed(direction);
        return true;
    }

    /// Restores a dismissed item back to {@code SETTLED} (for example from an Undo action).
    public void reset() {
        dismissNotified = false;
        dismissed.set(false);
        dragState.snapTo(SwipeAnchor.SETTLED);
        sizeWrapper.markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
    }

    /// Returns the underlying {@link AnchoredDragState} offset signal in logical pixels.
    public float dragOffset() {
        float off = dragState.peekOffset();
        return Float.isFinite(off) ? off : 0f;
    }

    /// Reports whether this item is currently confirmed dismissed.
    public boolean isDismissed() {
        return dismissed.peek();
    }

    /// Returns the reactive start-edge reveal progress in {@code [0, 1]}.
    public ReadableFloatSignal startProgress() {
        return startReveal;
    }

    /// Returns the reactive end-edge reveal progress in {@code [0, 1]}.
    public ReadableFloatSignal endProgress() {
        return endReveal;
    }

    /// Reports whether this widget's drag state is currently settled with no active ticker.
    public boolean isSettled() {
        return !dragState.peekDragging() && !dragState.peekSettling();
    }

    private void syncCustomActions() {
        if (allows(SwipeDirection.START_TO_END) && startActionLabel != null && !startActionLabel.isBlank()) {
            customSemanticAction(ACTION_DISMISS_START, startActionLabel, () -> !isDismissed(),
                    () -> dismiss(SwipeDirection.START_TO_END));
        } else {
            removeCustomSemanticAction(ACTION_DISMISS_START);
        }
        if (allows(SwipeDirection.END_TO_START) && endActionLabel != null && !endActionLabel.isBlank()) {
            customSemanticAction(ACTION_DISMISS_END, endActionLabel, () -> !isDismissed(),
                    () -> dismiss(SwipeDirection.END_TO_START));
        } else {
            removeCustomSemanticAction(ACTION_DISMISS_END);
        }
    }

    @Override
    protected void onMount() {
        super.onMount();
    }

    @Override
    public boolean isViewportClipBoundary() {
        return true;
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var sm = cx.layout(sizeWrapper, limits, cx.parentUsesBaseline());
        cx.place(sizeWrapper, 0f, 0f);
        return sm;
    }

    private void ensureAnchors(float width, boolean rtl) {
        if (width == lastWidth && rtl == lastRtl && directions == lastAnchorDirections) return;
        lastWidth = width;
        lastRtl = rtl;
        lastAnchorDirections = directions;
        var builder = DraggableAnchors.<SwipeAnchor>builder().at(SwipeAnchor.SETTLED, 0f);
        if (width > 0f) {
            if (allows(SwipeDirection.START_TO_END)) {
                builder.at(SwipeAnchor.DISMISSED_START, rtl ? -width : width);
            }
            if (allows(SwipeDirection.END_TO_START)) {
                builder.at(SwipeAnchor.DISMISSED_END, rtl ? width : -width);
            }
        }
        dragState.updateAnchors(builder.build());
    }

    /// Inner track drawing reveal backgrounds behind the horizontally translated foreground content.
    @NotNullByDefault
    private static final class Track extends ContainerWidget {
        private final SwipeToDismissWidget owner;

        Track(SwipeToDismissWidget owner) {
            this.owner = owner;
            syncChildren();
        }

        @Override
        protected void onMount() {
            super.onMount();
            watchLayoutChange(() -> {
                owner.dragState.offset().get();
                return true;
            });
        }

        void syncChildren() {
            var list = new ArrayList<Widget>(3);
            if (owner.startBg != null) list.add(owner.startBg);
            if (owner.endBg != null) list.add(owner.endBg);
            list.add(owner.content);
            super.children(list.toArray(Widget[]::new));
        }

        @Override
        public @Unmodifiable List<Widget> activeChildren() {
            float off = owner.dragOffset();
            float signed = owner.lastRtl ? -off : off;
            if (signed > 0f && owner.startBg != null) return List.of(owner.startBg, owner.content);
            if (signed < 0f && owner.endBg != null) return List.of(owner.endBg, owner.content);
            return List.of(owner.content);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            boolean rtl = owner.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            var cm = cx.layout(owner.content, limits, cx.parentUsesBaseline());
            float w = cm.width();
            float h = cm.height();
            owner.ensureAnchors(w, rtl);
            float off = owner.dragOffset();
            float signed = rtl ? -off : off;
            if (signed > 0f && owner.startBg != null) {
                cx.layout(owner.startBg, BoxConstraints.tight(new Size(w, h)), false);
                cx.place(owner.startBg, 0f, 0f);
            }
            if (signed < 0f && owner.endBg != null) {
                cx.layout(owner.endBg, BoxConstraints.tight(new Size(w, h)), false);
                cx.place(owner.endBg, 0f, 0f);
            }
            cx.place(owner.content, off, 0f);
            if (owner.collapseOnDismiss && owner.isDismissed()) {
                return LayoutMetrics.of(w, limits.minHeight());
            }
            return cm;
        }
    }
}
