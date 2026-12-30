package org.glavo.oruto.widgets;

import org.glavo.oruto.theme.AdaptivePolicy;
import java.util.List;
import java.util.Objects;
import java.util.function.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.widgets.*;
import org.jetbrains.annotations.*;
import org.glavo.oruto.core.host.WindowHostSession;

/// Controlled list navigation with a persistent selection and an optional adjustable divider.
@NotNullByDefault
public final class ListDetailPaneWidget extends ContainerWidget {
    /// Authoritative navigation state.
    private final ReadableBooleanSignal showingDetail;
    /// Returns to the list in compact mode.
    private final Runnable back;
    /// Creates the list for the current branch.
    private final Supplier<Widget> list;
    /// Builds the live detail slot with its mode-specific fallback.
    private final Function<Supplier<Widget>, Widget> slot;
    /// Placeholder for a wide window without a selection.
    private Supplier<Widget> empty = BoxWidget::create;
    /// Preferred and permitted list extents.
    private float width = 320, min, max = Float.POSITIVE_INFINITY;
    /// User-adjusted divider proportion survives compact navigation.
    private final Signal<Float> ratio = Signal.of(.34f);
    /// Enable the interactive divider.
    private boolean resizable = true;
    /// Whether the mounted pane participates in Back dispatch.
    private boolean handleBack = true;
    /// Optional physical inset consumption.
    private boolean safe;
    /// Width at which the layout splits.
    private float threshold = Float.NaN;
    /// Current structural switch.
    private BreakpointSwitchWidget<Boolean> compact;
    /// Navigation registration for this mount.
    private @Nullable Runnable unsubscribe;
    /// Read-only projection of the current branch.
    private final ReadableBooleanSignal dual = new ReadableBooleanSignal() {
        /// Observes the current branch.
        @Override public boolean get() { return !compact.activeKey().get(); }
        /// Reads the current branch without subscribing.
        @Override public boolean peek() { return !compact.activeKey().peek(); }
    };

    /// Keeps the navigation state outside both layout branches.
    private ListDetailPaneWidget(ReadableBooleanSignal showingDetail, Runnable back, Supplier<Widget> list,
                           Function<Supplier<Widget>, Widget> slot) {
        this.showingDetail = Objects.requireNonNull(showingDetail);
        this.back = Objects.requireNonNull(back);
        this.list = Objects.requireNonNull(list);
        this.slot = slot;
        compact = switcher();
        children(compact);
    }

    /// Uses an externally controlled detail visibility flag.
    public static ListDetailPaneWidget controlled(ReadableBooleanSignal showingDetail, Runnable onNavigateBack,
                                             Supplier<Widget> listBuilder, Supplier<Widget> detailBuilder) {
        Objects.requireNonNull(detailBuilder);
        var visible = Signal.computed(showingDetail::get);
        return new ListDetailPaneWidget(showingDetail, onNavigateBack, listBuilder,
                fallback -> SwitchWidget.of(visible, show -> (show ? detailBuilder : fallback).get()));
    }

    /// Null selection displays the list or wide placeholder. Back clears the selection.
    public static <T> ListDetailPaneWidget ofSelection(ReadableSignal<@Nullable T> selection,
                                                 Consumer<@Nullable T> setSelection,
                                                 Supplier<Widget> listBuilder, Function<T, Widget> detailBuilder,
                                                 Supplier<Widget> emptyDetailBuilder) {
        Objects.requireNonNull(selection);
        Objects.requireNonNull(setSelection);
        Objects.requireNonNull(detailBuilder);
        return new ListDetailPaneWidget(Signal.computedBoolean(() -> selection.get() != null),
                () -> setSelection.accept(null), listBuilder,
                fallback -> SwitchWidget.of(selection, item -> item == null ? fallback.get() : detailBuilder.apply(item)))
                .emptyDetail(emptyDetailBuilder);
    }

    /// Sets the width at which both panes become visible.
    public ListDetailPaneWidget breakpoint(float value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        threshold = extent(value);
        compact = switcher();
        children(safe ? SafeAreaWidget.of(compact) : compact);
        return this;
    }

    /// Sets the fixed list width.
    public ListDetailPaneWidget listWidth(float value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        width = extent(value);
        return this;
    }

    /// Limits list shrinking.
    public ListDetailPaneWidget listMinWidth(float value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        if (extent(value) > max) throw new IllegalArgumentException("Minimum exceeds maximum");
        min = value;
        return this;
    }

    /// Limits list expansion.
    public ListDetailPaneWidget listMaxWidth(float value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        if (extent(value) < min) throw new IllegalArgumentException("Maximum below minimum");
        max = value;
        return this;
    }

    /// Sets the initial adjustable share.
    public ListDetailPaneWidget listRatio(float value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        if (!(value > 0 && value < 1)) throw new IllegalArgumentException("Invalid list ratio");
        ratio.set(value);
        return this;
    }

    /// Uses an accessible divider when enabled.
    public ListDetailPaneWidget resizable(boolean value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        resizable = value;
        return this;
    }

    /// Sets the wide detail placeholder.
    public ListDetailPaneWidget emptyDetail(Supplier<Widget> value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        empty = Objects.requireNonNull(value);
        return this;
    }

    /// Participates in nested system navigation.
    public ListDetailPaneWidget handleSystemBack(boolean value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        handleBack = value;
        return this;
    }

    /// Consumes system insets around the entire pane.
    public ListDetailPaneWidget safeArea(boolean value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        if (safe != value) {
            safe = value;
            compact = switcher();
            children(safe ? SafeAreaWidget.of(compact) : compact);
        }
        return this;
    }

    /// Validates a logical list extent.
    private static float extent(float value) {
        if (!(value >= 0 && Float.isFinite(value))) throw new IllegalArgumentException("Invalid list extent");
        return value;
    }

    /// True when list and detail share the window.
    public ReadableBooleanSignal isDualPane() { return dual; }

    /// Builds the detail switch independently of the persistent wide list.
    private Widget build(boolean narrow) {
        if (narrow) return slot.apply(list);
        var first = list.get();
        var second = slot.apply(empty);
        if (!resizable) return AdaptivePairWidget.of(0, first, second)
                .fixedFirstWidth(Math.clamp(width, min, max)).stretchCrossAxis(true);
        return SplitPaneWidget.of(SplitOrientation.HORIZONTAL, List.of(
                SplitPaneItem.of(first).minExtent(min).maxExtent(max), SplitPaneItem.of(second)))
                .controlledRatio(ratio, ratio::set);
    }

    /// Registers before nested panes attach so the innermost handler runs first.
    @Override protected void onMount() {
        @Nullable var session = environment().get(WindowHostSession.CURRENT);
        if (session != null && handleBack) unsubscribe = session.pushBackHandler(() -> {
            if (dual.peek() || !showingDetail.peek()) return false;
            back.run();
            return true;
        });
    }

    /// Detaches this registration without affecting other navigation scopes.
    @Override protected void onUnmount() {
        if (unsubscribe != null) unsubscribe.run();
        unsubscribe = null;
    }

    /// Explicit thresholds take precedence over live theme defaults.
    private BreakpointSwitchWidget<Boolean> switcher() {
        return BreakpointSwitchWidget.ofContext(Float.isNaN(threshold) || 800 < threshold, ctx ->
                ctx.isWidthBelow(Float.isNaN(threshold)
                        ? AdaptivePolicy.from(ctx.environment()).listDetailBreakpoint() : threshold), this::build);
    }
}
