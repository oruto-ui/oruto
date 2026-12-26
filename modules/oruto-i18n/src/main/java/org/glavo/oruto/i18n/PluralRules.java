package org.glavo.oruto.i18n;

import org.jetbrains.annotations.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import static org.glavo.oruto.i18n.PluralCategory.*;

/// CLDR 48 cardinal and ordinal rules for ordinary (non-compact) numbers.
/// Mongolian uses the Studio single-form convention. See META-INF/LICENSE-CLDR.txt.
@NotNullByDefault
@SuppressWarnings("exports")
public final class PluralRules {
    private PluralRules() {}

    /// Selects the grammatical cardinal form without losing integer precision.
    public static PluralCategory selectCardinal(Locale locale, long value) {
        long n = absolute(value);
        return cardinal(language(locale), n, n, 0, 0, 0);
    }

    /// Preserves significant trailing decimal zeroes after rounding to the displayed precision.
    public static PluralCategory selectCardinal(Locale locale, double value, int visibleFractionDigits) {
        if (visibleFractionDigits < 0 || visibleFractionDigits > 340) throw new IllegalArgumentException("Invalid precision");
        if (!Double.isFinite(value)) return OTHER;
        var number = BigDecimal.valueOf(Math.abs(value)).setScale(visibleFractionDigits, RoundingMode.HALF_EVEN);
        long i = operand(number.setScale(0, RoundingMode.DOWN));
        var fraction = number.remainder(BigDecimal.ONE);
        long f = operand(fraction.movePointRight(visibleFractionDigits));
        long t = operand(fraction.movePointRight(fraction.stripTrailingZeros().scale()));
        return cardinal(language(locale), f == 0 ? i : -1, i, visibleFractionDigits, f, t);
    }

    /// Retains all CLDR modulus tests even outside the signed long range.
    private static long operand(BigDecimal number) {
        return number.compareTo(BigDecimal.valueOf(1_000_000)) < 0 ? number.longValue()
                : 1_000_000 + number.remainder(BigDecimal.valueOf(1_000_000)).longValue();
    }

    /// Preserves the final six digits of the unrepresentable positive magnitude.
    private static long absolute(long value) {
        return value == Long.MIN_VALUE ? 1_775_808 : Math.abs(value);
    }

    /// Resolves regional and script exceptions before language dispatch.
    private static String language(Locale locale) {
        String language = locale.getLanguage();
        if (language.equals("pt")) {
            return switch (locale.getCountry()) {
                case "PT", "AO", "CV", "GW", "MO", "MZ", "ST", "TL", "GQ" -> "pt-PT";
                default -> "pt";
            };
        }
        return language.equals("kok") && locale.getScript().equals("Latn") ? "kok-Latn" : language;
    }

