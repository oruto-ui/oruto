package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.animation.Edge;
import org.glavo.oruto.core.animation.PresenceTransition;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.scroll.AnchoredDragState;
import org.glavo.oruto.core.scroll.DraggableAnchors;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.AnimatedSizeWidget;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ThemeContrast;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.DrawerSide;
import org.glavo.oruto.widgets.OverlayFocusRestorer;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Material Design 3 side sheet supporting Standard (co-planar animated pane) and Modal
/// (asymmetric `16dp` rounded overlay with `32%` scrim, focus trap, Escape/backdrop dismissal, and veto).
@NotNullByDefault
public final class M3SideSheetWidget extends Component {
    /// Presentation mode.
    @NotNullByDefault
    public enum Mode {
        /// Non-modal co-planar pane sharing layout space with primary content.
        STANDARD,
        /// Elevated modal overlay with scrim, focus trap, Escape, and backdrop dismissal.
        MODAL
    }

    /// Active presentation mode.
    private final Mode mode;
    /// Accessible and visible header title.
    private final String title;
    /// Authoritative open state signal.
    private final ReadableBooleanSignal open;
    /// Requested open state change handler.
    private final Consumer<Boolean> onOpenChange;
    /// Optional primary content placed beside a standard co-planar sheet.
    private final @Nullable Widget primaryContent;
    /// Sheet body content.
    private final Widget sheetContent;
    /// Docking edge (`START` or `END`).
    private DrawerSide side = DrawerSide.END;
    /// Requested sheet width in dp (clamped `256..400dp`).
    private float width = 320f;
    /// Optional leading back button callback.
    private @Nullable Runnable onBack;
    /// Whether the trailing close icon button is shown.
    private boolean showCloseButton = true;
    /// Optional pinned bottom footer widget.
    private @Nullable Widget footer;
    /// Optional close veto predicate.
    private @Nullable BooleanSupplier onCloseRequest;
    /// Optional explicit swipe-to-dismiss toggle (defaults to {@code true} in {@link Mode#MODAL}).
    private @Nullable Boolean swipeToDismissOverride;
    /// Focus held before the overlay opened.
    private final OverlayFocusRestorer focusRestorer = new OverlayFocusRestorer();
    /// Fallback modal stage focus target when sheet body lacks tab stops.
    private @Nullable ModalStage activeStage;

    /// Constructs a side sheet widget.
    public M3SideSheetWidget(Mode mode, String title, ReadableBooleanSignal open,
                             Consumer<Boolean> onOpenChange, @Nullable Widget primaryContent,
                             Widget sheetContent) {
        this.mode = Objects.requireNonNull(mode, "mode");
        this.title = Objects.requireNonNull(title, "title");
        this.open = Objects.requireNonNull(open, "open");
        this.onOpenChange = Objects.requireNonNull(onOpenChange, "onOpenChange");
        this.primaryContent = primaryContent;
        this.sheetContent = Objects.requireNonNull(sheetContent, "sheetContent");
        semanticName(title);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
    }

    /// Creates a modal MD3 side sheet.
    public static M3SideSheetWidget modal(String title, ReadableBooleanSignal open,
                                          Consumer<Boolean> onOpenChange, Widget content) {
        return new M3SideSheetWidget(Mode.MODAL, title, open, onOpenChange, null, content);
    }

    /// Creates a co-planar standard MD3 side sheet docked beside {@code primaryContent}.
    public static M3SideSheetWidget standard(String title, ReadableBooleanSignal open,
                                             Consumer<Boolean> onOpenChange,
                                             Widget primaryContent, Widget sheetContent) {
        return new M3SideSheetWidget(Mode.STANDARD, title, open, onOpenChange,
                Objects.requireNonNull(primaryContent, "primaryContent"), sheetContent);
    }

    /// Sets the docking edge (`START` or `END`).
    public M3SideSheetWidget side(DrawerSide value) {
        checkBeforeMount();
        if (value != DrawerSide.START && value != DrawerSide.END) {
            throw new IllegalArgumentException("Side sheet supports START or END only: " + value);
        }
        side = value;
        return this;
    }

    /// Sets the preferred width in dp, clamped to `[256dp, 400dp]`.
    public M3SideSheetWidget width(float dp) {
        checkBeforeMount();
        if (!Float.isFinite(dp)) throw new IllegalArgumentException("Invalid side sheet width: " + dp);
        width = Math.clamp(dp, 256f, 400f);
        return this;
    }

    /// Sets an optional leading back action displayed in the sheet header.
    public M3SideSheetWidget onBack(@Nullable Runnable action) {
        checkBeforeMount();
        onBack = action;
        return this;
    }

