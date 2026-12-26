package org.glavo.oruto.i18n.compiler;

import org.jetbrains.annotations.*;
import java.util.*;

/// Parsed messages in declaration order. Terms are already expanded.
@NotNullByDefault
@SuppressWarnings("exports")
public record MessageCatalog(String file, @Unmodifiable Map<String, MessageEntry> entries) {
    /// Copies the definitions without reordering.
    public MessageCatalog { entries = Collections.unmodifiableMap(new LinkedHashMap<>(entries)); }
}
