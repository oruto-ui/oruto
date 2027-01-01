package org.glavo.oruto.core.interaction;

import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Theme-neutral visual feedback factory attached on demand to a {@link Widget} and {@link InteractionSource}.
@FunctionalInterface
@NotNullByDefault
public interface Indication {
    /// No-op indication producing no visual overlays or ticker registrations.
    Indication NONE = (_, _) -> IndicationInstance.NOOP;

    /// Attaches a mount-scoped visual feedback presenter observing {@code source} on behalf of {@code owner}.
    IndicationInstance attach(Widget owner, InteractionSource source);
}
