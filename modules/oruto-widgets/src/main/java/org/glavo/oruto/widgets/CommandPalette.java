package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link CommandPaletteWidget}.
@NotNullByDefault
public final class CommandPalette extends AbstractWidgetSpec<CommandPalette> {
    /// Optional formal controller.
    private final @Nullable CommandPaletteController controller;
    /// Reactive command item list.
    private final @Nullable ReadableSignal<List<CommandItem>> items;
    /// Optional reactive live {@link UIAction} list.
    private final @Nullable ReadableSignal<List<UIAction>> actions;
    /// Optional authoritative open signal.
    private final @Nullable ReadableBooleanSignal open;
    /// Optional open change callback.
    private final @Nullable Consumer<Boolean> onOpenChange;
    /// Optional search input placeholder.
    private final @Nullable String placeholder;
    /// Optional empty-state label.
    private final @Nullable String emptyText;
    /// Optional footer hint label.
    private final @Nullable String footerHint;
    /// Optional explicit dialog width.
    private final @Nullable Float width;
    /// Optional maximum result viewport height.
    private final @Nullable Float maxResultsHeight;
    /// Optional translucent optical glass backdrop.
    private final @Nullable OpticalGlassSpec opticalGlass;
    /// Whether to register Ctrl/Cmd+K and Ctrl/Cmd+Shift+P on the enclosing root widget when mounted.
    private final boolean registerShortcut;

    /// Full immutable constructor.
    private CommandPalette(
            WidgetModifiers modifiers,
            @Nullable CommandPaletteController controller,
            @Nullable ReadableSignal<List<CommandItem>> items,
            @Nullable ReadableSignal<List<UIAction>> actions,
            @Nullable ReadableBooleanSignal open,
            @Nullable Consumer<Boolean> onOpenChange,
            @Nullable String placeholder,
            @Nullable String emptyText,
            @Nullable String footerHint,
            @Nullable Float width,
            @Nullable Float maxResultsHeight,
            @Nullable OpticalGlassSpec opticalGlass,
            boolean registerShortcut
    ) {
        super(modifiers);
        this.controller = controller;
        this.items = items;
        this.actions = actions;
        this.open = open;
        this.onOpenChange = onOpenChange;
        this.placeholder = placeholder;
        this.emptyText = emptyText;
        this.footerHint = footerHint;
        this.width = width;
        this.maxResultsHeight = maxResultsHeight;
        this.opticalGlass = opticalGlass;
        this.registerShortcut = registerShortcut;
    }

    /// Creates an uncontrolled command palette from a static list.
    public static CommandPalette of(List<CommandItem> items) {
        return new CommandPalette(WidgetModifiers.EMPTY, null,
                Signal.of(List.copyOf(Objects.requireNonNull(items, "items"))), null,
                null, null, null, null, null, null, null, null, false);
    }

    /// Creates an uncontrolled command palette from a reactive list.
    public static CommandPalette of(ReadableSignal<List<CommandItem>> items) {
        return new CommandPalette(WidgetModifiers.EMPTY, null,
                Objects.requireNonNull(items, "items"), null, null, null, null, null, null, null, null, null, false);
    }

    /// Creates an uncontrolled command palette observing a static list of live {@link UIAction}s.
    public static CommandPalette ofActions(List<UIAction> actions) {
        return ofActions(Signal.of(List.copyOf(Objects.requireNonNull(actions, "actions"))));
    }

    /// Creates an uncontrolled command palette observing a reactive list of live {@link UIAction}s.
    public static CommandPalette ofActions(ReadableSignal<List<UIAction>> actions) {
        return new CommandPalette(WidgetModifiers.EMPTY, null, null,
                Objects.requireNonNull(actions, "actions"), null, null, null, null, null, null, null, null, false);
    }

    /// Creates a command palette bound to {@code controller}.
    public static CommandPalette of(CommandPaletteController controller, ReadableSignal<List<CommandItem>> items) {
        Objects.requireNonNull(controller, "controller");
        return new CommandPalette(WidgetModifiers.EMPTY, controller,
                Objects.requireNonNull(items, "items"), null,
                controller.isOpenSignal(), controller::setOpen, null, null, null, null, null, null, false);
    }

    /// Creates a controlled command palette driven by external open state.
    public static CommandPalette controlled(ReadableSignal<List<CommandItem>> items,
                                            ReadableBooleanSignal open,
                                            Consumer<Boolean> onOpenChange) {
        return new CommandPalette(WidgetModifiers.EMPTY, null,
                Objects.requireNonNull(items, "items"), null,
                Objects.requireNonNull(open, "open"), Objects.requireNonNull(onOpenChange, "onOpenChange"),
                null, null, null, null, null, null, false);
    }

