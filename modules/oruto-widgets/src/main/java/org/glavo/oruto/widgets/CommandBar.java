package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link CommandBarWidget}.
@NotNullByDefault
public final class CommandBar extends AbstractWidgetSpec<CommandBar> {
    /// Ordered primary and overflow command items.
    private final @Unmodifiable List<CommandBarItem> items;

    /// Full immutable constructor.
    private CommandBar(WidgetModifiers modifiers, List<CommandBarItem> items) {
        super(modifiers);
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
    }

    /// Creates an empty command bar.
    public static CommandBar create() {
        return new CommandBar(WidgetModifiers.EMPTY, List.of());
    }

    /// Creates a command bar populated with {@code items}.
    public static CommandBar of(List<CommandBarItem> items) {
        return new CommandBar(WidgetModifiers.EMPTY, items);
    }

    /// Creates a command bar populated with varargs {@code items}.
    public static CommandBar of(CommandBarItem... items) {
        return of(List.of(items));
    }

    @Override
    protected CommandBar withModifiers(WidgetModifiers next) {
        return new CommandBar(next, items);
    }

    @Override
    protected Widget createWidget() {
        var bar = new CommandBarWidget();
        if (!items.isEmpty()) bar.primaryCommands(items);
        return bar;
    }
}
