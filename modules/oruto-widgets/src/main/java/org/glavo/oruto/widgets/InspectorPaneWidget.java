package org.glavo.oruto.widgets;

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
import org.glavo.oruto.theme.AdaptivePolicy;

/// A supporting pane that docks beside the primary content or opens over it.
/// Builders supply fresh widgets when the structure changes. Keep shared state outside the builders.
@NotNullByDefault
public final class InspectorPaneWidget extends ContainerWidget {
    /// Only fixed panels and compact side drawers need the resolved width.
    @NotNullByDefault
    private record Layout(boolean docked, float width) {}

    /// Authoritative visibility.
    private final ReadableBooleanSignal open;
    /// Open and dismiss requests.
    private final Consumer<Boolean> change;
    /// Creates primary content in either presentation.
    private final Supplier<Widget> primary;
    /// Creates the visible supporting pane.
    private final Supplier<Widget> inspector;
    /// Local presentation and size.
    private BreakpointSwitchWidget<Layout> layouts;
    /// Logical docking edge.
    private DrawerSide side = DrawerSide.END;
    /// Presentation below the threshold.
    private InspectorCompactPresentation presentation = InspectorCompactPresentation.DRAWER;
    /// A zero extent inherits the active theme or sheet default.
    private float breakpoint, width, sheetHeight;
    /// Limits for the docked inspector.
    private float min, max = Float.POSITIVE_INFINITY;
    /// Fraction of available width reserved for the inspector across collapses.
    private final Signal<Float> ratio = Signal.of(.28f);
    /// Whether the docked split has an interactive divider.
    private boolean resizable = true;
    /// Whether to participate in nested Back navigation.
    private boolean handleBack = true;
    /// Whether to inset the primary layout.
    private boolean safe;
    /// Compact panel heading.
    private String title = "";
    /// Live Back registration.
    private @Nullable Runnable unsubscribe;
    /// Docking depends on space, independently of visibility.
    private final ReadableBooleanSignal docked = new ReadableBooleanSignal() {
        /// Tracks presentation changes.
        @Override public boolean get() { return layouts.activeKey().get().docked(); }
        /// Returns the current presentation without subscribing.
        @Override public boolean peek() { return layouts.activeKey().peek().docked(); }
    };

    /// Connects the supplied visibility and builders.
    private InspectorPaneWidget(ReadableBooleanSignal open, Consumer<Boolean> change,
                          Supplier<Widget> primary, Supplier<Widget> inspector) {
        this.open = Objects.requireNonNull(open);
        this.change = Objects.requireNonNull(change);
        this.primary = Objects.requireNonNull(primary);
        this.inspector = Objects.requireNonNull(inspector);
        layouts = switcher();
        children(layouts);
    }

    /// Binds presentation to application state. The callback must apply accepted changes.
    public static InspectorPaneWidget controlled(ReadableBooleanSignal open, Consumer<Boolean> onOpenChanged,
                                            Supplier<Widget> primaryBuilder, Supplier<Widget> inspectorBuilder) {
        return new InspectorPaneWidget(open, onOpenChanged, primaryBuilder, inspectorBuilder);
    }

    /// Starts with a closed, internally controlled inspector.
    public static InspectorPaneWidget of(Supplier<Widget> primaryBuilder, Supplier<Widget> inspectorBuilder) {
        var open = Signal.ofBoolean(false);
        return controlled(open, open::set, primaryBuilder, inspectorBuilder);
    }

    /// Chooses the logical edge for docking and compact side drawers.
    public InspectorPaneWidget side(DrawerSide value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        if (value != DrawerSide.START && value != DrawerSide.END)
            throw new IllegalArgumentException("Expected START or END");
        side = value;
        return this;
    }

    /// Overrides the inclusive docking threshold.
    public InspectorPaneWidget breakpoint(float value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        breakpoint = positive(value);
        return this;
    }

    /// Overrides the fixed panel and compact drawer width.
    public InspectorPaneWidget inspectorWidth(float value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        width = positive(value);
        return this;
    }

    /// Sets the minimum docked inspector width.
    public InspectorPaneWidget inspectorMinWidth(float value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        if (!(value >= 0 && Float.isFinite(value) && value <= max)) throw new IllegalArgumentException("Invalid minimum");
        min = value;
        return this;
    }

    /// Sets the maximum docked inspector width.
    public InspectorPaneWidget inspectorMaxWidth(float value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        if (positive(value) < min) throw new IllegalArgumentException("Invalid maximum");
        max = value;
        return this;
    }

    /// Sets the initial inspector fraction of the resizable split.
    public InspectorPaneWidget inspectorRatio(float value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        if (!(value > 0 && value < 1)) throw new IllegalArgumentException("Invalid inspector ratio");
        ratio.set(value);
        return this;
    }

