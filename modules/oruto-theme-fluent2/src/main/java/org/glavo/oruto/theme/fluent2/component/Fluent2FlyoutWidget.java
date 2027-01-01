package org.glavo.oruto.theme.fluent2.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.animation.PresenceTransition;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.DividerWidget;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.PopoverController;
import org.glavo.oruto.widgets.PopoverPlacement;
import org.glavo.oruto.widgets.PopoverWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// WinUI 3 anchored flyout wrapping {@link PopoverWidget} with `8dp` corners, reactive Acrylic/elevated
/// surface styling, subtle presence animation, Back-stack dismissal, and {@link PopoverController} support.
@NotNullByDefault
public final class Fluent2FlyoutWidget extends Component {
    /// Anchor trigger widget.
    private final WidgetSource anchor;
    /// Flyout content factory.
    private final Supplier<WidgetSource> content;
    /// Local visibility signal when uncontrolled.
    private final BooleanSignal localOpen = Signal.ofBoolean(false);
    /// Authoritative open state signal.
    private ReadableBooleanSignal visible = localOpen;
    /// Visibility request callback.
    private Consumer<Boolean> onOpenChange = localOpen::set;
    /// Optional imperative controller.
    private @Nullable PopoverController controller;
    /// Attached controller mount generation.
    private @Nullable MountId controllerMountId;
    /// Preferred placement relative to anchor.
    private PopoverPlacement placement = PopoverPlacement.BOTTOM;
    /// Gap between anchor and flyout panel.
    private float offset = 6f;
    /// Content padding in dp.
    private float paddingInline = 12f;
    private float paddingBlock = 12f;
    /// Inner popover delegate while mounted.
    private @Nullable PopoverWidget popover;
    /// Window Back handler unsubscribe action.
    private @Nullable Runnable backUnsubscribe;

    private Fluent2FlyoutWidget(WidgetSource anchor, Supplier<WidgetSource> content) {
        this.anchor = Objects.requireNonNull(anchor, "anchor");
        this.content = Objects.requireNonNull(content, "content");
    }

    /// Creates an uncontrolled Fluent 2 flyout anchored to {@code anchor}.
    public static Fluent2FlyoutWidget of(WidgetSource anchor, Supplier<WidgetSource> content) {
        return new Fluent2FlyoutWidget(anchor, content);
    }

    /// Creates a controlled Fluent 2 flyout bound to {@code open}.
    public static Fluent2FlyoutWidget controlled(
            ReadableBooleanSignal open, Consumer<Boolean> onOpenChange,
            WidgetSource anchor, Supplier<WidgetSource> content) {
        var flyout = new Fluent2FlyoutWidget(anchor, content);
        flyout.visible = Objects.requireNonNull(open, "open");
        flyout.onOpenChange = Objects.requireNonNull(onOpenChange, "onOpenChange");
        return flyout;
    }

    /// Creates a WinUI 3 menu flyout populated from {@link MenuItem} entries.
    public static Fluent2FlyoutWidget menu(WidgetSource anchor, List<MenuItem> items) {
        List<MenuItem> copy = List.copyOf(Objects.requireNonNull(items, "items"));
        var flyout = new Fluent2FlyoutWidget(anchor, () -> BoxPlaceholder.EMPTY);
        flyout.menuItems = copy;
        return flyout.padding(4f, 4f);
    }

    /// Optional menu items for {@link #menu(WidgetSource, List)}.
    private @Nullable List<MenuItem> menuItems;

    /// Placeholder marker for menu flyouts.
    private static final class BoxPlaceholder {
        static final WidgetSource EMPTY = org.glavo.oruto.core.widgets.Box.create();
    }

    /// Sets preferred placement relative to the anchor.
    public Fluent2FlyoutWidget placement(PopoverPlacement value) {
        checkBeforeMount();
        this.placement = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Sets distance between anchor and flyout panel in dp.
    public Fluent2FlyoutWidget offset(float dp) {
        checkBeforeMount();
        this.offset = dp;
        return this;
    }

    /// Sets uniform content padding in dp.
    public Fluent2FlyoutWidget padding(float all) {
        return padding(all, all);
    }

    /// Sets inline and block content padding in dp.
    public Fluent2FlyoutWidget padding(float inline, float block) {
        checkBeforeMount();
        this.paddingInline = inline;
        this.paddingBlock = block;
        return this;
    }

    /// Binds an optional {@link PopoverController}.
    public Fluent2FlyoutWidget controller(@Nullable PopoverController value) {
        checkBeforeMount();
        this.controller = value;
        return this;
    }

    /// Opens the flyout.
    public void open() {
        if (!isOpen()) onOpenChange.accept(true);
    }

    /// Closes the flyout.
    public void close() {
        if (isOpen()) onOpenChange.accept(false);
    }

    /// Toggles the flyout open or closed.
    public void toggle() {
        if (isOpen()) close();
        else open();
    }

    /// Returns whether the flyout is currently open.
    public boolean isOpen() {
        return visible.peek();
    }

    @Override
    protected Widget build(BuildContext cx) {
        if (controller != null) {
            controllerMountId = controller.attach(this, this::close);
        }
        @Nullable var session = cx.environment().get(WindowHostSession.CURRENT);
        if (session != null) {
            backUnsubscribe = session.pushBackHandler(() -> {
                if (!isOpen()) return false;
                close();
                return true;
            });
        }
        cx.scope().onDispose(() -> {
            if (backUnsubscribe != null) {
                backUnsubscribe.run();
                backUnsubscribe = null;
            }
            if (controller != null && controllerMountId != null) {
                controller.detach(this, controllerMountId);
                controllerMountId = null;
            }
            popover = null;
        });
        popover = PopoverWidget.controlled(anchor.materialize(), visible, onOpenChange, this::buildContent)
                .placement(placement)
                .offset(offset)
                .padding(0f, 0f);
        return popover;
    }

    /// Wraps flyout content in a reactive Fluent 2 Acrylic/elevated surface with subtle fade presence transition.
    private Widget buildContent() {
        Widget inner;
        if (menuItems != null) {
            var rows = new ArrayList<Widget>(menuItems.size());
            for (var item : menuItems) {
                if (item.action() == null && item.children().isEmpty()) {
                    rows.add(DividerWidget.horizontal());
                    continue;
                }
                @Nullable Runnable action = item.action();
                var btn = ActionButtonWidget.of(item.label(), () -> {
                    if (action != null) action.run();
                    close();
                }).controlStyle(ControlStyle.QUIET).size(ControlSize.M);
                if (item.disabled()) btn.disabled(true);
                rows.add(btn);
            }
            inner = ColumnWidget.create().gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(rows.toArray(Widget[]::new));
        } else {
            inner = content.get().materialize();
        }

        // PopoverWidget already renders the 8dp elevation border and shadow, so omit a duplicate inner stroke.
        Widget styled = Fluent2Surface.of(Fluent2SurfaceKind.ACRYLIC_DEFAULT,
                        org.glavo.oruto.core.component.WidgetSpec.fromFactory(() -> inner))
                .cornerRadius(8f)
                .padding(paddingInline, paddingBlock)
                .elevationBorder(false)
                .materialize();
        var fade = PresenceTransition.fade()
                .withTransition(new TweenTransition(167_000_000L, Easing.EASE_OUT));
        styled.transition(fade, fade);
        return styled;
    }
}
