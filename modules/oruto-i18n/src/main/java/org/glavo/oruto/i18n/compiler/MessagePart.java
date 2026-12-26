package org.glavo.oruto.i18n.compiler;

import org.jetbrains.annotations.*;
import java.util.List;
import java.util.Map;

/// Parsed expressions with formatting options resolved at compile time.
@NotNullByDefault
@SuppressWarnings("exports")
public sealed interface MessagePart {
    /// Verbatim text.
    @NotNullByDefault
    record Literal(String text) implements MessagePart {}

    /// Parameter reference, optionally formatted and isolated.
    @NotNullByDefault
    record Variable(String name, String format, @Unmodifiable Map<String, String> options,
                    boolean isolate) implements MessagePart {
        /// Takes an immutable option snapshot.
        public Variable { options = Map.copyOf(options); }
    }

    /// A branch key and its recursively compiled pattern.
    @NotNullByDefault
    record Variant(String key, boolean fallback, @Unmodifiable List<MessagePart> parts) {
        /// Snapshots the branch body.
        public Variant { parts = List.copyOf(parts); }
    }

    /// Numeric (exact and category) or string selector.
    @NotNullByDefault
    record Select(Variable selector, boolean numeric, boolean ordinal,
                  @Unmodifiable List<Variant> variants) implements MessagePart {
        /// Preserves declaration order.
        public Select { variants = List.copyOf(variants); }
    }
}
