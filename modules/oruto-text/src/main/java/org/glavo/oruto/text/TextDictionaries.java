package org.glavo.oruto.text;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.ServiceLoader;
import org.glavo.oruto.text.unicode.BuiltInComplexLineBreakProvider;
import org.glavo.oruto.text.unicode.ComplexLineBreakProvider;
import org.glavo.oruto.text.unicode.ComplexLineBreakServiceProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// AOT-friendly {@link ServiceLoader} registry for optional hyphenation and complex-script break dictionaries.
///
/// Falls back to the compact built-in {@link LiangHyphenator#ENGLISH} starter patterns for English
/// and {@link BuiltInComplexLineBreakProvider#INSTANCE} for complex scripts when no external pack is installed.
@NotNullByDefault
public final class TextDictionaries {
    /// Lazily cached hyphenation dictionary providers discovered via {@link ServiceLoader}.
    private static final class HyphenationHolder {
        /// Discovered providers ordered from highest priority to lowest.
        static final @Unmodifiable List<HyphenationDictionaryProvider> PROVIDERS =
                ServiceLoader.load(HyphenationDictionaryProvider.class).stream()
                        .map(ServiceLoader.Provider::get)
                        .sorted(Comparator.comparingInt(HyphenationDictionaryProvider::priority).reversed())
                        .toList();
    }

    /// Lazily cached complex-script line breaker resolved from {@link ServiceLoader}.
    private static final class ComplexBreakHolder {
        /// Highest-priority installed provider, or the built-in fallback.
        static final ComplexLineBreakProvider INSTANCE =
                ServiceLoader.load(ComplexLineBreakServiceProvider.class).stream()
                        .map(ServiceLoader.Provider::get)
                        .max(Comparator.comparingInt(ComplexLineBreakServiceProvider::priority))
                        .map(ComplexLineBreakServiceProvider::create)
                        .orElse(BuiltInComplexLineBreakProvider.INSTANCE);
    }

    /// Non-instantiable registry.
    private TextDictionaries() {}

    /// Resolves the highest-priority {@link HyphenationProvider} supporting {@code locale},
    /// falling back to {@link LiangHyphenator#ENGLISH} for English locales.
    public static @Nullable HyphenationProvider resolveHyphenator(Locale locale) {
        Objects.requireNonNull(locale, "locale");
        for (var provider : HyphenationHolder.PROVIDERS) {
            if (provider.supports(locale)) {
                return provider.create(locale);
            }
        }
        if ("en".equalsIgnoreCase(locale.getLanguage())) {
            return LiangHyphenator.ENGLISH;
        }
        return null;
    }

    /// Resolves the highest-priority {@link ComplexLineBreakProvider} on the module/class path,
    /// falling back to {@link BuiltInComplexLineBreakProvider#INSTANCE}.
    public static ComplexLineBreakProvider resolveComplexLineBreaker() {
        return ComplexBreakHolder.INSTANCE;
    }
}
