package org.glavo.oruto.core.control;

import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Default interactions invoked only after routing has allowed a control action.
@NotNullByDefault
public interface ControlBehavior<C extends Control<?, ?>> {
    /// Handles a pointer default action.
    default void pointer(C control, RoutedEventContext<PointerEvent> cx) {}

    /// Handles a keyboard default action.
    default void key(C control, RoutedEventContext<KeyEvent> cx) {}

    /// Performs an authorized semantic action and reports support.
    default boolean perform(C control, @Nullable PartId part, SemanticAction action, @Nullable Object argument) {
        return false;
    }

    /// Returns the shared immutable default {@link InputMap} for this control, or {@code null}.
    default @Nullable InputMap<C> defaultInputMap() {
        return null;
    }

    /// Returns a shared immutable platform/editor preset {@link InputMap} for {@code preset}, or {@code null}.
    default @Nullable InputMap<C> presetInputMap(KeymapPreset preset) {
        return null;
    }
}
