package org.glavo.oruto.text;

import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;

/// {@link java.util.ServiceLoader} SPI for pluggable locale-specific hyphenation dictionaries.
@NotNullByDefault
public interface HyphenationDictionaryProvider {
    /// Returns whether this provider supplies hyphenation patterns for {@code locale}.
    boolean supports(Locale locale);

    /// Selection priority when multiple providers support the same locale (higher wins).
    default int priority() {
        return 0;
    }

    /// Creates or returns a reusable {@link HyphenationProvider} for {@code locale}.
    HyphenationProvider create(Locale locale);
}
