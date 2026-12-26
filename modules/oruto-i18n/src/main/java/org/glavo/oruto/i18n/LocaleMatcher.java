package org.glavo.oruto.i18n;

import org.jetbrains.annotations.*;
import java.util.Collection;
import java.util.Locale;

/// BCP 47 lookup with script-preserving Chinese fallback.
@NotNullByDefault
@SuppressWarnings("exports")
public final class LocaleMatcher {
    private LocaleMatcher() {}

    /// Returns a supported locale, or the supplied fallback when no language matches.
    public static Locale resolve(Locale requested, @Unmodifiable Collection<Locale> supported, Locale fallback) {
        if (supported.contains(requested)) return requested;
        String lang = requested.getLanguage();
        if (lang.isEmpty()) return fallback;
        String script = scriptOf(requested);
        int best = 0;
        Locale match = fallback;
        for (Locale candidate : supported) {
            if (!candidate.getLanguage().equals(lang)) continue;
            boolean region = !requested.getCountry().isEmpty() && candidate.getCountry().equals(requested.getCountry());
            boolean same = scriptOf(candidate).equals(script);
            boolean generic = candidate.getScript().isEmpty() && candidate.getCountry().isEmpty();
            int rank;
            if (requested.stripExtensions().equals(candidate)) rank = 100;
            else if (!script.isEmpty() && same && region && !candidate.getScript().isEmpty()) rank = 90;
            else if (script.equals("Hant") && same && region) rank = 87;
            else if (script.equals("Hant") && same && candidate.getCountry().equals("TW")) rank = 85;
            else if (!script.isEmpty() && script.equals(candidate.getScript()) && candidate.getCountry().isEmpty()) rank = 80;
            else if (region && candidate.getScript().isEmpty() && !candidate.getCountry().isEmpty() && (same || scriptOf(candidate).isEmpty())) rank = 70;
            else if (generic) rank = 60;
            else if (same) rank = 50;
            else if (script.isEmpty() || scriptOf(candidate).isEmpty()) rank = 10;
            else continue;
            if (rank > best) { best = rank; match = candidate; }
        }
        return match;
    }

    /// Infers Chinese script only where the region is unambiguous.
    private static String scriptOf(Locale locale) {
        if (!locale.getScript().isEmpty() || !locale.getLanguage().equals("zh")) return locale.getScript();
        return switch (locale.getCountry()) {
            case "HK", "MO", "TW" -> "Hant";
            case "CN", "SG" -> "Hans";
            default -> "";
        };
    }

    /// Explicit scripts take precedence over language defaults.
    public static boolean isRightToLeft(Locale locale) {
        if (!locale.getScript().isEmpty()) return switch (locale.getScript()) {
            case "Arab", "Hebr", "Syrc", "Thaa", "Adlm", "Nkoo", "Rohg", "Samr", "Mand", "Yezi" -> true;
            default -> false;
        };
        return switch (locale.getLanguage()) {
            case "ar", "he", "iw", "fa", "ur", "dv", "ps", "yi", "ji", "ug", "sd", "ckb" -> true;
            default -> false;
        };
    }
}
