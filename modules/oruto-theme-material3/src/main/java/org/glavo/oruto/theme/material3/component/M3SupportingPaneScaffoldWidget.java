package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.PortalScopeWidget;
import org.glavo.oruto.core.component.PortalTargetWidget;
import org.glavo.oruto.core.component.PortalWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BreakpointSwitchWidget;
import org.glavo.oruto.core.widgets.PortalKey;
import org.glavo.oruto.core.widgets.SafeAreaWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.DrawerSide;
import org.glavo.oruto.widgets.InspectorCompactPresentation;
import org.glavo.oruto.widgets.InspectorPaneWidget;
import org.glavo.oruto.widgets.PresentationDetent;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Material Design 3 Adaptive Supporting Pane canonical scaffold composing {@link InspectorPaneWidget}
/// for docked Expanded (`>= 840dp`) split layout and adapting Compact/Medium windows to
/// {@link M3SideSheetWidget} or {@link M3BottomSheetWidget} with state retention across resize.
@NotNullByDefault
public final class M3SupportingPaneScaffoldWidget extends ContainerWidget {
    /// Authoritative supporting pane visibility signal.
    private final ReadableBooleanSignal open;
    /// Callback receiving open/close requests.
    private final Consumer<Boolean> onOpenChange;
    /// Main pane content supplier.
    private final Supplier<Widget> mainFactory;
    /// Supporting pane content supplier.
    private final Supplier<Widget> supportingFactory;
    /// Portal key projecting the live main pane across docked and compact branches.
    private final PortalKey mainKey = PortalKey.of("M3SupportingPaneScaffold.main");
    /// Portal key projecting the live supporting pane across docked and compact branches.
    private final PortalKey supportingKey = PortalKey.of("M3SupportingPaneScaffold.supporting");
    /// Logical owner keeping main content alive via portal/MovableContent.
    private final ContainerWidget mainPortalHost = new ContainerWidget();
    /// Logical owner keeping supporting content alive via portal/MovableContent.
    private final ContainerWidget supportingPortalHost = new ContainerWidget();
    /// Docking breakpoint width in dp (defaults to `840dp`).
    private float breakpoint = M3AdaptivePaneChrome.DEFAULT_BREAKPOINT;
    /// Preferred supporting pane width in dp (defaults to `360dp`, clamped `300..412dp`).
    private float supportingWidth = M3AdaptivePaneChrome.DEFAULT_PANE_WIDTH;
    /// Minimum supporting pane width in dp.
    private float supportingMinWidth = M3AdaptivePaneChrome.MIN_PANE_WIDTH;
    /// Maximum supporting pane width in dp.
    private float supportingMaxWidth = M3AdaptivePaneChrome.MAX_PANE_WIDTH;
    /// Initial split ratio when resizable.
    private float supportingRatio = 0.30f;
    /// Whether the docked split displays the MD3 `4x48dp` pill drag handle.
    private boolean resizable;
    /// Compact presentation strategy (`DRAWER` -> `M3SideSheet`, `BOTTOM_SHEET` -> `M3BottomSheet`).
    private InspectorCompactPresentation compactPresentation = InspectorCompactPresentation.DRAWER;
    /// Title shown in compact side sheet header.
    private String title = "Details";
    /// Logical side for the supporting pane (`END` by default).
    private DrawerSide side = DrawerSide.END;
    /// Whether system Back dismisses the compact sheet.
    private boolean handleSystemBack = true;
    /// Whether safe-area insets surround the scaffold.
    private boolean safeArea;
    /// Structural switcher selecting docked `InspectorPaneWidget` vs compact MD3 sheet modal.
    private BreakpointSwitchWidget<Boolean> modeSwitch;
    /// Docked state projection.
    private final ReadableBooleanSignal docked = new ReadableBooleanSignal() {
        @Override public boolean get() { return modeSwitch.activeKey().get(); }
        @Override public boolean peek() { return modeSwitch.activeKey().peek(); }
    };
    /// Handle overlay wrapper active in docked mode.
    private @Nullable M3AdaptivePaneChrome.HandleOverlay handleOverlay;
    /// Underlying docked {@link InspectorPaneWidget}.
    private @Nullable InspectorPaneWidget dockedInspector;

