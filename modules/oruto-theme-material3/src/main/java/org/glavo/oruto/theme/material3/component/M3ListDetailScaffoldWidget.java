package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.PortalScopeWidget;
import org.glavo.oruto.core.component.PortalTargetWidget;
import org.glavo.oruto.core.component.PortalWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.ListDetailPaneWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Material Design 3 Adaptive List-Detail canonical scaffold composing {@link ListDetailPaneWidget}
/// with `840dp` default breakpoint, `360dp` clamped list width (`300..412dp`), `surfaceContainer`
/// backdrop, `16dp` rounded dual panes, optional `4x48dp` pill resize handle, and `MovableContent`
/// state preservation across breakpoint switches.
@NotNullByDefault
public final class M3ListDetailScaffoldWidget extends Component {
    /// Authoritative detail-visibility signal.
    private final ReadableBooleanSignal showingDetail;
    /// Back callback invoked by compact detail navigation.
    private final Runnable onNavigateBack;
    /// Underlying neutral list-detail pane widget.
    private final ListDetailPaneWidget delegate;
    /// Logical owner keeping the list pane mounted across breakpoint flips via portal/MovableContent.
    private final ContainerWidget listPortalHost = new ContainerWidget();
    /// Portal key projecting the live list pane across single-pane and dual-pane branches.
    private final org.glavo.oruto.core.widgets.PortalKey listKey =
            org.glavo.oruto.core.widgets.PortalKey.of("M3ListDetailScaffold.list");
    /// Dual-pane breakpoint width in dp (defaults to `840dp`).
    private float breakpoint = M3AdaptivePaneChrome.DEFAULT_BREAKPOINT;
    /// Preferred list pane width in dp (defaults to `360dp`, clamped to `[300, 412]`).
    private float listWidth = M3AdaptivePaneChrome.DEFAULT_PANE_WIDTH;
    /// Minimum list pane width in dp.
    private float listMinWidth = M3AdaptivePaneChrome.MIN_PANE_WIDTH;
    /// Maximum list pane width in dp.
    private float listMaxWidth = M3AdaptivePaneChrome.MAX_PANE_WIDTH;
    /// Whether the dual-pane split offers an interactive MD3 `4x48dp` pill drag handle.
    private boolean resizable;
    /// Supplier creating the raw list widget once upon mount.
    private final Supplier<Widget> listFactory;
    /// Root backdrop/handle overlay wrapper.
    private @Nullable M3AdaptivePaneChrome.HandleOverlay handleOverlay;

