package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Declarative Material Design 3 navigation rail spec backed by {@link M3NavigationRailWidget}.
@NotNullByDefault
public final class M3NavigationRail extends AbstractWidgetSpec<M3NavigationRail> {
    /// Ordered destinations.
    private final @Unmodifiable List<M3NavigationItem> items;
    /// Active destination ID signal.
    private final ReadableSignal<String> selectedId;
    /// Selection callback.
    private final Consumer<String> onSelect;
    /// Optional header spec.
    private final @Nullable WidgetSpec header;
    /// Optional label visibility behavior.
    private final @Nullable M3NavigationRailWidget.LabelBehavior labelBehavior;
    /// Optional group alignment.
    private final @Nullable M3NavigationRailWidget.GroupAlignment groupAlignment;
    /// Optional trailing divider toggle.
    private final @Nullable Boolean showDivider;

    private M3NavigationRail(WidgetModifiers modifiers, List<M3NavigationItem> items,
                             ReadableSignal<String> selectedId, Consumer<String> onSelect,
                             @Nullable WidgetSpec header,
                             @Nullable M3NavigationRailWidget.LabelBehavior labelBehavior,
                             @Nullable M3NavigationRailWidget.GroupAlignment groupAlignment,
                             @Nullable Boolean showDivider) {
        super(modifiers);
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
        this.selectedId = Objects.requireNonNull(selectedId, "selectedId");
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        this.header = header;
        this.labelBehavior = labelBehavior;
        this.groupAlignment = groupAlignment;
        this.showDivider = showDivider;
    }

    /// Creates a controlled Material 3 navigation rail spec.
    public static M3NavigationRail controlled(List<M3NavigationItem> items,
                                              ReadableSignal<String> selectedId,
                                              Consumer<String> onSelect) {
        return new M3NavigationRail(WidgetModifiers.EMPTY, items, selectedId, onSelect, null, null, null, null);
    }

    /// Returns a copy setting an optional header slot.
    public M3NavigationRail header(@Nullable WidgetSpec spec) {
        return new M3NavigationRail(modifiers, items, selectedId, onSelect, spec, labelBehavior, groupAlignment, showDivider);
    }

    /// Returns a copy configuring label visibility.
    public M3NavigationRail labelBehavior(M3NavigationRailWidget.LabelBehavior value) {
        return new M3NavigationRail(modifiers, items, selectedId, onSelect, header,
                Objects.requireNonNull(value, "value"), groupAlignment, showDivider);
    }

    /// Returns a copy configuring group alignment.
    public M3NavigationRail groupAlignment(M3NavigationRailWidget.GroupAlignment value) {
        return new M3NavigationRail(modifiers, items, selectedId, onSelect, header, labelBehavior,
                Objects.requireNonNull(value, "value"), showDivider);
    }

    /// Returns a copy showing or hiding the trailing divider.
    public M3NavigationRail showDivider(boolean value) {
        return new M3NavigationRail(modifiers, items, selectedId, onSelect, header, labelBehavior, groupAlignment, value);
    }

    @Override
    protected M3NavigationRail withModifiers(WidgetModifiers next) {
        return new M3NavigationRail(next, items, selectedId, onSelect, header, labelBehavior, groupAlignment, showDivider);
    }

    @Override
    protected Widget createWidget() {
        var rail = M3NavigationRailWidget.controlled(items, selectedId, onSelect);
        if (header != null) rail.header(header.materialize());
        if (labelBehavior != null) rail.labelBehavior(labelBehavior);
        if (groupAlignment != null) rail.groupAlignment(groupAlignment);
        if (showDivider != null) rail.showDivider(showDivider);
        return rail;
    }
}