    /// Controls visibility of the trailing close button.
    public M3SideSheetWidget showCloseButton(boolean show) {
        checkBeforeMount();
        showCloseButton = show;
        return this;
    }

    /// Pins an optional footer bar at the bottom of the sheet separated by a `1dp` divider.
    public M3SideSheetWidget footer(@Nullable Widget widget) {
        checkBeforeMount();
        footer = widget;
        return this;
    }

    /// Installs an optional close veto predicate.
    public M3SideSheetWidget onCloseRequest(@Nullable BooleanSupplier allow) {
        checkMutation();
        onCloseRequest = allow;
        return this;
    }

    /// Enables or disables edge swipe-to-dismiss (defaults to {@code true} for {@link Mode#MODAL}).
    public M3SideSheetWidget swipeToDismiss(boolean enabled) {
        checkBeforeMount();
        swipeToDismissOverride = enabled;
        return this;
    }

    /// Requests opening the side sheet.
    public void open() {
        checkMutation();
        if (!isOpen()) onOpenChange.accept(true);
    }

    /// Attempts to close the side sheet while honoring {@link #onCloseRequest}.
    public boolean close() {
        checkMutation();
        if (!isOpen()) return false;
        if (onCloseRequest != null && !onCloseRequest.getAsBoolean()) return false;
        onOpenChange.accept(false);
        return true;
    }

    /// Reports whether the sheet is currently open.
    public boolean isOpen() {
        return open.peek();
    }

    /// Active presentation mode.
    public Mode mode() {
        return mode;
    }

    @Override
    public SemanticRole semanticRole() {
        return mode == Mode.MODAL ? SemanticRole.DIALOG : SemanticRole.REGION;
    }

    @Override
    public int semanticFlags(@Nullable PartId part) {
        return mode == Mode.MODAL && isOpen() ? SemanticFlag.MODAL.mask() : 0;
    }

    @Override
    public boolean isOverlay() {
        return mode == Mode.MODAL && isOpen();
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        if (mode == Mode.MODAL && isOpen()
                && Float.isFinite(limits.maxWidth()) && Float.isFinite(limits.maxHeight())) {
            limits = BoxConstraints.tightFor(limits.maxWidth(), limits.maxHeight());
        }
        return super.measure(cx, limits);
    }

    /// Releases focus backup references on unmount.
    @Override
    protected void onUnmount() {
        activeStage = null;
        focusRestorer.clear();
    }