    /// Constructs a controlled M3 List-Detail scaffold.
    private M3ListDetailScaffoldWidget(ReadableBooleanSignal showingDetail,
                                       Runnable onNavigateBack,
                                       Supplier<Widget> listFactory,
                                       Function<Supplier<Widget>, ListDetailPaneWidget> delegateFactory) {
        this.showingDetail = Objects.requireNonNull(showingDetail, "showingDetail");
        this.onNavigateBack = Objects.requireNonNull(onNavigateBack, "onNavigateBack");
        this.listFactory = Objects.requireNonNull(listFactory, "listFactory");
        this.delegate = delegateFactory.apply(() -> PortalTargetWidget.stack(listKey).fill(true));
        this.delegate.breakpoint(breakpoint)
                .listWidth(Math.clamp(listWidth, listMinWidth, listMaxWidth))
                .listMinWidth(listMinWidth)
                .listMaxWidth(listMaxWidth)
                .resizable(resizable);
        style(s -> s.bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Material3Tokens.from(environment()).colors().surfaceContainer())));
    }

    /// Creates a controlled M3 List-Detail scaffold.
    public static M3ListDetailScaffoldWidget controlled(ReadableBooleanSignal showingDetail,
                                                        Runnable onNavigateBack,
                                                        Supplier<Widget> listBuilder,
                                                        Supplier<Widget> detailBuilder) {
        Objects.requireNonNull(detailBuilder, "detailBuilder");
        var key = org.glavo.oruto.core.widgets.PortalKey.of("M3ListDetailScaffold.detail");
        var detailPortalHost = new ContainerWidget();
        var detailCreated = new boolean[]{false};
        var holder = new M3ListDetailScaffoldWidget[1];
        var scaffold = new M3ListDetailScaffoldWidget(showingDetail, onNavigateBack, listBuilder,
                listTarget -> ListDetailPaneWidget.controlled(
                        showingDetail,
                        onNavigateBack,
                        () -> frameList(listTarget.get(), holder[0]),
                        () -> frameDetail(PortalTargetWidget.stack(key).fill(true), holder[0])));
        holder[0] = scaffold;
        scaffold.detailPortalSetup(detailPortalHost, () -> {
            if (!detailCreated[0]) {
                detailCreated[0] = true;
                detailPortalHost.children(PortalWidget.to(key, detailBuilder.get()));
            }
        });
        return scaffold;
    }

    /// Creates a selection-driven M3 List-Detail scaffold.
    public static <T> M3ListDetailScaffoldWidget ofSelection(ReadableSignal<@Nullable T> selection,
                                                             Consumer<@Nullable T> setSelection,
                                                             Supplier<Widget> listBuilder,
                                                             Function<T, Widget> detailBuilder,
                                                             Supplier<Widget> emptyDetailBuilder) {
        Objects.requireNonNull(selection, "selection");
        Objects.requireNonNull(setSelection, "setSelection");
        Objects.requireNonNull(detailBuilder, "detailBuilder");
        Objects.requireNonNull(emptyDetailBuilder, "emptyDetailBuilder");
        var holder = new M3ListDetailScaffoldWidget[1];
        var scaffold = new M3ListDetailScaffoldWidget(
                Signal.computedBoolean(() -> selection.get() != null),
                () -> setSelection.accept(null),
                listBuilder,
                listTarget -> ListDetailPaneWidget.ofSelection(
                        selection,
                        setSelection,
                        () -> frameList(listTarget.get(), holder[0]),
                        item -> frameDetail(detailBuilder.apply(item), holder[0]),
                        () -> frameDetail(emptyDetailBuilder.get(), holder[0])));
        holder[0] = scaffold;
        return scaffold;
    }

    /// Optional extra portal host for controlled detail subtree retention.
    private @Nullable ContainerWidget detailPortalHost;
    /// Mount initializer for {@link #detailPortalHost}.
    private @Nullable Runnable detailPortalInit;

    /// Attaches an optional persistent detail portal host.
    private void detailPortalSetup(ContainerWidget host, Runnable init) {
        this.detailPortalHost = host;
        this.detailPortalInit = init;
    }

    /// Wraps the list pane with MD3 surface framing and the active gutter.
    private static Widget frameList(Widget content, @Nullable M3ListDetailScaffoldWidget owner) {
        if (owner == null) return content;
        float gap = owner.resizable ? 0f : M3AdaptivePaneChrome.FIXED_GUTTER;
        return new M3AdaptivePaneChrome.PaneFrame(content, false, owner.delegate.isDualPane(), 0f, gap);
    }

    /// Wraps the detail pane with MD3 `surfaceContainerLowest` framing and `16dp` corners in dual-pane mode.
    private static Widget frameDetail(Widget content, @Nullable M3ListDetailScaffoldWidget owner) {
        if (owner == null) return content;
        return new M3AdaptivePaneChrome.PaneFrame(content, true, owner.delegate.isDualPane(), 0f, 0f);
    }

    /// Builds the portal scope, pill drag handle overlay, and persistent portal hosts.
    @Override
    protected Widget build(BuildContext cx) {
        var overlay = new M3AdaptivePaneChrome.HandleOverlay(
                delegate,
                delegate.isDualPane(),
                resizable,
                M3AdaptivePaneChrome::resolveSplitDividerCenterX);
        handleOverlay = overlay;
        if (listPortalHost.children().isEmpty()) {
            listPortalHost.children(PortalWidget.to(listKey, listFactory.get()));
        }
        if (detailPortalInit != null) {
            detailPortalInit.run();
        }
        var container = new ContainerWidget();
        if (detailPortalHost != null) {
            container.children(overlay, listPortalHost, detailPortalHost);
        } else {
            container.children(overlay, listPortalHost);
        }
        return new PortalScopeWidget(container);
    }

    /// Overrides the dual-pane breakpoint width in dp (default `840dp`).
    public M3ListDetailScaffoldWidget breakpoint(float value) {
        checkBeforeMount();
        breakpoint = value;
        delegate.breakpoint(value);
        return this;
    }

    /// Sets the preferred list pane width in dp (clamped to `[listMinWidth, listMaxWidth]`).
    public M3ListDetailScaffoldWidget listWidth(float value) {
        checkBeforeMount();
        listWidth = Math.clamp(value, listMinWidth, listMaxWidth);
        delegate.listWidth(listWidth);
        return this;
    }

    /// Sets the minimum list pane width in dp (default `300dp`).
    public M3ListDetailScaffoldWidget listMinWidth(float value) {
        checkBeforeMount();
        listMinWidth = value;
        listWidth = Math.clamp(listWidth, listMinWidth, listMaxWidth);
        delegate.listMinWidth(value);
        delegate.listWidth(listWidth);
        return this;
    }

    /// Sets the maximum list pane width in dp (default `412dp`).
    public M3ListDetailScaffoldWidget listMaxWidth(float value) {
        checkBeforeMount();
        listMaxWidth = value;
        listWidth = Math.clamp(listWidth, listMinWidth, listMaxWidth);
        delegate.listMaxWidth(value);
        delegate.listWidth(listWidth);
        return this;
    }

    /// Sets the initial resizable split ratio.
    public M3ListDetailScaffoldWidget listRatio(float value) {
        checkBeforeMount();
        delegate.listRatio(value);
        return this;
    }

    /// Enables or disables the resizable `16dp` gutter with MD3 `4x48dp` pill drag handle.
    public M3ListDetailScaffoldWidget resizable(boolean enabled) {
        checkBeforeMount();
        resizable = enabled;
        delegate.resizable(enabled);
        return this;
    }

    /// Sets the wide-mode empty detail placeholder builder.
    public M3ListDetailScaffoldWidget emptyDetail(Supplier<Widget> builder) {
        checkBeforeMount();
        delegate.emptyDetail(() -> frameDetail(builder.get(), this));
        return this;
    }

    /// Enables or disables system Back handling in compact detail view.
    public M3ListDetailScaffoldWidget handleSystemBack(boolean enabled) {
        checkBeforeMount();
        delegate.handleSystemBack(enabled);
        return this;
    }

    /// Enables or disables safe-area inset handling around the entire scaffold.
    public M3ListDetailScaffoldWidget safeArea(boolean enabled) {
        checkBeforeMount();
        delegate.safeArea(enabled);
        return this;
    }

    /// Returns whether list and detail panes currently appear side by side.
    public ReadableBooleanSignal isDualPane() {
        return delegate.isDualPane();
    }

    /// Returns the underlying {@link ListDetailPaneWidget}.
    public ListDetailPaneWidget listDetailPane() {
        return delegate;
    }

    /// Returns the last painted `4x48dp` pill handle bounds in local coordinates (empty when hidden/fixed).
    Rect dragHandleBounds() {
        return handleOverlay == null ? Rect.EMPTY : handleOverlay.handleRect();
    }

    @Override
    public boolean paintsDecoration() {
        return true;
    }
}
