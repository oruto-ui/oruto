package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.CommandBarItem;
import org.glavo.oruto.widgets.UIAction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link M3ToolbarWidget}.
@NotNullByDefault
public final class M3Toolbar extends AbstractWidgetSpec<M3Toolbar> {
    /// Toolbar layout mode.
    private final M3ToolbarStyle style;
    /// Toolbar color scheme.
    private final M3ToolbarColor colorStyle;
    /// Primary command descriptors.
    private final @Unmodifiable List<CommandBarItem> items;
    /// Optional live observable primary actions (`null` = separator).
    private final @Nullable @Unmodifiable List<@Nullable UIAction> actions;
    /// Optional custom widget slots.
    private final @Unmodifiable List<WidgetSpec> customSlots;
    /// Secondary overflow commands.
    private final @Unmodifiable List<CommandBarItem> secondary;
    /// Optional paired FAB spec.
    private final @Nullable WidgetSpec fab;
    /// Optional reactive expanded visibility toggle.
    private final @Nullable ReadableBooleanSignal expanded;

    private M3Toolbar(WidgetModifiers modifiers, M3ToolbarStyle style, M3ToolbarColor colorStyle,
                      @Unmodifiable List<CommandBarItem> items,
                      @Nullable @Unmodifiable List<@Nullable UIAction> actions,
                      @Unmodifiable List<WidgetSpec> customSlots,
                      @Unmodifiable List<CommandBarItem> secondary,
                      @Nullable WidgetSpec fab,
                      @Nullable ReadableBooleanSignal expanded) {
        super(modifiers);
        this.style = Objects.requireNonNull(style, "style");
        this.colorStyle = Objects.requireNonNull(colorStyle, "colorStyle");
        this.items = items;
        this.actions = actions;
        this.customSlots = customSlots;
        this.secondary = secondary;
        this.fab = fab;
        this.expanded = expanded;
    }

    /// Creates a docked `64dp` full-width MD3 toolbar spec.
    public static M3Toolbar docked(List<CommandBarItem> items) {
        return new M3Toolbar(WidgetModifiers.EMPTY, M3ToolbarStyle.DOCKED, M3ToolbarColor.STANDARD,
                List.copyOf(Objects.requireNonNull(items, "items")), null, List.of(), List.of(), null, null);
    }

    /// Creates a horizontal floating pill MD3 toolbar spec.
    public static M3Toolbar floating(List<CommandBarItem> items) {
        return new M3Toolbar(WidgetModifiers.EMPTY, M3ToolbarStyle.FLOATING_HORIZONTAL, M3ToolbarColor.STANDARD,
                List.copyOf(Objects.requireNonNull(items, "items")), null, List.of(), List.of(), null, null);
    }

    /// Creates a vertical floating pill MD3 toolbar spec.
    public static M3Toolbar floatingVertical(List<CommandBarItem> items) {
        return new M3Toolbar(WidgetModifiers.EMPTY, M3ToolbarStyle.FLOATING_VERTICAL, M3ToolbarColor.STANDARD,
                List.copyOf(Objects.requireNonNull(items, "items")), null, List.of(), List.of(), null, null);
    }

    /// Creates an MD3 toolbar spec from live observable {@link UIAction}s (`null` denotes a separator).
    public static M3Toolbar fromActions(List<@Nullable UIAction> actions) {
        Objects.requireNonNull(actions, "actions");
        return new M3Toolbar(WidgetModifiers.EMPTY, M3ToolbarStyle.DOCKED, M3ToolbarColor.STANDARD,
                List.of(), Collections.unmodifiableList(new ArrayList<>(actions)), List.of(), List.of(), null, null);
    }

    /// Alias matching {@code CommandBar.ofActions} / {@code CommandPalette.ofActions} / {@code Menu.ofActions}.
    public static M3Toolbar ofActions(List<@Nullable UIAction> actions) {
        return fromActions(actions);
    }

    /// Creates an MD3 toolbar spec hosting arbitrary custom widget slots.
    public static M3Toolbar ofSlots(List<? extends WidgetSpec> slots) {
        return new M3Toolbar(WidgetModifiers.EMPTY, M3ToolbarStyle.FLOATING_HORIZONTAL, M3ToolbarColor.STANDARD,
                List.of(), null, List.copyOf(Objects.requireNonNull(slots, "slots")), List.of(), null, null);
    }

    /// Returns a copy changing the layout style.
    public M3Toolbar style(M3ToolbarStyle value) {
        return new M3Toolbar(modifiers, Objects.requireNonNull(value, "value"), colorStyle,
                items, actions, customSlots, secondary, fab, expanded);
    }

    /// Returns a copy selecting {@link M3ToolbarColor#STANDARD} or {@link M3ToolbarColor#VIBRANT}.
    public M3Toolbar colorStyle(M3ToolbarColor value) {
        return new M3Toolbar(modifiers, style, Objects.requireNonNull(value, "value"),
                items, actions, customSlots, secondary, fab, expanded);
    }

    /// Returns a copy setting secondary overflow menu commands.
    public M3Toolbar secondaryCommands(List<CommandBarItem> values) {
        return new M3Toolbar(modifiers, style, colorStyle, items, actions, customSlots,
                List.copyOf(Objects.requireNonNull(values, "values")), fab, expanded);
    }

    /// Returns a copy pairing an optional FAB adjacent to or inside the toolbar.
    public M3Toolbar fab(@Nullable WidgetSpec value) {
        return new M3Toolbar(modifiers, style, colorStyle, items, actions, customSlots, secondary, value, expanded);
    }

    /// Returns a copy binding reactive expanded/collapsed visibility.
    public M3Toolbar expanded(@Nullable ReadableBooleanSignal signal) {
        return new M3Toolbar(modifiers, style, colorStyle, items, actions, customSlots, secondary, fab, signal);
    }

    @Override
    protected M3Toolbar withModifiers(WidgetModifiers next) {
        return new M3Toolbar(next, style, colorStyle, items, actions, customSlots, secondary, fab, expanded);
    }

    @Override
    protected Widget createWidget() {
        var widget = new M3ToolbarWidget(style).colorStyle(colorStyle);
        if (!customSlots.isEmpty()) {
            widget.customSlots(customSlots.stream().map(WidgetSpec::materialize).toList());
        } else if (actions != null) {
            widget.primaryActions(actions);
        } else {
            widget.primaryCommands(items);
        }
        if (!secondary.isEmpty()) widget.secondaryCommands(secondary);
        if (fab != null) widget.fab(fab.materialize());
        if (expanded != null) widget.expanded(expanded);
        return widget;
    }
}