    /// Creates a controlled command palette observing live {@link UIAction} signals.
    public static CommandPalette controlledActions(ReadableSignal<List<UIAction>> actions,
                                                   ReadableBooleanSignal open,
                                                   Consumer<Boolean> onOpenChange) {
        return new CommandPalette(WidgetModifiers.EMPTY, null, null,
                Objects.requireNonNull(actions, "actions"),
                Objects.requireNonNull(open, "open"), Objects.requireNonNull(onOpenChange, "onOpenChange"),
                null, null, null, null, null, null, false);
    }

    @Override
    protected CommandPalette withModifiers(WidgetModifiers next) {
        return new CommandPalette(next, controller, items, actions, open, onOpenChange,
                placeholder, emptyText, footerHint, width, maxResultsHeight, opticalGlass, registerShortcut);
    }

    /// Returns a copy setting the search field placeholder.
    public CommandPalette placeholder(String text) {
        return new CommandPalette(modifiers, controller, items, actions, open, onOpenChange,
                Objects.requireNonNull(text, "text"), emptyText, footerHint, width,
                maxResultsHeight, opticalGlass, registerShortcut);
    }

    /// Returns a copy setting the empty-results message.
    public CommandPalette emptyText(String text) {
        return new CommandPalette(modifiers, controller, items, actions, open, onOpenChange,
                placeholder, Objects.requireNonNull(text, "text"), footerHint, width,
                maxResultsHeight, opticalGlass, registerShortcut);
    }

    /// Returns a copy setting the footer keyboard hint text.
    public CommandPalette footerHint(String text) {
        return new CommandPalette(modifiers, controller, items, actions, open, onOpenChange,
                placeholder, emptyText, Objects.requireNonNull(text, "text"), width,
                maxResultsHeight, opticalGlass, registerShortcut);
    }

    /// Returns a copy setting the palette dialog width.
    public CommandPalette width(float value) {
        return new CommandPalette(modifiers, controller, items, actions, open, onOpenChange,
                placeholder, emptyText, footerHint, value, maxResultsHeight, opticalGlass, registerShortcut);
    }

    /// Returns a copy setting the maximum result viewport height.
    public CommandPalette maxResultsHeight(float value) {
        return new CommandPalette(modifiers, controller, items, actions, open, onOpenChange,
                placeholder, emptyText, footerHint, width, value, opticalGlass, registerShortcut);
    }

    /// Returns a copy configuring an optional optical glass backdrop.
    public CommandPalette opticalGlass(@Nullable OpticalGlassSpec glass) {
        return new CommandPalette(modifiers, controller, items, actions, open, onOpenChange,
                placeholder, emptyText, footerHint, width, maxResultsHeight, glass, registerShortcut);
    }

    /// Returns a copy enabling automatic registration of Ctrl/Cmd+K and Ctrl/Cmd+Shift+P on the window root.
    public CommandPalette registerShortcut(boolean enabled) {
        return new CommandPalette(modifiers, controller, items, actions, open, onOpenChange,
                placeholder, emptyText, footerHint, width, maxResultsHeight, opticalGlass, enabled);
    }

    @Override
    protected Widget createWidget() {
        CommandPaletteWidget palette;
        if (actions != null) {
            palette = open != null
                    ? CommandPaletteWidget.controlledActions(actions, open, Objects.requireNonNull(onOpenChange))
                    : CommandPaletteWidget.ofActions(actions);
        } else {
            var itemList = Objects.requireNonNull(items);
            palette = open != null
                    ? CommandPaletteWidget.controlled(itemList, open, Objects.requireNonNull(onOpenChange))
                    : CommandPaletteWidget.of(itemList);
        }
        if (placeholder != null) palette.placeholder(placeholder);
        if (emptyText != null) palette.emptyText(emptyText);
        if (footerHint != null) palette.footerHint(footerHint);
        if (width != null) palette.width(width);
        if (maxResultsHeight != null) palette.maxResultsHeight(maxResultsHeight);
        if (opticalGlass != null) palette.opticalGlass(opticalGlass);
        if (registerShortcut) {
            palette.attachMountEffect(_ -> {
                var guard = palette.mountGuard();
                palette.runtime().scheduleAfterCommit(() -> {
                    if (!guard.isAlive()) return;
                    Widget root = palette;
                    while (root.parent() != null) root = root.parent();
                    palette.registerShortcut(root);
                });
            });
        }
        if (controller != null) {
            var ctrl = controller;
            palette.attachMountEffect(scope -> {
                var mountId = ctrl.attach(palette);
                scope.onDispose(() -> ctrl.detach(palette, mountId));
            });
        }
        return palette;
    }
}
