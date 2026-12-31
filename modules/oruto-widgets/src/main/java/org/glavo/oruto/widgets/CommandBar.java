package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link CommandBarWidget}.
@NotNullByDefault
public final class CommandBar extends AbstractWidgetSpec<CommandBar> {
    /// Ordered primary command items.
    private final @Unmodifiable List<CommandBarItem> primary;
    /// Ordered secondary overflow command items.
    private final @Unmodifiable List<CommandBarItem> secondary;
    /// Optional label layout mode.
    private final @Nullable CommandBarLabelPosition labelPosition;
    /// Optional explicit overflow trigger visibility override.
    private final @Nullable Boolean overflowButtonVisible;

    /// Full immutable constructor.
    private CommandBar(
            WidgetModifiers modifiers,
            List<CommandBarItem> primary,
            List<CommandBarItem> secondary,
            @Nullable CommandBarLabelPosition labelPosition,
            @Nullable Boolean overflowButtonVisible
    ) {
        super(modifiers);
        this.primary = List.copyOf(Objects.requireNonNull(primary, "primary"));
        this.secondary = List.copyOf(Objects.requireNonNull(secondary, "secondary"));
        this.labelPosition = labelPosition;
        this.overflowButtonVisible = overflowButtonVisible;
    }

    /// Creates an empty command bar.
    public static CommandBar create() {
        return new CommandBar(WidgetModifiers.EMPTY, List.of(), List.of(), null, null);
    }

    /// Creates a command bar populated with primary {@code items}.
    public static CommandBar of(List<CommandBarItem> items) {
        return new CommandBar(WidgetModifiers.EMPTY, items, List.of(), null, null);
    }

    /// Creates a command bar populated with varargs primary {@code items}.
    public static CommandBar of(CommandBarItem... items) {
        return of(List.of(items));
    }

    @Override
    protected CommandBar withModifiers(WidgetModifiers next) {
        return new CommandBar(next, primary, secondary, labelPosition, overflowButtonVisible);
    }

    /// Returns a copy replacing primary bar commands.
    public CommandBar primaryCommands(List<CommandBarItem> items) {
        return new CommandBar(modifiers, items, secondary, labelPosition, overflowButtonVisible);
    }

    /// Returns a copy replacing primary bar commands.
    public CommandBar primaryCommands(CommandBarItem... items) {
        return primaryCommands(List.of(items));
    }

    /// Returns a copy replacing secondary overflow commands.
    public CommandBar secondaryCommands(List<CommandBarItem> items) {
        return new CommandBar(modifiers, primary, items, labelPosition, overflowButtonVisible);
    }

    /// Returns a copy replacing secondary overflow commands.
    public CommandBar secondaryCommands(CommandBarItem... items) {
        return secondaryCommands(List.of(items));
    }

    /// Returns a copy configuring button label placement.
    public CommandBar labelPosition(CommandBarLabelPosition position) {
        return new CommandBar(modifiers, primary, secondary,
                Objects.requireNonNull(position, "position"), overflowButtonVisible);
    }

    /// Returns a copy forcing the overflow trigger visible or hidden.
    public CommandBar overflowButtonVisible(boolean visible) {
        return new CommandBar(modifiers, primary, secondary, labelPosition, visible);
    }

    @Override
    protected Widget createWidget() {
        var bar = new CommandBarWidget();
        if (labelPosition != null) bar.labelPosition(labelPosition);
        if (!primary.isEmpty()) bar.primaryCommands(primary);
        if (!secondary.isEmpty()) bar.secondaryCommands(secondary);
        if (overflowButtonVisible != null) bar.overflowButtonVisible(overflowButtonVisible);
        return bar;
    }
}
