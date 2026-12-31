package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Controls how unrevealed {@link Suspense} fallbacks are displayed inside a {@link SuspenseList}.
@NotNullByDefault
public enum SuspenseTailMode {
    /// Every unrevealed boundary displays its own fallback or placeholder normally.
    SHOWN,
    /// At most the next unrevealed boundary in reveal order displays its fallback; later unrevealed items collapse.
    COLLAPSED,
    /// Suppresses fallbacks on all unrevealed boundaries until they are permitted to reveal.
    HIDDEN
}
