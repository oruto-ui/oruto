package org.glavo.oruto.i18n.compiler;

import org.jetbrains.annotations.*;
import java.util.*;

/// One definition with source location and ordered inferred signature.
@NotNullByDefault
@SuppressWarnings("exports")
public record MessageEntry(String id, @Unmodifiable List<MessagePart> parts,
                           @Unmodifiable Map<String, ParamType> parameters, String file, int line, int column) {
    /// Freezes the expression tree and signature.
    public MessageEntry {
        parts = List.copyOf(parts);
        parameters = Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
    }

    /// Reports a contract violation at this definition.
    I18nCompileException error(String message) { return new I18nCompileException(file, line, column, message); }
}
