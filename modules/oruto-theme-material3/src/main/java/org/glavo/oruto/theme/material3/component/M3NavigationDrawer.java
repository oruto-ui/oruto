package org.glavo.oruto.theme.material3.component;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Declarative Material Design 3 navigation drawer spec backed by {@link M3NavigationDrawerWidget}.
@NotNullByDefault
public final class M3NavigationDrawer extends AbstractWidgetSpec<M3NavigationDrawer> {
    /// Presentation mode.
    private final M3NavigationDrawerWidget.Mode mode;
    /// Ordered navigation items.
    private final @Unmodifiable List<M3NavigationItem> items;
    /// Active destination ID signal.
    private final ReadableSignal<String> selectedId;
    /// Selection callback.
    private final Consumer<String> onSelect;
    /// Modal open flag.
    private final ReadableBooleanSignal open;
    /// Modal dismiss callback.
    private final Runnable onDismiss;
    /// Optional header widget spec.
    private final @Nullable WidgetSpec header;
    /// Optional drawer width override in dp.
    private final @Nullable Float width;
    /// Optional section headers keyed by destination index.
    private final @Unmodifiable Map<Integer, String> sectionHeaders;
    /// Optional destination indices preceded by a hairline divider.
    private final @Unmodifiable Set<Integer> dividers;

    private M3NavigationDrawer(WidgetModifiers modifiers, M3NavigationDrawerWidget.Mode mode,
                               List<M3NavigationItem> items, ReadableSignal<String> selectedId,
                               Consumer<String> onSelect, ReadableBooleanSignal open,
                               Runnable onDismiss, @Nullable WidgetSpec header,
                               @Nullable Float width, Map<Integer, String> sectionHeaders,
                               Set<Integer> dividers) {
        super(modifiers);
        this.mode = Objects.requireNonNull(mode, "mode");
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
        this.selectedId = Objects.requireNonNull(selectedId, "selectedId");
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        this.open = Objects.requireNonNull(open, "open");
        this.onDismiss = Objects.requireNonNull(onDismiss, "onDismiss");
        this.header = header;
        this.width = width;
        this.sectionHeaders = Map.copyOf(sectionHeaders);
        this.dividers = Set.copyOf(dividers);
    }

    /// Creates a standard permanent navigation drawer spec.
    public static M3NavigationDrawer standard(List<M3NavigationItem> items,
                                              ReadableSignal<String> selectedId,
                                              Consumer<String> onSelect) {
        return new M3NavigationDrawer(WidgetModifiers.EMPTY, M3NavigationDrawerWidget.Mode.STANDARD,
                items, selectedId, onSelect, Signal.ofBoolean(true), () -> {}, null, null, Map.of(), Set.of());
    }

    /// Creates a modal navigation drawer spec controlled by {@code open}.
    public static M3NavigationDrawer modal(List<M3NavigationItem> items,
                                           ReadableSignal<String> selectedId,
                                           Consumer<String> onSelect,
                                           ReadableBooleanSignal open,
                                           Runnable onDismiss) {
        return new M3NavigationDrawer(WidgetModifiers.EMPTY, M3NavigationDrawerWidget.Mode.MODAL,
                items, selectedId, onSelect, open, onDismiss, null, null, Map.of(), Set.of());
    }

    /// Returns a copy setting an optional header slot.
    public M3NavigationDrawer header(@Nullable WidgetSpec spec) {
        return new M3NavigationDrawer(modifiers, mode, items, selectedId, onSelect, open, onDismiss,
                spec, width, sectionHeaders, dividers);
    }

    /// Returns a copy overriding the drawer width in dp.
    public M3NavigationDrawer width(float dp) {
        return new M3NavigationDrawer(modifiers, mode, items, selectedId, onSelect, open, onDismiss,
                header, dp, sectionHeaders, dividers);
    }

    /// Returns a copy inserting a `titleSmall` section header before {@code beforeIndex}.
    public M3NavigationDrawer sectionHeader(int beforeIndex, String title) {
        var next = new LinkedHashMap<>(sectionHeaders);
        next.put(beforeIndex, Objects.requireNonNull(title, "title"));
        return new M3NavigationDrawer(modifiers, mode, items, selectedId, onSelect, open, onDismiss,
                header, width, next, dividers);
    }

    /// Returns a copy inserting a horizontal divider before {@code beforeIndex}.
    public M3NavigationDrawer dividerBefore(int beforeIndex) {
        var next = new LinkedHashSet<>(dividers);
        next.add(beforeIndex);
        return new M3NavigationDrawer(modifiers, mode, items, selectedId, onSelect, open, onDismiss,
                header, width, sectionHeaders, next);
    }

    @Override
    protected M3NavigationDrawer withModifiers(WidgetModifiers next) {
        return new M3NavigationDrawer(next, mode, items, selectedId, onSelect, open, onDismiss,
                header, width, sectionHeaders, dividers);
    }

    @Override
    protected Widget createWidget() {
        var drawer = new M3NavigationDrawerWidget(mode, items, selectedId, onSelect, open, onDismiss);
        if (header != null) drawer.header(header.materialize());
        if (width != null) drawer.width(width);
        sectionHeaders.forEach(drawer::sectionHeader);
        dividers.forEach(drawer::dividerBefore);
        return drawer;
    }
}
