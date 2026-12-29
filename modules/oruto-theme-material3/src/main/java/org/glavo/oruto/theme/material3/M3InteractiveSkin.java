package org.glavo.oruto.theme.material3;

import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.jetbrains.annotations.NotNullByDefault;

/// Mount-scoped interaction feedback for Material controls.
@NotNullByDefault
abstract class M3InteractiveSkin<C extends Control<?, ?>> implements ControlSkin<C> {
    /// State owned exclusively by this presentation.
    final M3Feedback feedback = new M3Feedback();

    /// Observes contacts without consuming them.
    @Override public void onPointer(C c, RoutedEventContext<PointerEvent> cx) {
        feedback.pointer(c, cx);
    }

    /// Stops transitions even if the control remains mounted.
    @Override public void uninstall(C c) { feedback.detach(); }
}
