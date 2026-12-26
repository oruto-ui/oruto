package org.glavo.oruto.i18n;

import org.jetbrains.annotations.*;
/// First-strong bidirectional isolation for interpolations.
@NotNullByDefault
@SuppressWarnings("exports")
public final class BidiIsolate {
    private BidiIsolate() {}

    /// Encloses the value between FSI and PDI.
    public static String wrap(String value) { return "\u2068" + value + "\u2069"; }

    /// Appends without allocating an intermediate wrapped string.
    public static void append(StringBuilder out, String value, boolean isolate) {
        if (isolate) out.append('\u2068');
        out.append(value);
        if (isolate) out.append('\u2069');
    }
}
