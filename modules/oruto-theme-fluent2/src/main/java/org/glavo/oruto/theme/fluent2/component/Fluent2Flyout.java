package org.glavo.oruto.theme.fluent2.component;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.PopoverController;
import org.glavo.oruto.widgets.PopoverPlacement;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link Fluent2FlyoutWidget}.
@NotNullByDefault
public final class Fluent2Flyout extends AbstractWidgetSpec<Fluent2Flyout> {
    private final WidgetSpec trigger;
    private final @Nullable Supplier<WidgetSpec> content;
    private final @Nullable @Unmodifiable List<MenuItem> menuItems;
    private final @Nullable ReadableBooleanSignal openSignal;
    private final @Nullable Consumer<Boolean> onOpenChange;
    private final @Nullable PopoverController controller;
    private final PopoverPlacement placement;
    private final float offset;
    private final float paddingInline;
    private final float paddingBlock;

    private Fluent2Flyout(
            WidgetModifiers modifiers,
            WidgetSpec trigger,
            @Nullable Supplier<WidgetSpec> content,
            @Nullable List<MenuItem> menuItems,
            @Nullable ReadableBooleanSignal openSignal,
            @Nullable Consumer<Boolean> onOpenChange,
            @Nullable PopoverController controller,
            PopoverPlacement placement,
            float offset,
            float paddingInline,
            float paddingBlock
    ) {
        super(modifiers);
        this.trigger = trigger;
        this.content = content;
        this.menuItems = menuItems == null ? null : List.copyOf(menuItems);
        this.openSignal = openSignal;
        this.onOpenChange = onOpenChange;
        this.controller = controller;
        this.placement = placement;
        this.offset = offset;
        this.paddingInline = paddingInline;
        this.paddingBlock = paddingBlock;
    }

    /// Creates an uncontrolled Fluent 2 flyout anchored to {@code trigger}.
    public static Fluent2Flyout of(WidgetSpec trigger, Supplier<WidgetSpec> content) {
        return new Fluent2Flyout(WidgetModifiers.EMPTY,
                Objects.requireNonNull(trigger, "trigger"), Objects.requireNonNull(content, "content"),
                null, null, null, null, PopoverPlacement.BOTTOM, 6f, 12f, 12f);
    }

    /// Creates a controlled Fluent 2 flyout bound to {@code open}.
    public static Fluent2Flyout controlled(
            ReadableBooleanSignal open, Consumer<Boolean> onOpenChange,
            WidgetSpec trigger, Supplier<WidgetSpec> content) {
        return new Fluent2Flyout(WidgetModifiers.EMPTY,
                Objects.requireNonNull(trigger, "trigger"), Objects.requireNonNull(content, "content"),
                null, Objects.requireNonNull(open, "open"), Objects.requireNonNull(onOpenChange, "onOpenChange"),
                null, PopoverPlacement.BOTTOM, 6f, 12f, 12f);
    }

    /// Creates a Fluent 2 flyout bound to a {@link PopoverController}.
    public static Fluent2Flyout of(PopoverController controller, WidgetSpec trigger, Supplier<WidgetSpec> content) {
        Objects.requireNonNull(controller, "controller");
        return new Fluent2Flyout(WidgetModifiers.EMPTY,
                Objects.requireNonNull(trigger, "trigger"), Objects.requireNonNull(content, "content"),
                null, controller.isOpenSignal(), controller::setOpen,
                controller, PopoverPlacement.BOTTOM, 6f, 12f, 12f);
    }

    /// Creates a WinUI 3 menu flyout anchored to {@code trigger}.
    public static Fluent2Flyout menu(WidgetSpec trigger, List<MenuItem> items) {
        return new Fluent2Flyout(WidgetModifiers.EMPTY,
                Objects.requireNonNull(trigger, "trigger"), null,
                Objects.requireNonNull(items, "items"),
                null, null, null, PopoverPlacement.BOTTOM_START, 6f, 4f, 4f);
    }

    /// Creates a WinUI 3 menu flyout bound to a {@link PopoverController}.
    public static Fluent2Flyout menu(PopoverController controller, WidgetSpec trigger, List<MenuItem> items) {
        Objects.requireNonNull(controller, "controller");
        return new Fluent2Flyout(WidgetModifiers.EMPTY,
                Objects.requireNonNull(trigger, "trigger"), null,
                Objects.requireNonNull(items, "items"),
                controller.isOpenSignal(), controller::setOpen,
                controller, PopoverPlacement.BOTTOM_START, 6f, 4f, 4f);
    }

    /// Returns a copy attaching or replacing the {@link PopoverController}.
    public Fluent2Flyout controller(@Nullable PopoverController value) {
        return new Fluent2Flyout(modifiers, trigger, content, menuItems, openSignal, onOpenChange,
                value, placement, offset, paddingInline, paddingBlock);
    }

    @Override
    protected Fluent2Flyout withModifiers(WidgetModifiers next) {
        return new Fluent2Flyout(next, trigger, content, menuItems, openSignal, onOpenChange,
                controller, placement, offset, paddingInline, paddingBlock);
    }

    /// Returns a copy setting preferred placement.
    public Fluent2Flyout placement(PopoverPlacement value) {
        return new Fluent2Flyout(modifiers, trigger, content, menuItems, openSignal, onOpenChange,
                controller, Objects.requireNonNull(value, "value"), offset, paddingInline, paddingBlock);
    }

    /// Returns a copy setting anchor offset in dp.
    public Fluent2Flyout offset(float dp) {
        return new Fluent2Flyout(modifiers, trigger, content, menuItems, openSignal, onOpenChange,
                controller, placement, dp, paddingInline, paddingBlock);
    }

    /// Returns a copy setting uniform content padding.
    public Fluent2Flyout padding(float all) {
        return padding(all, all);
    }

    /// Returns a copy setting inline and block content padding.
    public Fluent2Flyout padding(float inline, float block) {
        return new Fluent2Flyout(modifiers, trigger, content, menuItems, openSignal, onOpenChange,
                controller, placement, offset, inline, block);
    }

    @Override
    protected Widget createWidget() {
        Fluent2FlyoutWidget widget;
        if (menuItems != null) {
            if (openSignal != null && onOpenChange != null) {
                widget = Fluent2FlyoutWidget.controlledMenu(openSignal, onOpenChange, trigger, menuItems);
            } else {
                widget = Fluent2FlyoutWidget.menu(trigger, menuItems);
            }
        } else if (openSignal != null && onOpenChange != null) {
            widget = Fluent2FlyoutWidget.controlled(openSignal, onOpenChange, trigger, Objects.requireNonNull(content)::get);
        } else {
            widget = Fluent2FlyoutWidget.of(trigger, Objects.requireNonNull(content)::get);
        }
        return widget.controller(controller)
                .placement(placement)
                .offset(offset)
                .padding(paddingInline, paddingBlock);
    }
}
