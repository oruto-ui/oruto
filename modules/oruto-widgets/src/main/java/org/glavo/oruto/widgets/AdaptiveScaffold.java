package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link AdaptiveScaffoldWidget}.
@NotNullByDefault
public final class AdaptiveScaffold extends AbstractWidgetSpec<AdaptiveScaffold> {
    /// Navigation destinations.
    private final @Unmodifiable List<AdaptiveDestination> destinations;
    /// Selected destination identifier signal.
    private final ReadableSignal<String> selectedId;
    /// Selection change callback.
    private final Consumer<String> onSelect;
    /// Body content supplier returning a reusable {@link WidgetSpec}.
    private final Supplier<? extends WidgetSpec> bodyBuilder;

    /// Full immutable constructor.
    private AdaptiveScaffold(
            WidgetModifiers modifiers,
            List<AdaptiveDestination> destinations,
            ReadableSignal<String> selectedId,
            Consumer<String> onSelect,
            Supplier<? extends WidgetSpec> bodyBuilder
    ) {
        super(modifiers);
        this.destinations = List.copyOf(Objects.requireNonNull(destinations, "destinations"));
        this.selectedId = Objects.requireNonNull(selectedId, "selectedId");
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        this.bodyBuilder = Objects.requireNonNull(bodyBuilder, "bodyBuilder");
    }

    /// Creates a controlled adaptive scaffold.
    public static AdaptiveScaffold controlled(
            List<AdaptiveDestination> destinations,
            ReadableSignal<String> selectedId,
            Consumer<String> onSelect,
            Supplier<? extends WidgetSpec> bodyBuilder
    ) {
        return new AdaptiveScaffold(WidgetModifiers.EMPTY, destinations, selectedId, onSelect, bodyBuilder);
    }

    @Override
    protected AdaptiveScaffold withModifiers(WidgetModifiers next) {
        return new AdaptiveScaffold(next, destinations, selectedId, onSelect, bodyBuilder);
    }

    @Override
    protected Widget createWidget() {
        return AdaptiveScaffoldWidget.controlled(destinations, selectedId, onSelect,
                () -> bodyBuilder.get().materialize());
    }
}
