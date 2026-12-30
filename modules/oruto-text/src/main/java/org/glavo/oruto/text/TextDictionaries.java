package org.glavo.oruto.text;

import java.util.Comparator;
import java.util.Locale;
import java.util.Objects;
import java.util.ServiceLoader;
import org.glavo.oruto.text.unicode.BuiltInComplexLineBreakProvider;
import org.glavo.oruto.text.unicode.ComplexLineBreakProvider;
import org.glavo.oruto.text.unicode.ComplexLineBreakServiceProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// AOT-friendly {@link ServiceLoader} registry for optional hyphenation and complex-script break dictionaries.
///
/// Falls back to the compact built-in {@link LiangHyphenator#ENGLISH} starter patterns for English
/// and {@link BuiltInComplexLineBreakProvider#INSTANCE} for complex scripts when no external pack is installed.
@NotNullByDefault
public final class TextDictionaries {
    /// Non-instantiable registry.
    private TextDictionaries() {}

    /// Resolves the highest-priority {@link HyphenationProvider} supporting {@code locale},
    /// falling back to {@link LiangHyphenator#ENGLISH} for English locales.
    public static @Nullable HyphenationProvider resolveHyphenator(Locale locale) {
        Objects.requireNonNull(locale, "locale");
        @Nullable HyphenationDictionaryProvider best = null;
        for (var provider : ServiceLoader.load(HyphenationDictionaryProvider.class)) {
            if (provider.supports(locale)) {
                if (best == null || provider.priority() > best.priority()) {
                    best = provider;
                }
            }
        }
        if (best != null) {
            return best.create(locale);
        }
        if ("en".equalsIgnoreCase(locale.getLanguage())) {
            return LiangHyphenator.ENGLISH;
        }
        return null;
    }

    /// Resolves the highest-priority {@link ComplexLineBreakProvider} on the module/class path,
    /// falling back to {@link BuiltInComplexLineBreakProvider#INSTANCE}.
    public static ComplexLineBreakProvider resolveComplexLineBreaker() {
        return ServiceLoader.load(ComplexLineBreakServiceProvider.class).stream()
                .map(ServiceLoader.Provider::get)
                .max(Comparator.comparingInt(ComplexLineBreakServiceProvider::priority))
                .map(ComplexLineBreakServiceProvider::create)
                .orElse(BuiltInComplexLineBreakProvider.INSTANCE);
    }
}
