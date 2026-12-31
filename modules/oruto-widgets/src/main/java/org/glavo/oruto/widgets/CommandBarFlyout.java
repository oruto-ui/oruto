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

/// Immutable declarative description for {@link CommandBarFlyoutWidget}.
@NotNullByDefault
public final class CommandBarFlyout extends AbstractWidgetSpec<CommandBarFlyout> {
    /// Ordered primary compact icon commands.
    private final @Unmodifiable List<CommandBarItem> primary;
    /// Optional live observable primary actions (`null` denotes separator).
    private final @Nullable @Unmodifiable List<@Nullable UIAction> primaryActions;
    /// Ordered secondary overflow commands.
    private final @Unmodifiable List<CommandBarItem> secondary;
    /// Optional live observable secondary actions (`null` denotes separator).
    private final @Nullable @Unmodifiable List<@Nullable UIAction> secondaryActions;

    /// Full immutable constructor.
    private CommandBarFlyout(
            WidgetModifiers modifiers,
            List<CommandBarItem> primary,
            @Nullable List<@Nullable UIAction> primaryActions,
            List<CommandBarItem> secondary,
            @Nullable List<@Nullable UIAction> secondaryActions
    ) {
        super(modifiers);
        this.primary = List.copyOf(Objects.requireNonNull(primary, "primary"));
        this.primaryActions = primaryActions == null ? null : Collections.unmodifiableList(new ArrayList<>(primaryActions));
        this.secondary = List.copyOf(Objects.requireNonNull(secondary, "secondary"));
        this.secondaryActions = secondaryActions == null ? null : Collections.unmodifiableList(new ArrayList<>(secondaryActions));
    }

    /// Creates an empty command bar flyout description.
    public static CommandBarFlyout create() {
        return new CommandBarFlyout(WidgetModifiers.EMPTY, List.of(), null, List.of(), null);
    }

    /// Creates a flyout populated with primary compact {@code items}.
    public static CommandBarFlyout of(List<CommandBarItem> items) {
        return new CommandBarFlyout(WidgetModifiers.EMPTY, items, null, List.of(), null);
    }

    /// Creates a flyout populated with varargs primary compact {@code items}.
    public static CommandBarFlyout of(CommandBarItem... items) {
        return of(List.of(items));
    }

    /// Creates a flyout reactively bound to primary {@link UIAction}s (`null` denotes a separator).
    public static CommandBarFlyout ofActions(List<@Nullable UIAction> actions) {
        return new CommandBarFlyout(WidgetModifiers.EMPTY, List.of(),
                Objects.requireNonNull(actions, "actions"), List.of(), null);
    }

    @Override
    protected CommandBarFlyout withModifiers(WidgetModifiers next) {
        return new CommandBarFlyout(next, primary, primaryActions, secondary, secondaryActions);
    }

    /// Returns a copy replacing primary compact icon commands.
    public CommandBarFlyout primaryCommands(List<CommandBarItem> items) {
        return new CommandBarFlyout(modifiers, items, null, secondary, secondaryActions);
    }

    /// Returns a copy replacing primary compact icon commands.
    public CommandBarFlyout primaryCommands(CommandBarItem... items) {
        return primaryCommands(List.of(items));
    }

    /// Returns a copy replacing primary commands with live observable {@link UIAction}s.
    public CommandBarFlyout primaryActions(List<@Nullable UIAction> actions) {
        return new CommandBarFlyout(modifiers, List.of(),
                Objects.requireNonNull(actions, "actions"), secondary, secondaryActions);
    }

    /// Returns a copy replacing secondary overflow commands.
    public CommandBarFlyout secondaryCommands(List<CommandBarItem> items) {
        return new CommandBarFlyout(modifiers, primary, primaryActions, items, null);
    }

    /// Returns a copy replacing secondary overflow commands.
    public CommandBarFlyout secondaryCommands(CommandBarItem... items) {
        return secondaryCommands(List.of(items));
    }

    /// Returns a copy replacing secondary overflow commands with live observable {@link UIAction}s.
    public CommandBarFlyout secondaryActions(List<@Nullable UIAction> actions) {
        return new CommandBarFlyout(modifiers, primary, primaryActions, List.of(),
                Objects.requireNonNull(actions, "actions"));
    }

    @Override
    protected Widget createWidget() {
        var flyout = new CommandBarFlyoutWidget();
        if (primaryActions != null) flyout.primaryActions(primaryActions);
        else if (!primary.isEmpty()) flyout.primaryCommands(primary);
        if (secondaryActions != null) flyout.secondaryActions(secondaryActions);
        else if (!secondary.isEmpty()) flyout.secondaryCommands(secondary);
        return flyout;
    }
}
