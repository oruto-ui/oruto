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
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link CommandPaletteWidget}.
@NotNullByDefault
public final class CommandPalette extends AbstractWidgetSpec<CommandPalette> {
    /// Optional formal controller.
    private final @Nullable CommandPaletteController controller;
    /// Reactive command item list.
    private final ReadableSignal<List<CommandItem>> items;
    /// Optional authoritative open signal.
    private final @Nullable ReadableBooleanSignal open;
    /// Optional open change callback.
    private final @Nullable Consumer<Boolean> onOpenChange;

    /// Full immutable constructor.
    private CommandPalette(
            WidgetModifiers modifiers,
            @Nullable CommandPaletteController controller,
            ReadableSignal<List<CommandItem>> items,
            @Nullable ReadableBooleanSignal open,
            @Nullable Consumer<Boolean> onOpenChange
    ) {
        super(modifiers);
        this.controller = controller;
        this.items = Objects.requireNonNull(items, "items");
        this.open = open;
        this.onOpenChange = onOpenChange;
    }

    /// Creates an uncontrolled command palette from a static list.
    public static CommandPalette of(List<CommandItem> items) {
        return new CommandPalette(WidgetModifiers.EMPTY, null,
                Signal.of(List.copyOf(Objects.requireNonNull(items, "items"))), null, null);
    }

    /// Creates an uncontrolled command palette from a reactive list.
    public static CommandPalette of(ReadableSignal<List<CommandItem>> items) {
        return new CommandPalette(WidgetModifiers.EMPTY, null, items, null, null);
    }

    /// Creates a command palette bound to {@code controller}.
    public static CommandPalette of(CommandPaletteController controller, ReadableSignal<List<CommandItem>> items) {
        Objects.requireNonNull(controller, "controller");
        return new CommandPalette(WidgetModifiers.EMPTY, controller, items,
                controller.isOpenSignal(), controller::setOpen);
    }

    /// Creates a controlled command palette driven by external open state.
    public static CommandPalette controlled(ReadableSignal<List<CommandItem>> items,
                                            ReadableBooleanSignal open,
                                            Consumer<Boolean> onOpenChange) {
        return new CommandPalette(WidgetModifiers.EMPTY, null, items,
                Objects.requireNonNull(open, "open"), Objects.requireNonNull(onOpenChange, "onOpenChange"));
    }

    @Override
    protected CommandPalette withModifiers(WidgetModifiers next) {
        return new CommandPalette(next, controller, items, open, onOpenChange);
    }

    @Override
    protected Widget createWidget() {
        var palette = open != null
                ? CommandPaletteWidget.controlled(items, open, Objects.requireNonNull(onOpenChange))
                : CommandPaletteWidget.of(items);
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
