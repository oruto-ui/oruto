package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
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
    /// Ordered destinations and optional section headings.
    private final @Unmodifiable List<M3NavigationItem> items;
    /// Active destination ID signal.
    private final ReadableSignal<String> selectedId;
    /// Selection callback.
    private final Consumer<String> onSelect;
    /// Optional header spec.
    private final @Nullable WidgetSpec header;
    /// Optional label visibility behavior.
    private final @Nullable M3NavigationLabelBehavior labelBehavior;
    /// Optional group alignment.
    private final @Nullable M3NavigationGroupAlignment groupAlignment;
    /// Optional trailing divider toggle.
    private final @Nullable Boolean showDivider;
    /// Optional external expanded signal.
    private final @Nullable ReadableBooleanSignal expandedSignal;
    /// Optional initial expanded flag when uncontrolled.
    private final @Nullable Boolean expandedValue;
    /// Optional expanded rail width in dp (clamped to `[220, 360]`).
    private final @Nullable Float expandedWidth;
    /// Optional expand/collapse toggle callback.
    private final @Nullable Runnable onToggleExpanded;
    /// Optional built-in menu toggle button flag.
    private final @Nullable Boolean showExpandToggle;

    private M3NavigationRail(WidgetModifiers modifiers, List<M3NavigationItem> items,
                             ReadableSignal<String> selectedId, Consumer<String> onSelect,
                             @Nullable WidgetSpec header,
                             @Nullable M3NavigationLabelBehavior labelBehavior,
                             @Nullable M3NavigationGroupAlignment groupAlignment,
                             @Nullable Boolean showDivider,
                             @Nullable ReadableBooleanSignal expandedSignal,
                             @Nullable Boolean expandedValue,
                             @Nullable Float expandedWidth,
                             @Nullable Runnable onToggleExpanded,
                             @Nullable Boolean showExpandToggle) {
        super(modifiers);
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
        this.selectedId = Objects.requireNonNull(selectedId, "selectedId");
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        this.header = header;
        this.labelBehavior = labelBehavior;
        this.groupAlignment = groupAlignment;
        this.showDivider = showDivider;
        this.expandedSignal = expandedSignal;
        this.expandedValue = expandedValue;
        this.expandedWidth = expandedWidth;
        this.onToggleExpanded = onToggleExpanded;
        this.showExpandToggle = showExpandToggle;
    }

    /// Creates a controlled Material 3 navigation rail spec.
    public static M3NavigationRail controlled(List<M3NavigationItem> items,
                                              ReadableSignal<String> selectedId,
                                              Consumer<String> onSelect) {
        return new M3NavigationRail(WidgetModifiers.EMPTY, items, selectedId, onSelect,
                null, null, null, null, null, null, null, null, null);
    }

    /// Returns a copy setting an optional header slot.
    public M3NavigationRail header(@Nullable WidgetSpec spec) {
        return new M3NavigationRail(modifiers, items, selectedId, onSelect, spec,
                labelBehavior, groupAlignment, showDivider, expandedSignal, expandedValue,
                expandedWidth, onToggleExpanded, showExpandToggle);
    }

    /// Returns a copy configuring label visibility.
    public M3NavigationRail labelBehavior(M3NavigationLabelBehavior value) {
        return new M3NavigationRail(modifiers, items, selectedId, onSelect, header,
                Objects.requireNonNull(value, "value"), groupAlignment, showDivider,
                expandedSignal, expandedValue, expandedWidth, onToggleExpanded, showExpandToggle);
    }

    /// Returns a copy configuring group alignment.
    public M3NavigationRail groupAlignment(M3NavigationGroupAlignment value) {
        return new M3NavigationRail(modifiers, items, selectedId, onSelect, header, labelBehavior,
                Objects.requireNonNull(value, "value"), showDivider,
                expandedSignal, expandedValue, expandedWidth, onToggleExpanded, showExpandToggle);
    }

    /// Returns a copy showing or hiding the trailing divider.
    public M3NavigationRail showDivider(boolean value) {
        return new M3NavigationRail(modifiers, items, selectedId, onSelect, header,
                labelBehavior, groupAlignment, value,
                expandedSignal, expandedValue, expandedWidth, onToggleExpanded, showExpandToggle);
    }

    /// Returns a copy binding the rail's expanded state to {@code signal}.
    public M3NavigationRail expanded(ReadableBooleanSignal signal) {
        return new M3NavigationRail(modifiers, items, selectedId, onSelect, header,
                labelBehavior, groupAlignment, showDivider,
                Objects.requireNonNull(signal, "signal"), null, expandedWidth, onToggleExpanded, showExpandToggle);
    }

    /// Returns a copy setting the initial expanded state when uncontrolled.
    public M3NavigationRail expanded(boolean value) {
        return new M3NavigationRail(modifiers, items, selectedId, onSelect, header,
                labelBehavior, groupAlignment, showDivider,
                null, value, expandedWidth, onToggleExpanded, showExpandToggle);
    }

    /// Returns a copy configuring expanded rail width in dp (clamped to `[220, 360]`).
    public M3NavigationRail expandedWidth(float width) {
        return new M3NavigationRail(modifiers, items, selectedId, onSelect, header,
                labelBehavior, groupAlignment, showDivider,
                expandedSignal, expandedValue, width, onToggleExpanded, showExpandToggle);
    }

    /// Returns a copy registering an expand/collapse toggle callback.
    public M3NavigationRail onToggleExpanded(@Nullable Runnable handler) {
        return new M3NavigationRail(modifiers, items, selectedId, onSelect, header,
                labelBehavior, groupAlignment, showDivider,
                expandedSignal, expandedValue, expandedWidth, handler, showExpandToggle);
    }

    /// Returns a copy enabling or disabling the built-in menu toggle button in the rail header.
    public M3NavigationRail showExpandToggle(boolean show) {
        return new M3NavigationRail(modifiers, items, selectedId, onSelect, header,
                labelBehavior, groupAlignment, showDivider,
                expandedSignal, expandedValue, expandedWidth, onToggleExpanded, show);
    }

    @Override
    protected M3NavigationRail withModifiers(WidgetModifiers next) {
        return new M3NavigationRail(next, items, selectedId, onSelect, header,
                labelBehavior, groupAlignment, showDivider,
                expandedSignal, expandedValue, expandedWidth, onToggleExpanded, showExpandToggle);
    }

    @Override
    protected Widget createWidget() {
        var rail = M3NavigationRailWidget.controlled(items, selectedId, onSelect);
        if (header != null) rail.header(header.materialize());
        if (labelBehavior != null) rail.labelBehavior(labelBehavior);
        if (groupAlignment != null) rail.groupAlignment(groupAlignment);
        if (showDivider != null) rail.showDivider(showDivider);
        if (expandedSignal != null) rail.expanded(expandedSignal);
        else if (expandedValue != null) rail.expanded(expandedValue);
        if (expandedWidth != null) rail.expandedWidth(expandedWidth);
        if (onToggleExpanded != null) rail.onToggleExpanded(onToggleExpanded);
        if (showExpandToggle != null) rail.showExpandToggle(showExpandToggle);
        return rail;
    }
}
