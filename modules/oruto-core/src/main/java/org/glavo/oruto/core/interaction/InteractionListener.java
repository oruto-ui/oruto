package org.glavo.oruto.core.interaction;

import org.jetbrains.annotations.NotNullByDefault;

/// Listener invoked synchronously on the UI writer thread for each emitted {@link Interaction}.
@FunctionalInterface
@NotNullByDefault
public interface InteractionListener {
    /// Processes a single interaction event in emission order.
    void onInteraction(Interaction interaction);
}
