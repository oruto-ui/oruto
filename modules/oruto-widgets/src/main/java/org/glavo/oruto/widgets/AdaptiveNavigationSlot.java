package org.glavo.oruto.widgets;
import org.glavo.oruto.theme.AdaptiveNavigationMode;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Navigation state and actions supplied to the active mode's custom content.
/// Selecting an enabled destination also closes an open drawer.
@NotNullByDefault
public record AdaptiveNavigationSlot(AdaptiveNavigationMode mode, @Unmodifiable List<AdaptiveDestination> destinations,
                                     ReadableSignal<String> selectedId, Consumer<String> onSelect,
                                     Runnable openDrawer, Runnable closeDrawer) {
    /// Takes a snapshot of the destination order.
    public AdaptiveNavigationSlot {
        Objects.requireNonNull(mode);
        destinations = List.copyOf(destinations);
        Objects.requireNonNull(selectedId);
        Objects.requireNonNull(onSelect);
        Objects.requireNonNull(openDrawer);
        Objects.requireNonNull(closeDrawer);
    }
}