    /// Generated from cldr-core/supplemental/plurals.json. A fractional n fails integer membership.
    private static PluralCategory cardinal(String language, long n, long i, int v, long f, long t) {
        int e = 0;
        switch (language) {
            case "af", "an", "asa", "az", "bal", "bem", "bez", "bg", "brx", "ce", "cgg", "chr", "ckb", "dv", "ee", "el", "eo", "eu", "fo", "fur", "gsw", "ha", "haw", "hu", "jgo", "jmc", "ka", "kaj", "kcg", "kk", "kkj", "kl", "ks", "ksb", "ku", "ky", "lb", "lg", "mas", "mgo", "ml", "mr", "nah", "nb", "nd", "ne", "nn", "nnh", "no", "nr", "ny", "nyn", "om", "or", "os", "pap", "ps", "rm", "rof", "rwk", "saq", "sd", "sdh", "seh", "sn", "so", "sq", "ss", "ssy", "st", "syr", "ta", "te", "teo", "tig", "tk", "tn", "tr", "ts", "ug", "uz", "ve", "vo", "vun", "wae", "xh", "xog" -> {
                if ((n == 1)) return ONE;
            }
            case "ak", "bho", "csw", "guw", "ln", "mg", "nso", "pa", "ti", "wa" -> {
                if (((n >= 0 && n <= 1))) return ONE;
            }
            case "am", "as", "bn", "doi", "fa", "gu", "hi", "kn", "kok", "kok-Latn", "pcm", "zu" -> {
                if ((i == 0) || (n == 1)) return ONE;
            }
            case "ar", "ars" -> {
                if ((n == 0)) return ZERO;
                if ((n == 1)) return ONE;
                if ((n == 2)) return TWO;
                if (((n % 100 >= 3 && n % 100 <= 10))) return FEW;
                if (((n % 100 >= 11 && n % 100 <= 99))) return MANY;
            }
            case "ast", "de", "en", "et", "fi", "fy", "gl", "ia", "ie", "io", "lij", "nl", "sc", "sv", "sw", "ur", "yi" -> {
                if ((i == 1) && (v == 0)) return ONE;
            }
            case "be" -> {
                if ((n % 10 == 1) && !(n % 100 == 11)) return ONE;
                if (((n % 10 >= 2 && n % 10 <= 4)) && !((n % 100 >= 12 && n % 100 <= 14))) return FEW;
                if ((n % 10 == 0) || ((n % 10 >= 5 && n % 10 <= 9)) || ((n % 100 >= 11 && n % 100 <= 14))) return MANY;
            }
            case "blo", "cv", "ksh" -> {
                if ((n == 0)) return ZERO;
                if ((n == 1)) return ONE;
            }
            case "br" -> {
                if ((n % 10 == 1) && !(n % 100 == 11 || n % 100 == 71 || n % 100 == 91)) return ONE;
                if ((n % 10 == 2) && !(n % 100 == 12 || n % 100 == 72 || n % 100 == 92)) return TWO;
                if (((n % 10 >= 3 && n % 10 <= 4) || n % 10 == 9) && !((n % 100 >= 10 && n % 100 <= 19) || (n % 100 >= 70 && n % 100 <= 79) || (n % 100 >= 90 && n % 100 <= 99))) return FEW;
                if (!(n == 0) && (n % 1000000 == 0)) return MANY;
            }
            case "bs", "hr", "sh", "sr" -> {
                if ((v == 0) && (i % 10 == 1) && !(i % 100 == 11) || (f % 10 == 1) && !(f % 100 == 11)) return ONE;
                if ((v == 0) && ((i % 10 >= 2 && i % 10 <= 4)) && !((i % 100 >= 12 && i % 100 <= 14)) || ((f % 10 >= 2 && f % 10 <= 4)) && !((f % 100 >= 12 && f % 100 <= 14))) return FEW;
            }
            case "ca", "it", "lld", "pt-PT", "scn", "vec" -> {
                if ((i == 1) && (v == 0)) return ONE;
                if ((e == 0) && !(i == 0) && (i % 1000000 == 0) && (v == 0) || !((e >= 0 && e <= 5))) return MANY;
            }
            case "ceb", "fil", "tl" -> {
                if ((v == 0) && (i == 1 || i == 2 || i == 3) || (v == 0) && !(i % 10 == 4 || i % 10 == 6 || i % 10 == 9) || !(v == 0) && !(f % 10 == 4 || f % 10 == 6 || f % 10 == 9)) return ONE;
            }
            case "cs", "sk" -> {
                if ((i == 1) && (v == 0)) return ONE;
                if (((i >= 2 && i <= 4)) && (v == 0)) return FEW;
                if (!(v == 0)) return MANY;
            }
            case "cy" -> {
                if ((n == 0)) return ZERO;
                if ((n == 1)) return ONE;
                if ((n == 2)) return TWO;
                if ((n == 3)) return FEW;
                if ((n == 6)) return MANY;
            }
            case "da" -> {
                if ((n == 1) || !(t == 0) && (i == 0 || i == 1)) return ONE;
            }
            case "dsb", "hsb" -> {
                if ((v == 0) && (i % 100 == 1) || (f % 100 == 1)) return ONE;
                if ((v == 0) && (i % 100 == 2) || (f % 100 == 2)) return TWO;
                if ((v == 0) && ((i % 100 >= 3 && i % 100 <= 4)) || ((f % 100 >= 3 && f % 100 <= 4))) return FEW;
            }
            case "es" -> {
                if ((n == 1)) return ONE;
                if ((e == 0) && !(i == 0) && (i % 1000000 == 0) && (v == 0) || !((e >= 0 && e <= 5))) return MANY;
            }
            case "ff", "hy", "kab" -> {
                if ((i == 0 || i == 1)) return ONE;
            }
            case "fr" -> {
                if ((i == 0 || i == 1)) return ONE;
                if ((e == 0) && !(i == 0) && (i % 1000000 == 0) && (v == 0) || !((e >= 0 && e <= 5))) return MANY;
            }
            case "ga" -> {
                if ((n == 1)) return ONE;
                if ((n == 2)) return TWO;
                if (((n >= 3 && n <= 6))) return FEW;
                if (((n >= 7 && n <= 10))) return MANY;
            }
            case "gd" -> {
                if ((n == 1 || n == 11)) return ONE;
                if ((n == 2 || n == 12)) return TWO;
                if (((n >= 3 && n <= 10) || (n >= 13 && n <= 19))) return FEW;
            }
            case "gv" -> {
                if ((v == 0) && (i % 10 == 1)) return ONE;
                if ((v == 0) && (i % 10 == 2)) return TWO;
                if ((v == 0) && (i % 100 == 0 || i % 100 == 20 || i % 100 == 40 || i % 100 == 60 || i % 100 == 80)) return FEW;
                if (!(v == 0)) return MANY;
            }
            case "he" -> {
                if ((i == 1) && (v == 0) || (i == 0) && !(v == 0)) return ONE;
                if ((i == 2) && (v == 0)) return TWO;
            }
            case "is" -> {
                if ((t == 0) && (i % 10 == 1) && !(i % 100 == 11) || (t % 10 == 1) && !(t % 100 == 11)) return ONE;
            }
            case "iu", "naq", "sat", "se", "sma", "smi", "smj", "smn", "sms" -> {
                if ((n == 1)) return ONE;
                if ((n == 2)) return TWO;
            }
            case "kw" -> {
                if ((n == 0)) return ZERO;
                if ((n == 1)) return ONE;
                if ((n % 100 == 2 || n % 100 == 22 || n % 100 == 42 || n % 100 == 62 || n % 100 == 82) || (n % 1000 == 0) && ((n % 100000 >= 1000 && n % 100000 <= 20000) || n % 100000 == 40000 || n % 100000 == 60000 || n % 100000 == 80000) || !(n == 0) && (n % 1000000 == 100000)) return TWO;
                if ((n % 100 == 3 || n % 100 == 23 || n % 100 == 43 || n % 100 == 63 || n % 100 == 83)) return FEW;
                if (!(n == 1) && (n % 100 == 1 || n % 100 == 21 || n % 100 == 41 || n % 100 == 61 || n % 100 == 81)) return MANY;
            }
            case "lag" -> {
                if ((n == 0)) return ZERO;
                if ((i == 0 || i == 1) && !(n == 0)) return ONE;
            }
            case "lt" -> {
                if ((n % 10 == 1) && !((n % 100 >= 11 && n % 100 <= 19))) return ONE;
                if (((n % 10 >= 2 && n % 10 <= 9)) && !((n % 100 >= 11 && n % 100 <= 19))) return FEW;
                if (!(f == 0)) return MANY;
            }
            case "lv", "prg" -> {
                if ((n % 10 == 0) || ((n % 100 >= 11 && n % 100 <= 19)) || (v == 2) && ((f % 100 >= 11 && f % 100 <= 19))) return ZERO;
                if ((n % 10 == 1) && !(n % 100 == 11) || (v == 2) && (f % 10 == 1) && !(f % 100 == 11) || !(v == 2) && (f % 10 == 1)) return ONE;
            }
            case "mk" -> {
                if ((v == 0) && (i % 10 == 1) && !(i % 100 == 11) || (f % 10 == 1) && !(f % 100 == 11)) return ONE;
            }
            case "mo", "ro" -> {
                if ((i == 1) && (v == 0)) return ONE;
                if (!(v == 0) || (n == 0) || !(n == 1) && ((n % 100 >= 1 && n % 100 <= 19))) return FEW;
            }
            case "mt" -> {
                if ((n == 1)) return ONE;
                if ((n == 2)) return TWO;
                if ((n == 0) || ((n % 100 >= 3 && n % 100 <= 10))) return FEW;
                if (((n % 100 >= 11 && n % 100 <= 19))) return MANY;
            }
            case "pl" -> {
                if ((i == 1) && (v == 0)) return ONE;
                if ((v == 0) && ((i % 10 >= 2 && i % 10 <= 4)) && !((i % 100 >= 12 && i % 100 <= 14))) return FEW;
                if ((v == 0) && !(i == 1) && ((i % 10 >= 0 && i % 10 <= 1)) || (v == 0) && ((i % 10 >= 5 && i % 10 <= 9)) || (v == 0) && ((i % 100 >= 12 && i % 100 <= 14))) return MANY;
            }
            case "pt" -> {
                if (((i >= 0 && i <= 1))) return ONE;
                if ((e == 0) && !(i == 0) && (i % 1000000 == 0) && (v == 0) || !((e >= 0 && e <= 5))) return MANY;
            }
            case "ru", "uk" -> {
                if ((v == 0) && (i % 10 == 1) && !(i % 100 == 11)) return ONE;
                if ((v == 0) && ((i % 10 >= 2 && i % 10 <= 4)) && !((i % 100 >= 12 && i % 100 <= 14))) return FEW;
                if ((v == 0) && (i % 10 == 0) || (v == 0) && ((i % 10 >= 5 && i % 10 <= 9)) || (v == 0) && ((i % 100 >= 11 && i % 100 <= 14))) return MANY;
            }
            case "sgs" -> {
                if ((n % 10 == 1) && !(n % 100 == 11)) return ONE;
                if ((n == 2)) return TWO;
                if (!(n == 2) && ((n % 10 >= 2 && n % 10 <= 9)) && !((n % 100 >= 11 && n % 100 <= 19))) return FEW;
                if (!(f == 0)) return MANY;
            }
            case "shi" -> {
                if ((i == 0) || (n == 1)) return ONE;
                if (((n >= 2 && n <= 10))) return FEW;
            }
            case "si" -> {
                if ((n == 0 || n == 1) || (i == 0) && (f == 1)) return ONE;
            }
            case "sl" -> {
                if ((v == 0) && (i % 100 == 1)) return ONE;
                if ((v == 0) && (i % 100 == 2)) return TWO;
                if ((v == 0) && ((i % 100 >= 3 && i % 100 <= 4)) || !(v == 0)) return FEW;
            }
            case "tzm" -> {
                if (((n >= 0 && n <= 1)) || ((n >= 11 && n <= 99))) return ONE;
            }
        }
        return OTHER;
    }