    /// Selects an adjustable split or a fixed-width panel.
    public InspectorPaneWidget resizable(boolean value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        resizable = value;
        return this;
    }

    /// Chooses a compact side drawer or bottom sheet.
    public InspectorPaneWidget compactPresentation(InspectorCompactPresentation value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        presentation = Objects.requireNonNull(value);
        return this;
    }

    /// Overrides the compact bottom sheet height.
    public InspectorPaneWidget compactSheetHeight(float value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        sheetHeight = positive(value);
        return this;
    }

    /// Sets the compact panel title.
    public InspectorPaneWidget title(String value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        title = Objects.requireNonNull(value);
        return this;
    }

    /// Enables Back dismissal of the compact inspector only.
    public InspectorPaneWidget handleSystemBack(boolean value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        handleBack = value;
        return this;
    }

    /// Consumes system insets around the layout.
    public InspectorPaneWidget safeArea(boolean value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        if (safe != value) {
            safe = value;
            layouts = switcher();
            children(safe ? SafeAreaWidget.of(layouts) : layouts);
        }
        return this;
    }

    /// Validates an explicit extent.
    private static float positive(float value) {
        if (!(value > 0 && Float.isFinite(value))) throw new IllegalArgumentException("Invalid inspector extent");
        return value;
    }

    /// Whether the inspector can dock at the current width.
    public ReadableBooleanSignal isDocked() { return docked; }

    /// Whether the inspector is requested in either presentation.
    public ReadableBooleanSignal isOpen() { return open; }

    /// Requests presentation.
    public void open() { if (!open.peek()) change.accept(true); }

    /// Requests dismissal.
    public void close() { if (open.peek()) change.accept(false); }

    /// Requests the opposite visibility.
    public void toggle() { change.accept(!open.peek()); }

    /// Follows effective theme defaults without resetting a resizable split on palette changes.
    private BreakpointSwitchWidget<Layout> switcher() {
        return BreakpointSwitchWidget.ofContext(new Layout(false, 0), ctx -> {
            var policy = AdaptivePolicy.from(ctx.environment());
            boolean wide = ctx.isWidthAtLeast(breakpoint > 0 ? breakpoint : policy.inspectorBreakpoint());
            boolean fixed = wide ? !resizable : presentation == InspectorCompactPresentation.DRAWER;
            float extent = fixed ? (width > 0 ? width : policy.inspectorWidth()) : 0;
            return new Layout(wide, extent);
        }, this::build);
    }

    /// Compact presentations retain primary content during open and close.
    private Widget build(Layout layout) {
        if (layout.docked()) {
            return SwitchWidget.of(Signal.computed(open::get), visible ->
                    visible ? split(layout.width()) : primary.get());
        }
        boolean bottom = presentation == InspectorCompactPresentation.BOTTOM_SHEET;
        var drawer = DrawerWidget.controlled(title, open, change, inspector)
                .side(bottom ? DrawerSide.BOTTOM : side).useBackStack();
        if (!bottom || sheetHeight > 0) drawer.extent(bottom ? sheetHeight : layout.width());
        return new ContainerWidget().children(primary.get(), drawer);
    }

    /// Both layout engines place the first pane at logical start, including in RTL.
    private Widget split(float extent) {
        boolean start = side == DrawerSide.START;
        var main = primary.get();
        var panel = inspector.get();
        if (!resizable) {
            var pair = AdaptivePairWidget.of(0, start ? panel : main, start ? main : panel).stretchCrossAxis(true);
            float size = Math.clamp(extent, min, max);
            return start ? pair.fixedFirstWidth(size) : pair.fixedSecondWidth(size);
        }
        var content = SplitPaneItem.of(main);
        var properties = SplitPaneItem.of(panel).minExtent(min).maxExtent(max);
        var split = SplitPaneWidget.of(SplitOrientation.HORIZONTAL,
                start ? List.of(properties, content) : List.of(content, properties));
        return start ? split.controlledRatio(ratio, ratio::set)
                : split.controlledRatio(Signal.computed(() -> 1 - ratio.get()), value -> ratio.set(1 - value));
    }

    /// A docked inspector never intercepts Back.
    @Override protected void onMount() {
        @Nullable var session = environment().get(WindowHostSession.CURRENT);
        if (session != null && handleBack) unsubscribe = session.pushBackHandler(() -> {
            if (docked.peek() || !open.peek()) return false;
            close();
            return true;
        });
    }

    /// Releases the registration when any containing branch retires.
    @Override protected void onUnmount() {
        if (unsubscribe != null) unsubscribe.run();
        unsubscribe = null;
    }
}
