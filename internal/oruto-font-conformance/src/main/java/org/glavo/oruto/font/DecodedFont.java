package org.glavo.oruto.font;

import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

/// Classpath-only access to the same SFNT or TTC storage used by Oruto.
@NotNullByDefault
public final class DecodedFont {
    /// No instances.
    private DecodedFont() {}

    /// Retains the decoded collection for native readers.
    public static MemorySegment bytes(FontCollection fonts) {
        return fonts.data();
    }
}