    /// Selects the ordinal form using cldr-core/supplemental/ordinals.json.
    public static PluralCategory selectOrdinal(Locale locale, long value) {
        long n = absolute(value);
        long i = n;
        switch (language(locale)) {
            case "as", "bn" -> {
                if ((n == 1 || n == 5 || n == 7 || n == 8 || n == 9 || n == 10)) return ONE;
                if ((n == 2 || n == 3)) return TWO;
                if ((n == 4)) return FEW;
                if ((n == 6)) return MANY;
            }
            case "az" -> {
                if ((i % 10 == 1 || i % 10 == 2 || i % 10 == 5 || i % 10 == 7 || i % 10 == 8) || (i % 100 == 20 || i % 100 == 50 || i % 100 == 70 || i % 100 == 80)) return ONE;
                if ((i % 10 == 3 || i % 10 == 4) || (i % 1000 == 100 || i % 1000 == 200 || i % 1000 == 300 || i % 1000 == 400 || i % 1000 == 500 || i % 1000 == 600 || i % 1000 == 700 || i % 1000 == 800 || i % 1000 == 900)) return FEW;
                if ((i == 0) || (i % 10 == 6) || (i % 100 == 40 || i % 100 == 60 || i % 100 == 90)) return MANY;
            }
            case "bal", "fil", "fr", "ga", "hy", "lo", "mo", "ms", "ro", "tl", "vi" -> {
                if ((n == 1)) return ONE;
            }
            case "be" -> {
                if ((n % 10 == 2 || n % 10 == 3) && !(n % 100 == 12 || n % 100 == 13)) return FEW;
            }
            case "blo" -> {
                if ((i == 0)) return ZERO;
                if ((i == 1)) return ONE;
                if ((i == 2 || i == 3 || i == 4 || i == 5 || i == 6)) return FEW;
            }
            case "ca" -> {
                if ((n == 1 || n == 3)) return ONE;
                if ((n == 2)) return TWO;
                if ((n == 4)) return FEW;
            }
            case "cy" -> {
                if ((n == 0 || n == 7 || n == 8 || n == 9)) return ZERO;
                if ((n == 1)) return ONE;
                if ((n == 2)) return TWO;
                if ((n == 3 || n == 4)) return FEW;
                if ((n == 5 || n == 6)) return MANY;
            }
            case "en" -> {
                if ((n % 10 == 1) && !(n % 100 == 11)) return ONE;
                if ((n % 10 == 2) && !(n % 100 == 12)) return TWO;
                if ((n % 10 == 3) && !(n % 100 == 13)) return FEW;
            }
            case "gd" -> {
                if ((n == 1 || n == 11)) return ONE;
                if ((n == 2 || n == 12)) return TWO;
                if ((n == 3 || n == 13)) return FEW;
            }
            case "gu", "hi" -> {
                if ((n == 1)) return ONE;
                if ((n == 2 || n == 3)) return TWO;
                if ((n == 4)) return FEW;
                if ((n == 6)) return MANY;
            }
            case "hu" -> {
                if ((n == 1 || n == 5)) return ONE;
            }
            case "it", "lld", "sc", "vec" -> {
                if ((n == 11 || n == 8 || n == 80 || n == 800)) return MANY;
            }
            case "ka" -> {
                if ((i == 1)) return ONE;
                if ((i == 0) || ((i % 100 >= 2 && i % 100 <= 20) || i % 100 == 40 || i % 100 == 60 || i % 100 == 80)) return MANY;
            }
            case "kk" -> {
                if ((n % 10 == 6) || (n % 10 == 9) || (n % 10 == 0) && !(n == 0)) return MANY;
            }
            case "kok", "kok-Latn", "mr" -> {
                if ((n == 1)) return ONE;
                if ((n == 2 || n == 3)) return TWO;
                if ((n == 4)) return FEW;
            }
            case "kw" -> {
                if (((n >= 1 && n <= 4)) || ((n % 100 >= 1 && n % 100 <= 4) || (n % 100 >= 21 && n % 100 <= 24) || (n % 100 >= 41 && n % 100 <= 44) || (n % 100 >= 61 && n % 100 <= 64) || (n % 100 >= 81 && n % 100 <= 84))) return ONE;
                if ((n == 5) || (n % 100 == 5)) return MANY;
            }
            case "lij", "scn" -> {
                if ((n == 11 || n == 8 || (n >= 80 && n <= 89) || (n >= 800 && n <= 899))) return MANY;
            }
            case "mk" -> {
                if ((i % 10 == 1) && !(i % 100 == 11)) return ONE;
                if ((i % 10 == 2) && !(i % 100 == 12)) return TWO;
                if ((i % 10 == 7 || i % 10 == 8) && !(i % 100 == 17 || i % 100 == 18)) return MANY;
            }
            case "ne" -> {
                if (((n >= 1 && n <= 4))) return ONE;
            }
            case "or" -> {
                if ((n == 1 || n == 5 || (n >= 7 && n <= 9))) return ONE;
                if ((n == 2 || n == 3)) return TWO;
                if ((n == 4)) return FEW;
                if ((n == 6)) return MANY;
            }
            case "sq" -> {
                if ((n == 1)) return ONE;
                if ((n % 10 == 4) && !(n % 100 == 14)) return MANY;
            }
            case "sv" -> {
                if ((n % 10 == 1 || n % 10 == 2) && !(n % 100 == 11 || n % 100 == 12)) return ONE;
            }
            case "tk" -> {
                if ((n % 10 == 6 || n % 10 == 9) || (n == 10)) return FEW;
            }
            case "uk" -> {
                if ((n % 10 == 3) && !(n % 100 == 13)) return FEW;
            }
        }
        return OTHER;
    }
}
