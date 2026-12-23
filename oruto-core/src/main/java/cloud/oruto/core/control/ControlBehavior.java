package cloud.oruto.core.control;

import cloud.oruto.core.input.KeyEvent;
import cloud.oruto.core.input.PointerEvent;
import cloud.oruto.core.input.RoutedEventContext;
import cloud.oruto.core.semantics.SemanticAction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Default interactions invoked only after routing has allowed a control action.
@SuppressWarnings("exports")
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
}
