package org.glavo.oruto.widgets;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.animation.Edge;
import org.glavo.oruto.core.animation.PresenceTransition;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountGuard;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.Theme;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.text.TextDirection;
import java.util.function.Supplier;

/// Focus-trapping surface intended as the last child of a viewport stack.
@NotNullByDefault
public final class ModalWidget extends Component {
    /// Content created once per presentation.
    private final Supplier<Widget> content;
    /// Authoritative visibility.
    private final ReadableBooleanSignal visible;
    /// Visibility change requests.
    private final Consumer<Boolean> change;
    /// Accessible name.
    private String title = "";
    /// Presentation and dismissal options.
    private boolean framed = true, backdrop = true, escape = true, blocking = true;
    /// Card limits.
    private float width = Float.POSITIVE_INFINITY, height = Float.POSITIVE_INFINITY;
    /// Fractional top anchor for launchers, or negative for centering.
    private float topAnchor = -1;

    /// Keeps a search box stationary while its result count changes.
    ModalWidget topAnchor(float fraction) { topAnchor = fraction; return this; }

    /// Optional edge attachment for drawers.
    private @Nullable DrawerSide edge;
    /// Requested drawer size.
    private float extent;
    /// Optional scrim override.
    private @Nullable Color scrim;
    /// Close veto.
    private BooleanSupplier allowClose = () -> true;
    /// Keyboard fallback for content without tab stops.
    private @Nullable Stage active;
    /// Previously focused control.
    private @Nullable FocusTarget previous;
    /// Prior mount generation.
    private @Nullable MountGuard guard;
    /// Prior focus indication.
    private boolean previousVisible;
    /// Prior focus modality.
    private FocusOrigin previousOrigin = FocusOrigin.PROGRAMMATIC;

    /// Associates one visibility source with its request handler.
    private ModalWidget(ReadableBooleanSignal visible, Consumer<Boolean> change, Supplier<Widget> content) {
        this.visible = visible;
        this.change = change;
        this.content = content;
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        focusedValue(org.glavo.oruto.core.focus.FocusedValues.GAMEPAD_HINTS, java.util.List.of(
                org.glavo.oruto.core.focus.GamepadHint.of(
                        org.glavo.oruto.spi.controller.UINavigationAction.CANCEL, "Close")));
    }

    /// Presents an existing widget.
    public static ModalWidget of(Widget content) { return of(() -> content); }
    /// Lazily creates the content.
    public static ModalWidget of(Supplier<Widget> content) {
        var open = Signal.ofBoolean(false);
        return controlled(open, open::set, content);
    }
    /// Delegates visibility to the caller.
    public static ModalWidget controlled(ReadableBooleanSignal visible, Consumer<Boolean> change, Supplier<Widget> content) {
        return new ModalWidget(visible, change, content);
    }
    /// Sets the accessible title.
    public ModalWidget title(String value) { title = value; semanticName(value); return this; }
    /// Enables the themed frame and padding.
    public ModalWidget framed(boolean value) { checkBeforeMount(); framed = value; return this; }
    /// Limits card width.
    public ModalWidget maxWidth(float value) { checkBeforeMount(); width = Math.max(0, value); return this; }
    /// Limits card height.
    public ModalWidget maxHeight(float value) { checkBeforeMount(); height = Math.max(0, value); return this; }
    /// Enables dismissal on a scrim press.
    public ModalWidget dismissOnBackdropClick(boolean value) { checkMutation(); backdrop = value; return this; }
    /// Enables dismissal on unhandled Escape.
    public ModalWidget dismissOnEscape(boolean value) { checkMutation(); escape = value; return this; }
    /// Overrides the inherited scrim.
    public ModalWidget scrimColor(@Nullable Color value) { checkBeforeMount(); scrim = value; return this; }
    /// Supplies a close guard.
    public ModalWidget onCloseRequest(BooleanSupplier value) { checkMutation(); allowClose = value; return this; }
    /// Shares presentation and focus management with edge sheets.
    void dock(DrawerSide side, float size, boolean modal) {
        edge = side;
        extent = size;
        blocking = modal;
        framed = false;
    }
    /// Leaves focus on the outside target for nonblocking drawers.
    @Override public void onOutsidePress() {
        if (!blocking && backdrop) close();
    }