    /// Builds either the modal overlay stack or the co-planar standard layout.
    @Override
    protected Widget build(BuildContext cx) {
        watchPaint(open::get);
        if (mode == Mode.MODAL) {
            var ui = cx.runtime();
            var focus = ui.focusManager();
            cx.scope().effect(() -> {
                if (open.get()) {
                    focusRestorer.capture(this);
                    ui.scheduleAfterCommit(() -> {
                        if (isMounted() && isOpen()) {
                            var overlayOrigin = focus.initialOverlayFocusOrigin();
                            if (!focus.focusInitial(this, overlayOrigin) && activeStage != null) {
                                focus.requestFocus(new FocusTarget(activeStage), overlayOrigin);
                            }
                        }
                    });
                } else {
                    activeStage = null;
                    focusRestorer.restoreAfterCommit(this, () -> !isOpen());
                }
            });
            return ShowWidget.when(open, this::buildModalStage);
        }
        var animatedPane = AnimatedSizeWidget.create()
                .spring(Material3Tokens.from(environment()).motion().defaultSpatial())
                .child(ShowWidget.when(open, this::buildStandardPane));
        if (primaryContent == null) return animatedPane;
        var row = FlexWidget.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.STRETCH);
        if (side == DrawerSide.START) {
            row.children(animatedPane, FlexLayoutData.grow(1f).applyTo(primaryContent));
        } else {
            row.children(FlexLayoutData.grow(1f).applyTo(primaryContent), animatedPane);
        }
        return row;
    }

    /// Reports whether this sheet docks physically on the right edge after RTL resolution.
    private boolean isRightEdge() {
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        return (side == DrawerSide.END) != rtl;
    }

    /// Builds the shared header, scrollable body, and optional pinned footer column.
    private Widget buildSheetBody() {
        var rows = new ArrayList<Widget>(4);
        var headerChildren = new ArrayList<Widget>(3);
        if (onBack != null) {
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            var back = IconButtonWidget.of(
                    rtl ? StandardIcon.CHEVRON_RIGHT : StandardIcon.CHEVRON_LEFT,
                    "Back", onBack).controlStyle(ControlStyle.QUIET).size(ControlSize.S);
            headerChildren.add(back);
        }
        var heading = TextWidget.of(title).maxLines(1);
        M3Typography.apply(heading, t -> t.titleLarge());
        heading.style(s -> s.bind(StyleKey.FOREGROUND,
                () -> Material3Tokens.from(environment()).colors().onSurfaceVariant()));
        headerChildren.add(FlexLayoutData.grow(1f).applyTo(heading));
        if (showCloseButton) {
            var closeBtn = IconButtonWidget.of(StandardIcon.CLOSE, "Close", this::close)
                    .controlStyle(ControlStyle.QUIET).size(ControlSize.S);
            headerChildren.add(closeBtn);
        }
        var headerRow = FlexWidget.create(FlexDirection.INLINE)
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(headerChildren.toArray(Widget[]::new));
        rows.add(BoxWidget.create().child(headerRow)
                .style(s -> s.paddingInline(24f).paddingBlock(16f)));
        var bodyBox = BoxWidget.create().child(sheetContent)
                .style(s -> s.paddingInline(24f).paddingBlock(8f));
        rows.add(FlexLayoutData.grow(1f).applyTo(ScrollViewWidget.of(bodyBox).fitWidth(true)));
        if (footer != null) {
            rows.add(org.glavo.oruto.widgets.DividerWidget.horizontal());
            rows.add(BoxWidget.create().child(footer)
                    .style(s -> s.paddingInline(16f).paddingBlock(16f)));
        }
        return ColumnWidget.create()
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(rows.toArray(Widget[]::new));
    }

    /// Attaches RTL-aware edge swipe-to-dismiss backed by {@link AnchoredDragState}.
    private void attachSwipeToDismiss(Widget surface, boolean rightEdge) {
        boolean swipeEnabled = swipeToDismissOverride != null ? swipeToDismissOverride : mode == Mode.MODAL;
        if (!swipeEnabled) return;
        float sign = rightEdge ? -1f : 1f;
        var dragState = new AnchoredDragState<>(Boolean.TRUE);
        dragState.updateAnchors(DraggableAnchors.<Boolean>builder()
                .at(Boolean.FALSE, 0f)
                .at(Boolean.TRUE, width)
                .build());
        dragState.confirmValueChange(next -> Boolean.TRUE.equals(next)
                || onCloseRequest == null || onCloseRequest.getAsBoolean());
        dragState.onTargetCommit(next -> {
            if (Boolean.FALSE.equals(next)) close();
        });
        surface.use(WidgetDirectives.anchoredDraggable(dragState, ScrollAxis.HORIZONTAL, sign, null, null));
        surface.style(s -> s.bind(StyleKey.TRANSLATE_X, () -> {
            float cur = dragState.offset().get();
            float shift = Float.isFinite(cur) ? Math.max(0f, width - cur) : 0f;
            return shift == 0f ? 0f : (rightEdge ? shift : -shift);
        }));
    }

    /// Builds the co-planar standard sheet pane with `0dp` elevation and inner `1dp` divider.
    private Widget buildStandardPane() {
        boolean right = isRightEdge();
        var body = buildSheetBody();
        var pane = new StandardSurface(this, body, width, right);
        attachSwipeToDismiss(pane, right);
        return pane;
    }

    /// Builds the modal overlay stage with `32%` scrim, asymmetric `16dp` corners, and spring slide transition.
    private Widget buildModalStage() {
        boolean right = isRightEdge();
        Edge slideEdge = right ? Edge.RIGHT : Edge.LEFT;
        var tokens = Material3Tokens.from(environment());
        var card = new ModalSurface(buildSheetBody(), right);
        attachSwipeToDismiss(card, right);
        var slide = PresenceTransition.slideRelative(slideEdge).withSpring(tokens.motion().defaultSpatial());
        card.transition(slide, slide);
        var stage = new ModalStage(this, card, width, right);
        var scrimFade = PresenceTransition.fade()
                .withTransition(new TweenTransition(160_000_000L, Easing.EASE_OUT));
        stage.transition(scrimFade, scrimFade);
        stage.focusable(true);
        stage.focusScope(new FocusScopeConfig(true, 0));
        stage.hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
        stage.semanticName(title);
        stage.onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                cx.preventDefault();
                cx.stopPropagation();
                close();
            }
        });
        stage.onKey(EventPhase.BUBBLING, this::handleEscape);
        stage.onKey(EventPhase.AT_TARGET, this::handleEscape);
        activeStage = stage;
        return stage;
    }

    /// Dismisses the modal sheet on unhandled Escape.
    private void handleEscape(org.glavo.oruto.core.input.RoutedEventContext<org.glavo.oruto.core.input.KeyEvent> cx) {
        if (!cx.isDefaultPrevented() && cx.event().action() == KeyAction.DOWN
                && cx.event().physicalKey() == PhysicalKey.ESCAPE) {
            cx.preventDefault();
            cx.stopPropagation();
            close();
        }
    }

    /// Co-planar standard side sheet surface painting `surface()` and a `1dp` inner `outlineVariant` rule.
    @NotNullByDefault
    private static final class StandardSurface extends ContainerWidget implements UnderlayPainter {
        /// Owning sheet.
        private final M3SideSheetWidget owner;
        /// Target sheet width in dp.
        private final float targetWidth;
        /// Whether docked on the right physical edge (divider placed on left edge).
        private final boolean rightEdge;

        StandardSurface(M3SideSheetWidget owner, Widget content, float targetWidth, boolean rightEdge) {
            this.owner = owner;
            this.targetWidth = targetWidth;
            this.rightEdge = rightEdge;
            children(content);
            hitTestPolicy(HitTestPolicy.OPAQUE);
        }

        @Override
        public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var colors = Material3Tokens.from(environment()).colors();
            canvas.fillRect(bounds, Brush.solid(colors.surface()));
            float dx = rightEdge ? bounds.x() : bounds.maxX() - 1f;
            canvas.fillRect(new Rect(dx, bounds.y(), 1f, bounds.height()), Brush.solid(colors.outlineVariant()));
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? Math.min(targetWidth, limits.maxWidth()) : targetWidth;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 600f;
            var total = limits.constrain(new Size(w, h));
            float padLeft = rightEdge ? 1f : 0f;
            float innerW = Math.max(0f, total.width() - 1f);
            cx.layout(children().getFirst(), BoxConstraints.tightFor(innerW, total.height()), false);
            cx.place(children().getFirst(), padLeft, 0f);
            return LayoutMetrics.of(total.width(), total.height());
        }
    }

    /// Elevated modal side sheet surface with asymmetric `16dp` inner-edge corners and Level 1 elevation.
    @NotNullByDefault
    private static final class ModalSurface extends ContainerWidget implements UnderlayPainter {
        /// Whether docked on the right physical edge (rounds top-left and bottom-left).
        private final boolean rightEdge;

        ModalSurface(Widget content, boolean rightEdge) {
            this.rightEdge = rightEdge;
            children(content);
            hitTestPolicy(HitTestPolicy.OPAQUE);
        }

        @Override
        public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var tokens = Material3Tokens.from(environment());
            float r = tokens.shapes().large();
            var radii = rightEdge ? new CornerRadii(r, 0f, 0f, r) : new CornerRadii(0f, r, r, 0f);
            var shape = RoundedRect.of(bounds, radii);
            Material3Elevation.drawElevation(canvas, shape, tokens.colors(), Material3Elevation.LEVEL_1, 1f);
            canvas.fillRoundedRect(shape, Brush.solid(tokens.colors().surfaceContainerLow()));
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var m = cx.layout(children().getFirst(), limits, false);
            cx.place(children().getFirst(), 0f, 0f);
            return m;
        }
    }

    /// Full-viewport modal barrier positioning the side sheet card at its physical edge.
    @NotNullByDefault
    private static final class ModalStage extends ContainerWidget implements UnderlayPainter {
        /// Owning sheet.
        private final M3SideSheetWidget owner;
        /// Target sheet width in dp.
        private final float targetWidth;
        /// Whether docked on the physical right edge.
        private final boolean rightEdge;

        ModalStage(M3SideSheetWidget owner, Widget card, float targetWidth, boolean rightEdge) {
            this.owner = owner;
            this.targetWidth = targetWidth;
            this.rightEdge = rightEdge;
            children(card);
        }

        @Override
        public boolean isTabStop(@Nullable PartId part) {
            return false;
        }

        @Override
        public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var scrim = ThemeContrast.withAlpha(Material3Tokens.from(environment()).colors().scrim(), 0.32f);
            canvas.fillRect(bounds, Brush.solid(scrim));
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : targetWidth;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 600f;
            float cw = Math.min(w * 0.9f, targetWidth);
            var card = children().getFirst();
            cx.layout(card, BoxConstraints.tightFor(cw, h), false);
            cx.place(card, rightEdge ? w - cw : 0f, 0f);
            return LayoutMetrics.of(w, h);
        }
    }
}
