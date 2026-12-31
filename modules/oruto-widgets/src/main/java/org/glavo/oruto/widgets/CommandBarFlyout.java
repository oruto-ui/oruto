package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link CommandBarFlyoutWidget}.
@NotNullByDefault
public final class CommandBarFlyout extends AbstractWidgetSpec<CommandBarFlyout> {
    /// Ordered primary compact icon commands.
    private final @Unmodifiable List<CommandBarItem> primary;
    /// Ordered secondary overflow commands.
    private final @Unmodifiable List<CommandBarItem> secondary;

    /// Full immutable constructor.
    private CommandBarFlyout(
            WidgetModifiers modifiers,
            List<CommandBarItem> primary,
            List<CommandBarItem> secondary
    ) {
        super(modifiers);
        this.primary = List.copyOf(Objects.requireNonNull(primary, "primary"));
        this.secondary = List.copyOf(Objects.requireNonNull(secondary, "secondary"));
    }

    /// Creates an empty command bar flyout description.
    public static CommandBarFlyout create() {
        return new CommandBarFlyout(WidgetModifiers.EMPTY, List.of(), List.of());
    }

    /// Creates a flyout populated with primary compact {@code items}.
    public static CommandBarFlyout of(List<CommandBarItem> items) {
        return new CommandBarFlyout(WidgetModifiers.EMPTY, items, List.of());
    }

    /// Creates a flyout populated with varargs primary compact {@code items}.
    public static CommandBarFlyout of(CommandBarItem... items) {
        return of(List.of(items));
    }

    @Override
    protected CommandBarFlyout withModifiers(WidgetModifiers next) {
        return new CommandBarFlyout(next, primary, secondary);
    }

    /// Returns a copy replacing primary compact icon commands.
    public CommandBarFlyout primaryCommands(List<CommandBarItem> items) {
        return new CommandBarFlyout(modifiers, items, secondary);
    }

    /// Returns a copy replacing primary compact icon commands.
    public CommandBarFlyout primaryCommands(CommandBarItem... items) {
        return primaryCommands(List.of(items));
    }

    /// Returns a copy replacing secondary overflow commands.
    public CommandBarFlyout secondaryCommands(List<CommandBarItem> items) {
        return new CommandBarFlyout(modifiers, primary, items);
    }

    /// Returns a copy replacing secondary overflow commands.
    public CommandBarFlyout secondaryCommands(CommandBarItem... items) {
        return secondaryCommands(List.of(items));
    }

    @Override
    protected Widget createWidget() {
        var flyout = new CommandBarFlyoutWidget();
        if (!primary.isEmpty()) flyout.primaryCommands(primary);
        if (!secondary.isEmpty()) flyout.secondaryCommands(secondary);
        return flyout;
    }
}
