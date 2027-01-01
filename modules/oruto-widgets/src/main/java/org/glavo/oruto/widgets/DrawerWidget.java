package org.glavo.oruto.widgets;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.scroll.AnchoredDragState;
import org.glavo.oruto.core.scroll.DraggableAnchors;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.theme.*;
import java.util.ArrayList;
import java.util.function.*;

/// Edge sheet with a scrolling body and optional pinned header and footer.
@NotNullByDefault
public final class DrawerWidget extends Component {
    /// Shared presentation and dismissal lifecycle.
    private final ModalWidget surface;
    /// Accessible and visible heading.
    private final String title;
    /// Lazily built body.
    private final Supplier<Widget> content;
    /// Docking edge.
    private DrawerSide edge = DrawerSide.END;
    /// Requested extent, or zero for the edge default.
    private float extent;
    /// Focus trapping and heading visibility.
    private boolean blocking = true, header = true;
    /// Optional actions outside the scroller.
    private @Nullable Widget footer;
    /// Optional translucent material.
    private @Nullable OpticalGlassSpec glass;
    /// Optional explicit swipe-to-dismiss toggle (defaults to modal state).
    private @Nullable Boolean swipeToDismissOverride;

    /// Shares the modal lifetime with both controlled and local visibility.
    private DrawerWidget(String title, ReadableBooleanSignal open, Consumer<Boolean> change, Supplier<Widget> content) {
        this.title = title;
        this.content = content;
        surface = ModalWidget.controlled(open, change, this::panel).title(title);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
    }

    /// Presents an existing body.
    public static DrawerWidget of(String title, Widget content) { return of(title, () -> content); }
    /// Creates the body on demand.
    public static DrawerWidget of(String title, Supplier<Widget> content) {
        var open = Signal.ofBoolean(false);
        return controlled(open, open::set, title, content);
    }
    /// Binds externally controlled visibility (state first).
    public static DrawerWidget controlled(ReadableBooleanSignal open, Consumer<Boolean> change,
                                          String title, Supplier<Widget> content) {
        return new DrawerWidget(title, open, change, content);
    }

    /// Requests presentation.
    public void open() { surface.open(); }
    /// Requests dismissal unless vetoed.
    public boolean close() { return surface.close(); }
    /// Authoritative visibility.
    public boolean isOpen() { return surface.isOpen(); }
    /// Chooses the docking edge.
    public DrawerWidget side(DrawerSide value) { checkBeforeMount(); edge = value; return this; }
    /// Requests a positive size, capped at 90 percent of the viewport.
    public DrawerWidget extent(float value) {
        checkBeforeMount();
        if (!(value > 0) || !Float.isFinite(value)) throw new IllegalArgumentException("Invalid drawer extent");
        extent = value;
        return this;
    }
    /// Enables a scrim and trapped focus.
    public DrawerWidget modal(boolean value) { checkBeforeMount(); blocking = value; return this; }
    /// Enables the title and close action.
    public DrawerWidget showHeader(boolean value) { checkBeforeMount(); header = value; return this; }
    /// Pins actions after the scrolling body.
    public DrawerWidget footer(@Nullable Widget value) { checkBeforeMount(); footer = value; return this; }
    /// Replaces the opaque surface with glass.
    public DrawerWidget opticalGlass(@Nullable OpticalGlassSpec value) { checkBeforeMount(); glass = value; return this; }
    /// Enables dismissal outside the sheet.
    public DrawerWidget dismissOnBackdropClick(boolean value) { surface.dismissOnBackdropClick(value); return this; }
    /// Enables unhandled Escape dismissal.
    public DrawerWidget dismissOnEscape(boolean value) { surface.dismissOnEscape(value); return this; }
    /// Enables or disables edge swipe-to-dismiss (defaults to {@code true} for modal drawers).
    public DrawerWidget swipeToDismiss(boolean value) { checkBeforeMount(); swipeToDismissOverride = value; return this; }
    /// Registers a close guard.
    public DrawerWidget onCloseRequest(BooleanSupplier value) { surface.onCloseRequest(value); return this; }

    /// Configures the edge before mounting the presentation.
    @Override protected Widget build(BuildContext cx) {
        boolean side = edge == DrawerSide.START || edge == DrawerSide.END;
        surface.dock(edge, extent > 0 ? extent : side ? 360 : 280, blocking);
        return surface;
    }

