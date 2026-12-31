package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.Collections;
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
    /// Optional live observable primary actions (`null` denotes separator).
    private final @Nullable @Unmodifiable List<@Nullable UIAction> primaryActions;
    /// Ordered secondary overflow command items.
    private final @Unmodifiable List<CommandBarItem> secondary;
    /// Optional live observable secondary actions (`null` denotes separator).
    private final @Nullable @Unmodifiable List<@Nullable UIAction> secondaryActions;
    /// Optional label layout mode.
    private final @Nullable CommandBarLabelPosition labelPosition;
    /// Optional explicit overflow trigger visibility override.
    private final @Nullable Boolean overflowButtonVisible;

    /// Full immutable constructor.
    private CommandBar(
            WidgetModifiers modifiers,
            List<CommandBarItem> primary,
            @Nullable List<@Nullable UIAction> primaryActions,
            List<CommandBarItem> secondary,
            @Nullable List<@Nullable UIAction> secondaryActions,
            @Nullable CommandBarLabelPosition labelPosition,
            @Nullable Boolean overflowButtonVisible
    ) {
        super(modifiers);
        this.primary = List.copyOf(Objects.requireNonNull(primary, "primary"));
        this.primaryActions = primaryActions == null ? null : Collections.unmodifiableList(new ArrayList<>(primaryActions));
        this.secondary = List.copyOf(Objects.requireNonNull(secondary, "secondary"));
        this.secondaryActions = secondaryActions == null ? null : Collections.unmodifiableList(new ArrayList<>(secondaryActions));
        this.labelPosition = labelPosition;
        this.overflowButtonVisible = overflowButtonVisible;
    }

    /// Creates an empty command bar.
    public static CommandBar create() {
        return new CommandBar(WidgetModifiers.EMPTY, List.of(), null, List.of(), null, null, null);
    }

    /// Creates a command bar populated with primary {@code items}.
    public static CommandBar of(List<CommandBarItem> items) {
        return new CommandBar(WidgetModifiers.EMPTY, items, null, List.of(), null, null, null);
    }

    /// Creates a command bar populated with varargs primary {@code items}.
    public static CommandBar of(CommandBarItem... items) {
        return of(List.of(items));
    }

    /// Creates a command bar reactively bound to primary {@link UIAction}s (`null` denotes a separator).
    public static CommandBar ofActions(List<@Nullable UIAction> actions) {
        return new CommandBar(WidgetModifiers.EMPTY, List.of(),
                Objects.requireNonNull(actions, "actions"), List.of(), null, null, null);
    }

    @Override
    protected CommandBar withModifiers(WidgetModifiers next) {
        return new CommandBar(next, primary, primaryActions, secondary, secondaryActions,
                labelPosition, overflowButtonVisible);
    }

    /// Returns a copy replacing primary bar commands.
    public CommandBar primaryCommands(List<CommandBarItem> items) {
        return new CommandBar(modifiers, items, null, secondary, secondaryActions,
                labelPosition, overflowButtonVisible);
    }

    /// Returns a copy replacing primary bar commands.
    public CommandBar primaryCommands(CommandBarItem... items) {
        return primaryCommands(List.of(items));
    }

    /// Returns a copy replacing primary bar commands with live observable {@link UIAction}s.
    public CommandBar primaryActions(List<@Nullable UIAction> actions) {
        return new CommandBar(modifiers, List.of(), Objects.requireNonNull(actions, "actions"),
                secondary, secondaryActions, labelPosition, overflowButtonVisible);
    }

    /// Returns a copy replacing secondary overflow commands.
    public CommandBar secondaryCommands(List<CommandBarItem> items) {
        return new CommandBar(modifiers, primary, primaryActions, items, null,
                labelPosition, overflowButtonVisible);
    }

    /// Returns a copy replacing secondary overflow commands.
    public CommandBar secondaryCommands(CommandBarItem... items) {
        return secondaryCommands(List.of(items));
    }

    /// Returns a copy replacing secondary overflow commands with live observable {@link UIAction}s.
    public CommandBar secondaryActions(List<@Nullable UIAction> actions) {
        return new CommandBar(modifiers, primary, primaryActions, List.of(),
                Objects.requireNonNull(actions, "actions"), labelPosition, overflowButtonVisible);
    }

    /// Returns a copy configuring button label placement.
    public CommandBar labelPosition(CommandBarLabelPosition position) {
        return new CommandBar(modifiers, primary, primaryActions, secondary, secondaryActions,
                Objects.requireNonNull(position, "position"), overflowButtonVisible);
    }

    /// Returns a copy forcing the overflow trigger visible or hidden.
    public CommandBar overflowButtonVisible(boolean visible) {
        return new CommandBar(modifiers, primary, primaryActions, secondary, secondaryActions,
                labelPosition, visible);
    }

    @Override
    protected Widget createWidget() {
        var bar = new CommandBarWidget();
        if (labelPosition != null) bar.labelPosition(labelPosition);
        if (primaryActions != null) bar.primaryActions(primaryActions);
        else if (!primary.isEmpty()) bar.primaryCommands(primary);
        if (secondaryActions != null) bar.secondaryActions(secondaryActions);
        else if (!secondary.isEmpty()) bar.secondaryCommands(secondary);
        if (overflowButtonVisible != null) bar.overflowButtonVisible(overflowButtonVisible);
        return bar;
    }
}
