package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link M3FabMenuWidget}.
@NotNullByDefault
public final class M3FabMenu extends AbstractWidgetSpec<M3FabMenu> {
    /// Optional controlled expanded state signal.
    private final @Nullable ReadableBooleanSignal expanded;
    /// Optional controlled expansion change listener.
    private final @Nullable Consumer<Boolean> onExpandedChange;
    /// Primary collapsed toggle icon spec.
    private final WidgetSpec icon;
    /// Accessible toggle FAB name.
    private final String toggleName;
    /// Ordered floating menu item descriptors.
    private final @Unmodifiable List<M3FabMenuItem> items;
    /// Collapsed FAB color tone.
    private final M3FabColorTone tone;
    /// Anchor FAB size tier.
    private final M3FabSize fabSize;
    /// Optional custom close icon spec.
    private final @Nullable WidgetSpec closeIcon;
    /// Whether to display a subtle scrim behind expanded items.
    private final boolean scrim;

    private M3FabMenu(WidgetModifiers modifiers,
                      @Nullable ReadableBooleanSignal expanded,
                      @Nullable Consumer<Boolean> onExpandedChange,
                      WidgetSpec icon, String toggleName,
                      @Unmodifiable List<M3FabMenuItem> items,
                      M3FabColorTone tone, M3FabSize fabSize,
                      @Nullable WidgetSpec closeIcon, boolean scrim) {
        super(modifiers);
        this.expanded = expanded;
        this.onExpandedChange = onExpandedChange;
        this.icon = Objects.requireNonNull(icon, "icon");
        this.toggleName = Objects.requireNonNull(toggleName, "toggleName");
        this.items = items;
        this.tone = Objects.requireNonNull(tone, "tone");
        this.fabSize = Objects.requireNonNull(fabSize, "fabSize");
        this.closeIcon = closeIcon;
        this.scrim = scrim;
    }

    /// Creates an uncontrolled M3 Expressive FAB Menu spec.
    public static M3FabMenu of(WidgetSpec icon, String toggleName, List<M3FabMenuItem> items) {
        return new M3FabMenu(WidgetModifiers.EMPTY, null, null, icon, toggleName,
                List.copyOf(Objects.requireNonNull(items, "items")),
                M3FabColorTone.PRIMARY_CONTAINER, M3FabSize.REGULAR, null, false);
    }

    /// Creates a controlled M3 Expressive FAB Menu spec.
    public static M3FabMenu controlled(ReadableBooleanSignal expanded, Consumer<Boolean> onExpandedChange,
                                       WidgetSpec icon, String toggleName, List<M3FabMenuItem> items) {
        return new M3FabMenu(WidgetModifiers.EMPTY,
                Objects.requireNonNull(expanded, "expanded"),
                Objects.requireNonNull(onExpandedChange, "onExpandedChange"),
                icon, toggleName, List.copyOf(Objects.requireNonNull(items, "items")),
                M3FabColorTone.PRIMARY_CONTAINER, M3FabSize.REGULAR, null, false);
    }

    /// Returns a copy selecting the collapsed FAB tone.
    public M3FabMenu tone(M3FabColorTone value) {
        return new M3FabMenu(modifiers, expanded, onExpandedChange, icon, toggleName, items,
                Objects.requireNonNull(value, "value"), fabSize, closeIcon, scrim);
    }

    /// Returns a copy selecting the anchor FAB size tier.
    public M3FabMenu size(M3FabSize value) {
        return new M3FabMenu(modifiers, expanded, onExpandedChange, icon, toggleName, items,
                tone, Objects.requireNonNull(value, "value"), closeIcon, scrim);
    }

    /// Returns a copy providing a custom close icon spec.
    public M3FabMenu closeIcon(@Nullable WidgetSpec value) {
        return new M3FabMenu(modifiers, expanded, onExpandedChange, icon, toggleName, items,
                tone, fabSize, value, scrim);
    }

    /// Returns a copy enabling or disabling a subtle backdrop scrim when expanded.
    public M3FabMenu scrim(boolean value) {
        return new M3FabMenu(modifiers, expanded, onExpandedChange, icon, toggleName, items,
                tone, fabSize, closeIcon, value);
    }

    @Override
    protected M3FabMenu withModifiers(WidgetModifiers next) {
        return new M3FabMenu(next, expanded, onExpandedChange, icon, toggleName, items,
                tone, fabSize, closeIcon, scrim);
    }

    @Override
    protected Widget createWidget() {
        ReadableBooleanSignal openSignal;
        Consumer<Boolean> handler;
        if (expanded != null && onExpandedChange != null) {
            openSignal = expanded;
            handler = onExpandedChange;
        } else {
            var local = Signal.ofBoolean(false);
            openSignal = local;
            handler = local::set;
        }
        var widget = new M3FabMenuWidget(openSignal, handler, icon.materialize(), toggleName, items)
                .tone(tone)
                .size(fabSize)
                .scrim(scrim);
        if (closeIcon != null) widget.closeIcon(closeIcon.materialize());
        return widget;
    }
}
