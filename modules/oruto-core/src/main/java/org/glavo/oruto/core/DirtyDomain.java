package org.glavo.oruto.core;

import org.jetbrains.annotations.NotNullByDefault;

/// Independent reasons for a logical commit.
@SuppressWarnings("exports")
@NotNullByDefault
public enum DirtyDomain {
    /// Reactive effects or active tickers.
    REACTIVE,
    /// A pending subtree change.
    STRUCTURE,
    /// A changed binding or pseudo-state.
    STYLE,
    /// A geometry dependency.
    LAYOUT,
    /// A visual dependency.
    PAINT,
    /// An accessibility dependency.
    SEMANTICS;

    /// Single bit usable in dirty masks.
    public int mask() {
        return 1 << ordinal();
    }

    /// Combines multiple domains.
    public static int maskOf(DirtyDomain... domains) {
        int mask = 0;
        for (var domain : domains) mask |= domain.mask();
        return mask;
    }
}