    /// Requests presentation.
    public void open() {
        checkMutation();
        if (!isDisabled() && !isOpen()) change.accept(true);
    }

    /// Requests dismissal unless vetoed.
    public boolean close() {
        checkMutation();
        if (!isOpen() || !allowClose.getAsBoolean()) return false;
        change.accept(false);
        return true;
    }

    /// Current authoritative visibility.
    public boolean isOpen() {
        return visible.peek();
    }

    /// Promotes an open surface above siblings.
    @Override
    public boolean isOverlay() {
        return isOpen();
    }

    /// Uses the viewport when presented.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        if (isOpen() && Float.isFinite(limits.maxWidth()) && Float.isFinite(limits.maxHeight())) {
            limits = BoxConstraints.tightFor(limits.maxWidth(), limits.maxHeight());
        }
        return super.measure(cx, limits);
    }

    /// Restores only a still-mounted prior focus target.
    @Override
    protected Widget build(BuildContext cx) {
        var ui = cx.runtime();
        var focus = ui.focusManager();
        watchPaint(visible::get);
        cx.scope().effect(() -> {
            if (visible.get()) {
                if (!blocking) return;
                previous = focus.currentFocus();
                guard = previous == null ? null : previous.widget().mountGuard();
                previousVisible = focus.isFocusVisible();
                previousOrigin = java.util.Objects.requireNonNullElse(focus.currentFocusOrigin(), FocusOrigin.PROGRAMMATIC);
                ui.scheduleAfterCommit(() -> {
                    if (isMounted() && isOpen()) {
                        var overlayOrigin = focus.initialOverlayFocusOrigin();
                        if (!focus.focusInitial(this, overlayOrigin) && active != null) {
                            focus.requestFocus(new FocusTarget(active), overlayOrigin);
                        }
                    }
                });
            } else {
                active = null;
                if (previous == null) return;
                FocusTarget target = previous;
                @Nullable MountGuard mount = guard;
                boolean showRing = previousVisible;
                var cause = previousOrigin;
                previous = null;
                guard = null;
                previousVisible = false;
                ui.scheduleAfterCommit(() -> {
                    if (!isOpen() && mount != null && mount.isAlive()) focus.requestFocus(target, cause, showRing);
                });
            }
        });
        return ShowWidget.when(visible, this::panel);
    }

    /// Releases the fallback target if the host goes away while open.
    @Override protected void onUnmount() {
        active = null;
        previous = null;
        guard = null;
    }

    /// Keeps the content hit area separate from the backdrop.
    private Widget panel() {
        var card = BoxWidget.create().child(new ContentSlotWidget(content.get()));
        card.hitTestPolicy(HitTestPolicy.OPAQUE);
        if (framed) card.style(s -> s.paddingInline(20).paddingBlock(20).borderWidth(1)
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(Theme.from(environment()).metrics().radiusLg()))
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surfaceElevated()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(environment()).palette().borderSubtle())
                .bind(StyleKey.SHADOW, () -> Theme.from(environment()).metrics().elevationLg()));
        if (edge != null) {
            boolean reverseStart = environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL
                    || environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            Edge slideEdge = switch (edge) {
                case START -> reverseStart ? Edge.RIGHT : Edge.LEFT;
                case END -> reverseStart ? Edge.LEFT : Edge.RIGHT;
                case TOP -> Edge.TOP;
                case BOTTOM -> Edge.BOTTOM;
            };
            var slide = PresenceTransition.slideRelative(slideEdge).withSpring(SpringSpec.SNAPPY);
            card.transition(slide, slide);
        }
        var stage = new Stage();
        stage.children(card);
        stage.semanticName(title);
        if (blocking) {
            if (edge != null) {
                var scrimFade = PresenceTransition.fade()
                        .withTransition(new TweenTransition(160_000_000L, Easing.EASE_OUT));
                stage.transition(scrimFade, scrimFade);
            }
            active = stage;
            stage.focusable(true);
            stage.focusScope(new FocusScopeConfig(true, 0));
            stage.hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
            stage.style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(scrim == null
                    ? Theme.from(environment()).palette().overlayScrim() : scrim)));
            stage.onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                    cx.preventDefault();
                    cx.stopPropagation();
                    if (backdrop) close();
                }
            });
        } else stage.hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        stage.onKey(EventPhase.BUBBLING, this::escapeKey);
        stage.onKey(EventPhase.AT_TARGET, this::escapeKey);
        return stage;
    }

    /// Leaves Escape to a nested control when it has already handled the key.
    private void escapeKey(org.glavo.oruto.core.input.RoutedEventContext<org.glavo.oruto.core.input.KeyEvent> cx) {
        if (escape && !cx.isDefaultPrevented() && cx.event().action() == KeyAction.DOWN
                && cx.event().physicalKey() == PhysicalKey.ESCAPE) {
            cx.preventDefault();
            cx.stopPropagation();
            close();
        }
    }

    /// Positions the hit-tested panel independently of the full-size scrim.
    @NotNullByDefault
    private final class Stage extends ContainerWidget {
        /// The backdrop is only a programmatic fallback.
        @Override public boolean isTabStop(@Nullable org.glavo.oruto.core.control.PartId part) { return false; }

        /// Centers dialogs or aligns a sheet to its physical edge.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float rawW = limits.maxWidth(), rawH = limits.maxHeight();
            boolean finiteW = Float.isFinite(rawW), finiteH = Float.isFinite(rawH);
            float w = finiteW ? rawW : limits.minWidth();
            float h = finiteH ? rawH : limits.minHeight();
            var child = children().getFirst();
            float x, y;
            if (edge == null) {
                float maxChildW = finiteW ? Math.min(width, Math.max(0, w - 32)) : width;
                float maxChildH = finiteH ? Math.min(height, Math.max(0, h - 32)) : height;
                var size = cx.layout(child, new BoxConstraints(0, maxChildW, 0, maxChildH), false);
                if (!finiteW) w = Math.max(w, size.width());
                if (!finiteH) h = Math.max(h, size.height());
                x = (w - size.width()) / 2;
                y = topAnchor < 0 ? (h - size.height()) / 2
                        : Math.max(0, Math.min(Math.max(16, topAnchor * h), Math.max(0, h - size.height() - 16)));
            } else {
                boolean side = edge == DrawerSide.START || edge == DrawerSide.END;
                boolean reverseStart = environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL
                        || environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                boolean right = (edge == DrawerSide.END) != reverseStart;
                float cw = side ? (finiteW ? Math.min(w * .9f, extent) : extent) : w;
                float ch = side ? h : (finiteH ? Math.min(h * .9f, extent) : extent);
                if (!finiteW && side) w = Math.max(w, cw);
                if (!finiteH && !side) h = Math.max(h, ch);
                cx.layout(child, BoxConstraints.tightFor(cw, ch), false);
                x = side && right ? w - cw : 0;
                y = edge == DrawerSide.BOTTOM ? h - ch : 0;
            }
            cx.place(child, x, y);
            return LayoutMetrics.of(w, h);
        }
    }

    /// Nested navigation can handle Back independently from physical Escape.
    private boolean useBackStack;

    /// Leaves system Back to the owning navigation container.
    void useBackStack() { useBackStack = true; }

    /// Keyboard Escape remains available even when Back follows the navigation stack.
    @Override public boolean isEscapeOnBackEnabled() { return !useBackStack; }
}
