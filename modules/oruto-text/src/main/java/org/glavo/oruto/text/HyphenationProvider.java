package org.glavo.oruto.text;

import org.jetbrains.annotations.*;
import java.util.Locale;

/// Supplies possible UTF-16 break offsets relative to a single word.
@SuppressWarnings("exports")
@FunctionalInterface
@NotNullByDefault
public interface HyphenationProvider {
    /// The layout engine discards offsets inside grapheme clusters.
    int @Unmodifiable [] hyphenationPoints(CharSequence word, Locale locale);
}