    /// Constructs a controlled M3 Supporting Pane scaffold.
    private M3SupportingPaneScaffoldWidget(ReadableBooleanSignal open,
                                           Consumer<Boolean> onOpenChange,
                                           Supplier<Widget> mainFactory,
                                           Supplier<Widget> supportingFactory) {
        this.open = Objects.requireNonNull(open, "open");
        this.onOpenChange = Objects.requireNonNull(onOpenChange, "onOpenChange");
        this.mainFactory = Objects.requireNonNull(mainFactory, "mainFactory");
        this.supportingFactory = Objects.requireNonNull(supportingFactory, "supportingFactory");
        this.modeSwitch = createSwitch();
        style(s -> s.bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Material3Tokens.from(environment()).colors().surfaceContainer())));
        rebuildHost();
    }

    /// Creates a controlled M3 Supporting Pane scaffold.
    public static M3SupportingPaneScaffoldWidget controlled(ReadableBooleanSignal open,
                                                            Consumer<Boolean> onOpenChange,
                                                            Supplier<Widget> mainBuilder,
                                                            Supplier<Widget> supportingBuilder) {
        return new M3SupportingPaneScaffoldWidget(open, onOpenChange, mainBuilder, supportingBuilder);
    }

    /// Creates an uncontrolled M3 Supporting Pane scaffold initially closed.
    public static M3SupportingPaneScaffoldWidget of(Supplier<Widget> mainBuilder,
                                                    Supplier<Widget> supportingBuilder) {
        BooleanSignal state = Signal.ofBoolean(false);
        return controlled(state, state::set, mainBuilder, supportingBuilder);
    }

    /// Creates the breakpoint switch comparing viewport width against {@link #breakpoint}.
    private BreakpointSwitchWidget<Boolean> createSwitch() {
        return BreakpointSwitchWidget.ofContext(true, ctx -> ctx.isWidthAtLeast(breakpoint), this::buildBranch);
    }

    /// Rebuilds the root portal scope around {@link #modeSwitch}.
    private void rebuildHost() {
        Widget inner = safeArea ? SafeAreaWidget.of(modeSwitch) : modeSwitch;
        var root = new ContainerWidget();
        root.children(inner, mainPortalHost, supportingPortalHost);
        children(new PortalScopeWidget(root));
    }

    /// Builds either the docked `InspectorPaneWidget` branch or compact `M3SideSheet`/`M3BottomSheet` branch.
    private Widget buildBranch(boolean isDocked) {
        if (isDocked) {
            float clampedW = Math.clamp(supportingWidth, supportingMinWidth, supportingMaxWidth);
            float mainStartGap = (side == DrawerSide.START && !resizable) ? M3AdaptivePaneChrome.FIXED_GUTTER : 0f;
            float mainEndGap = (side == DrawerSide.END && !resizable) ? M3AdaptivePaneChrome.FIXED_GUTTER : 0f;
            var inspector = InspectorPaneWidget.controlled(open, onOpenChange,
                    () -> new M3AdaptivePaneChrome.PaneFrame(
                            PortalTargetWidget.stack(mainKey).fill(true), false,
                            Signal.computedBoolean(() -> docked.get() && open.get()),
                            mainStartGap, mainEndGap),
                    () -> new M3AdaptivePaneChrome.PaneFrame(
                            PortalTargetWidget.stack(supportingKey).fill(true), true,
                            docked, 0f, 0f))
                    .side(side)
                    .breakpoint(breakpoint)
                    .inspectorWidth(clampedW)
                    .inspectorMinWidth(supportingMinWidth)
                    .inspectorMaxWidth(supportingMaxWidth)
                    .inspectorRatio(supportingRatio)
                    .resizable(resizable)
                    .handleSystemBack(false);
            dockedInspector = inspector;
            var overlay = new M3AdaptivePaneChrome.HandleOverlay(
                    inspector,
                    Signal.computedBoolean(() -> docked.get() && open.get()),
                    resizable,
                    M3AdaptivePaneChrome::resolveSplitDividerCenterX);
            handleOverlay = overlay;
            return overlay;
        }
        handleOverlay = null;
        dockedInspector = null;
        var main = new M3AdaptivePaneChrome.PaneFrame(
                PortalTargetWidget.stack(mainKey).fill(true), false, Signal.ofBoolean(false), 0f, 0f);
        var supporting = PortalTargetWidget.stack(supportingKey).fill(true);
        if (compactPresentation == InspectorCompactPresentation.BOTTOM_SHEET) {
            var detent = Signal.computed(() -> open.get() ? PresentationDetent.MEDIUM : null);
            var sheet = M3BottomSheetWidget.modal(supporting, detent, next -> onOpenChange.accept(next != null));
            return new ContainerWidget().children(main, sheet);
        }
        var sideSheet = M3SideSheetWidget.modal(title, open, onOpenChange, supporting)
                .side(side)
                .width(Math.clamp(supportingWidth, 256f, 400f));
        return new ContainerWidget().children(main, sideSheet);
    }

    /// Overrides the docking breakpoint width in dp (default `840dp`).
    public M3SupportingPaneScaffoldWidget breakpoint(float value) {
        checkBeforeMount();
        breakpoint = value;
        modeSwitch = createSwitch();
        rebuildHost();
        return this;
    }

    /// Sets the preferred supporting pane width in dp (default `360dp`, clamped `300..412dp`).
    public M3SupportingPaneScaffoldWidget supportingWidth(float value) {
        checkBeforeMount();
        supportingWidth = Math.clamp(value, supportingMinWidth, supportingMaxWidth);
        return this;
    }

    /// Sets the minimum supporting pane width in dp (default `300dp`).
    public M3SupportingPaneScaffoldWidget supportingMinWidth(float value) {
        checkBeforeMount();
        supportingMinWidth = value;
        supportingWidth = Math.clamp(supportingWidth, supportingMinWidth, supportingMaxWidth);
        return this;
    }

    /// Sets the maximum supporting pane width in dp (default `412dp`).
    public M3SupportingPaneScaffoldWidget supportingMaxWidth(float value) {
        checkBeforeMount();
        supportingMaxWidth = value;
        supportingWidth = Math.clamp(supportingWidth, supportingMinWidth, supportingMaxWidth);
        return this;
    }

    /// Sets the initial split ratio when resizable.
    public M3SupportingPaneScaffoldWidget supportingRatio(float value) {
        checkBeforeMount();
        supportingRatio = value;
        return this;
    }

    /// Toggles the resizable `16dp` gutter with MD3 `4x48dp` pill drag handle in docked mode.
    public M3SupportingPaneScaffoldWidget resizable(boolean enabled) {
        checkBeforeMount();
        resizable = enabled;
        return this;
    }

    /// Chooses whether compact/medium windows adapt to `M3SideSheet` (`DRAWER`) or `M3BottomSheet` (`BOTTOM_SHEET`).
    public M3SupportingPaneScaffoldWidget compactPresentation(InspectorCompactPresentation presentation) {
        checkBeforeMount();
        compactPresentation = Objects.requireNonNull(presentation, "presentation");
        return this;
    }

    /// Sets the logical docking edge (`START` or `END`).
    public M3SupportingPaneScaffoldWidget side(DrawerSide value) {
        checkBeforeMount();
        if (value != DrawerSide.START && value != DrawerSide.END) {
            throw new IllegalArgumentException("Expected START or END");
        }
        side = value;
        return this;
    }

    /// Sets the compact side sheet title.
    public M3SupportingPaneScaffoldWidget title(String value) {
        checkBeforeMount();
        title = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Toggles system Back dismissal for compact sheet presentations.
    public M3SupportingPaneScaffoldWidget handleSystemBack(boolean enabled) {
        checkBeforeMount();
        handleSystemBack = enabled;
        return this;
    }

    /// Toggles safe-area inset consumption around the entire scaffold.
    public M3SupportingPaneScaffoldWidget safeArea(boolean enabled) {
        checkBeforeMount();
        if (safeArea != enabled) {
            safeArea = enabled;
            rebuildHost();
        }
        return this;
    }

    /// Returns whether the supporting pane is currently docked beside the main pane.
    public ReadableBooleanSignal isDocked() {
        return docked;
    }

    /// Returns whether the supporting pane is currently open in either docked or compact mode.
    public ReadableBooleanSignal isOpen() {
        return open;
    }

    /// Returns the docked {@link InspectorPaneWidget}, or {@code null} when in compact sheet mode.
    public @Nullable InspectorPaneWidget inspectorPane() {
        return dockedInspector;
    }

    /// Returns the last painted `4x48dp` pill drag handle bounds in local coordinates (empty when hidden/fixed).
    Rect dragHandleBounds() {
        return handleOverlay == null ? Rect.EMPTY : handleOverlay.handleRect();
    }

    /// Back registration for compact modal sheets.
    private @Nullable Runnable unsubscribeBack;

    @Override
    protected void onMount() {
        super.onMount();
        if (mainPortalHost.children().isEmpty()) {
            mainPortalHost.children(PortalWidget.to(mainKey, mainFactory.get()));
        }
        if (supportingPortalHost.children().isEmpty()) {
            supportingPortalHost.children(PortalWidget.to(supportingKey, supportingFactory.get()));
        }
        @Nullable var session = environment().get(org.glavo.oruto.core.host.WindowHostSession.CURRENT);
        if (session != null && handleSystemBack) {
            unsubscribeBack = session.pushBackHandler(() -> {
                if (docked.peek() || !open.peek()) return false;
                onOpenChange.accept(false);
                return true;
            });
        }
    }

    @Override
    protected void onUnmount() {
        if (unsubscribeBack != null) {
            unsubscribeBack.run();
            unsubscribeBack = null;
        }
    }
}
