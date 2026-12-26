package org.glavo.oruto.text;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Resolves missing characters outside the fixed chain. May be called from any layout thread.
@FunctionalInterface
@SuppressWarnings("exports")
@NotNullByDefault
public interface DynamicFontFallback {
    /// Returns a covering font, or null when none is available.
    @Nullable FontEntry resolve(int codepoint, boolean preferColorEmoji);
}