    /// Keeps the controls independent of the body scroll offset while honoring vertical writing modes.
    private Widget panel() {
        boolean vertical = environment().get(org.glavo.oruto.core.environment.Environment.WRITING_MODE).isVertical();
        var children = new ArrayList<Widget>();
        if (header) {
            var heading = FormFieldWidget.caption(environment(), () -> title);
            heading.style(s -> s.fontWeight(600).fontSize(15));
            var row = FlexWidget.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(FlexLayoutData.grow(1).applyTo(heading),
                            IconButtonWidget.of(StandardIcon.CLOSE, "Close", this::close).size(ControlSize.S));
            children.add(BoxWidget.create().style(s -> s.paddingInline(12).paddingBlock(8)).child(row));
            children.add(vertical ? DividerWidget.vertical() : DividerWidget.horizontal());
        }
        var body = BoxWidget.create().style(s -> s.paddingInline(16).paddingBlock(16)).child(new ContentSlotWidget(content.get()));
        var scroller = vertical ? ScrollViewWidget.of(body).fitHeight(true) : ScrollViewWidget.of(body).fitWidth(true);
        children.add(FlexLayoutData.grow(1).applyTo(scroller));
        if (footer != null) {
            children.add(vertical ? DividerWidget.vertical() : DividerWidget.horizontal());
            children.add(BoxWidget.create().style(s -> s.paddingInline(12).paddingBlock(10)).child(new ContentSlotWidget(footer)));
        }
        var column = FlexWidget.create(FlexDirection.BLOCK).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(children.toArray(Widget[]::new));
        var card = BoxWidget.create().child(column).style(s -> {
            s.borderWidth(1).bind(StyleKey.BORDER_COLOR, () -> Theme.from(environment()).palette().borderSubtle())
                    .bind(StyleKey.SHADOW, () -> Theme.from(environment()).metrics().elevationLg());
            if (glass == null) s.bind(StyleKey.BACKGROUND,
                    () -> Brush.solid(Theme.from(environment()).palette().surfaceElevated()));
            else s.set(StyleKey.OPTICAL_GLASS, java.util.Optional.of(glass));
        });
        boolean swipeEnabled = swipeToDismissOverride != null ? swipeToDismissOverride : blocking;
        if (swipeEnabled) {
            boolean horizontal = edge == DrawerSide.START || edge == DrawerSide.END;
            float resolvedExtent = extent > 0 ? extent : (horizontal ? 360f : 280f);
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            attachSwipeToDismiss(card, edge, resolvedExtent, rtl, surface::allowsClose, this::close);
        }
        return card;
    }

    /// Attaches RTL-aware edge swipe-to-dismiss backed by {@link AnchoredDragState} to {@code surface}.
    public static void attachSwipeToDismiss(
            Widget surface,
            DrawerSide edge,
            float resolvedExtent,
            boolean rtl,
            BooleanSupplier allowsClose,
            Runnable onDismiss
    ) {
        boolean horizontal = edge == DrawerSide.START || edge == DrawerSide.END;
        boolean rightEdge = horizontal && ((edge == DrawerSide.END) != rtl);
        float sign = horizontal ? (rightEdge ? -1f : 1f) : (edge == DrawerSide.BOTTOM ? -1f : 1f);
        var dragState = new AnchoredDragState<>(Boolean.TRUE);
        dragState.updateAnchors(DraggableAnchors.<Boolean>builder()
                .at(Boolean.FALSE, 0f)
                .at(Boolean.TRUE, resolvedExtent)
                .build());
        dragState.confirmValueChange(next -> Boolean.TRUE.equals(next) || allowsClose.getAsBoolean());
        dragState.onTargetCommit(next -> {
            if (Boolean.FALSE.equals(next)) onDismiss.run();
        });
        surface.use(WidgetDirectives.anchoredDraggable(
                dragState, horizontal ? ScrollAxis.HORIZONTAL : ScrollAxis.VERTICAL, sign, null, null));
        surface.style(s -> s.bind(horizontal ? StyleKey.TRANSLATE_X : StyleKey.TRANSLATE_Y, () -> {
            float cur = dragState.offset().get();
            float shift = Float.isFinite(cur) ? Math.max(0f, resolvedExtent - cur) : 0f;
            if (shift == 0f) return 0f;
            return horizontal
                    ? (rightEdge ? shift : -shift)
                    : (edge == DrawerSide.BOTTOM ? shift : -shift);
        }));
    }

    /// Delegates system Back to the owning navigation container.
    DrawerWidget useBackStack() {
        surface.useBackStack();
        return this;
    }
}
