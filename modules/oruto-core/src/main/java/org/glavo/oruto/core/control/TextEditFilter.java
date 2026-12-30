package org.glavo.oruto.core.control;

import java.util.Locale;
import java.util.Objects;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import org.glavo.oruto.text.unicode.GraphemeBreaker;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Intercepts a single committed edit to accept, reject ({@code null}), or atomically rewrite it.
///
/// Filters are bypassed during active IME preedit composition so composition candidates are never corrupted.
@FunctionalInterface
@NotNullByDefault
public interface TextEditFilter {
    /// Inspects {@code change} and returns the accepted/rewritten change, or {@code null} to reject it.
    @Nullable TextEditChange filter(TextEditChange change);

    /// Composes {@code this} followed by {@code next}, short-circuiting on rejection ({@code null}).
    default TextEditFilter andThen(TextEditFilter next) {
        Objects.requireNonNull(next, "next");
        return change -> {
            @Nullable TextEditChange first = this.filter(change);
            return first == null ? null : next.filter(first);
        };
    }

    /// Truncates inserted text so the resulting string never exceeds {@code maxCodeUnits} UTF-16 code units,
    /// without splitting a surrogate pair.
    static TextEditFilter maxLength(int maxCodeUnits) {
        if (maxCodeUnits < 0) throw new IllegalArgumentException("maxCodeUnits < 0: " + maxCodeUnits);
        return change -> {
            int remaining = maxCodeUnits - (change.oldText().length() - (change.replaceEndUTF16() - change.replaceStartUTF16()));
            if (remaining <= 0) {
                return change.insertedText().isEmpty() ? change : null;
            }
            String ins = change.insertedText();
            if (ins.length() <= remaining) return change;
            int cut = remaining;
            if (cut > 0 && cut < ins.length()
                    && Character.isHighSurrogate(ins.charAt(cut - 1))
                    && Character.isLowSurrogate(ins.charAt(cut))) {
                cut--;
            }
            return cut <= 0 ? null : change.withInsertedText(ins.substring(0, cut));
        };
    }

    /// Truncates inserted text so the resulting string never exceeds {@code maxGraphemes} grapheme clusters.
    static TextEditFilter maxGraphemes(int maxGraphemes) {
        if (maxGraphemes < 0) throw new IllegalArgumentException("maxGraphemes < 0: " + maxGraphemes);
        return change -> {
            String candidate = change.newText();
            int total = 0;
            for (int i = 0; i < candidate.length(); i = GraphemeBreaker.nextBoundary(candidate, i)) total++;
            if (total <= maxGraphemes) return change;

            String retainedPrefix = change.oldText().substring(0, change.replaceStartUTF16());
            String retainedSuffix = change.oldText().substring(change.replaceEndUTF16());
            int used = 0;
            for (int i = 0; i < retainedPrefix.length(); i = GraphemeBreaker.nextBoundary(retainedPrefix, i)) used++;
            for (int i = 0; i < retainedSuffix.length(); i = GraphemeBreaker.nextBoundary(retainedSuffix, i)) used++;
            int allowance = maxGraphemes - used;
            if (allowance <= 0) {
                return change.insertedText().isEmpty() ? change : null;
            }
            String ins = change.insertedText();
            int cut = 0;
            int kept = 0;
            while (cut < ins.length() && kept < allowance) {
                cut = GraphemeBreaker.nextBoundary(ins, cut);
                kept++;
            }
            return cut <= 0 ? null : change.withInsertedText(ins.substring(0, cut));
        };
    }

    /// Converts inserted text to uppercase using {@code locale}.
    static TextEditFilter uppercase(Locale locale) {
        Objects.requireNonNull(locale, "locale");
        return change -> {
            String upper = change.insertedText().toUpperCase(locale);
            return upper.equals(change.insertedText()) ? change : change.withInsertedText(upper);
        };
    }

    /// Converts inserted text to lowercase using {@code locale}.
    static TextEditFilter lowercase(Locale locale) {
        Objects.requireNonNull(locale, "locale");
        return change -> {
            String lower = change.insertedText().toLowerCase(locale);
            return lower.equals(change.insertedText()) ? change : change.withInsertedText(lower);
        };
    }

    /// Accepts the edit only when {@code allowedNewText.test(change.newText())} returns {@code true}.
    static TextEditFilter matching(Predicate<String> allowedNewText) {
        Objects.requireNonNull(allowedNewText, "allowedNewText");
        return change -> allowedNewText.test(change.newText()) ? change : null;
    }

    /// Strips any code point matching {@code disallowedCodePoint} from {@code insertedText}.
    static TextEditFilter stripCharacters(IntPredicate disallowedCodePoint) {
        Objects.requireNonNull(disallowedCodePoint, "disallowedCodePoint");
        return change -> {
            String ins = change.insertedText();
            if (ins.isEmpty()) return change;
            StringBuilder out = null;
            for (int i = 0; i < ins.length(); ) {
                int cp = ins.codePointAt(i);
                int len = Character.charCount(cp);
                if (disallowedCodePoint.test(cp)) {
                    if (out == null) {
                        out = new StringBuilder(ins.length());
                        out.append(ins, 0, i);
                    }
                } else if (out != null) {
                    out.appendCodePoint(cp);
                }
                i += len;
            }
            if (out == null) return change;
            if (out.isEmpty() && change.replaceStartUTF16() == change.replaceEndUTF16()) {
                return null;
            }
            return change.withInsertedText(out.toString());
        };
    }

    /// Retains only ASCII decimal digits ({@code '0'..'9'}).
    static TextEditFilter digitsOnly() {
        return stripCharacters(cp -> cp < '0' || cp > '9');
    }
}
