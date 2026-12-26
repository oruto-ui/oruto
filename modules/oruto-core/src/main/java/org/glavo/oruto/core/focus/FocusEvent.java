package org.glavo.oruto.core.focus;

import org.jetbrains.annotations.*;

/// The opposite endpoint is absent on entry or exit. IN and OUT bubble through the full route.
@NotNullByDefault
@SuppressWarnings("exports")
public record FocusEvent(FocusEventKind kind, FocusTarget target, @Nullable FocusTarget relatedTarget,
                         FocusOrigin origin) {}
