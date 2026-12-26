package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// How a painted region participates in front-to-back input traversal.
@SuppressWarnings("exports")
@NotNullByDefault
public enum HitTestPolicy {
    /// Consumes the hit even without a handler.
    OPAQUE,
    /// Participates while permitting lower painted targets.
    TRANSLUCENT,
    /// Only descendants can intercept input.
    PASSTHROUGH,
    /// Intercepts underlying targets and their expanded touch regions.
    MODAL_BARRIER
}
