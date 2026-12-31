package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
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

    private M3NavigationDrawer(WidgetModifiers modifiers, M3NavigationDrawerWidget.Mode mode,
                               List<M3NavigationItem> items, ReadableSignal<String> selectedId,
                               Consumer<String> onSelect, ReadableBooleanSignal open,
                               Runnable onDismiss, @Nullable WidgetSpec header) {
        super(modifiers);
        this.mode = Objects.requireNonNull(mode, "mode");
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
        this.selectedId = Objects.requireNonNull(selectedId, "selectedId");
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        this.open = Objects.requireNonNull(open, "open");
        this.onDismiss = Objects.requireNonNull(onDismiss, "onDismiss");
        this.header = header;
    }

    /// Creates a standard permanent navigation drawer spec.
    public static M3NavigationDrawer standard(List<M3NavigationItem> items,
                                              ReadableSignal<String> selectedId,
                                              Consumer<String> onSelect) {
        return new M3NavigationDrawer(WidgetModifiers.EMPTY, M3NavigationDrawerWidget.Mode.STANDARD,
                items, selectedId, onSelect, Signal.ofBoolean(true), () -> {}, null);
    }

    /// Creates a modal navigation drawer spec controlled by {@code open}.
    public static M3NavigationDrawer modal(List<M3NavigationItem> items,
                                           ReadableSignal<String> selectedId,
                                           Consumer<String> onSelect,
                                           ReadableBooleanSignal open,
                                           Runnable onDismiss) {
        return new M3NavigationDrawer(WidgetModifiers.EMPTY, M3NavigationDrawerWidget.Mode.MODAL,
                items, selectedId, onSelect, open, onDismiss, null);
    }

    /// Returns a copy setting an optional header slot.
    public M3NavigationDrawer header(@Nullable WidgetSpec spec) {
        return new M3NavigationDrawer(modifiers, mode, items, selectedId, onSelect, open, onDismiss, spec);
    }

    @Override
    protected M3NavigationDrawer withModifiers(WidgetModifiers next) {
        return new M3NavigationDrawer(next, mode, items, selectedId, onSelect, open, onDismiss, header);
    }

    @Override
    protected Widget createWidget() {
        var drawer = new M3NavigationDrawerWidget(mode, items, selectedId, onSelect, open, onDismiss);
        if (header != null) drawer.header(header.materialize());
        return drawer;
    }
}
