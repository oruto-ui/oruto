package org.glavo.oruto.i18n.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.i18n.*;
import org.glavo.oruto.i18n.compiler.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import static org.glavo.oruto.i18n.PluralCategory.*;
import static org.glavo.oruto.i18n.PluralRules.*;

/// Cardinal and ordinal rules with integer and visible decimal operands.
@NotNullByDefault
final class PluralRulesTest {
    /// Verifies representative residue classes and teen exceptions.
    @Test void cardinal() {
        check("ar", new long[]{0, 1, 2, 3, 10, 11, 99, 100, 103}, ZERO, ONE, TWO, FEW, FEW, MANY, MANY, OTHER, FEW);
        check("ru", new long[]{1, 5, 11, 21, 24, -32}, ONE, MANY, MANY, ONE, FEW, FEW);
        check("pl", new long[]{1, 2, 12, 21, 24}, ONE, FEW, MANY, MANY, FEW);
        check("fr", new long[]{0, 1, 2, 1000000}, ONE, ONE, OTHER, MANY);
        check("he", new long[]{1, 2, 10}, ONE, TWO, OTHER);
        for (String tag : List.of("zh", "ja", "mn", "th", "id")) check(tag, new long[]{0, 1, 2}, OTHER, OTHER, OTHER);
        check("pt-PT", new long[]{0, 1}, OTHER, ONE);
        check("pt-BR", new long[]{0, 1}, ONE, ONE);
        check("en", new long[]{Long.MIN_VALUE, Long.MAX_VALUE, -1}, OTHER, OTHER, ONE);
    }

    /// Preserves trailing zeros and distinguishes fractional operands.
    @Test void decimals() {
        assertEquals(ONE, selectCardinal(Locale.ENGLISH, 1.0, 0));
        assertEquals(OTHER, selectCardinal(Locale.ENGLISH, 1.0, 1));
        assertEquals(OTHER, selectCardinal(Locale.ENGLISH, 1.5, 1));
        assertEquals(ONE, selectCardinal(Locale.FRENCH, 1.5, 1));
        assertEquals(OTHER, selectCardinal(Locale.forLanguageTag("ar"), 3.5, 1));
        assertEquals(MANY, selectCardinal(Locale.forLanguageTag("cs"), 1.5, 1));
    }

    /// Checks ordinal cases independently of cardinal selection.
    @Test void ordinals() {
        for (int teen : new int[]{11, 12, 13, 111}) assertEquals(OTHER, selectOrdinal(Locale.ENGLISH, teen));
        assertEquals(ONE, selectOrdinal(Locale.ENGLISH, 21));
        assertEquals(TWO, selectOrdinal(Locale.ENGLISH, 22));
        assertEquals(FEW, selectOrdinal(Locale.ENGLISH, 23));
        assertEquals(ONE, selectOrdinal(Locale.FRENCH, 1));
        assertEquals(OTHER, selectOrdinal(Locale.JAPANESE, 1));
    }

    /// Checks every expected category in order.
    private static void check(String tag, long[] values, PluralCategory... categories) {
        for (int i = 0; i < values.length; i++) assertEquals(categories[i],
                selectCardinal(Locale.forLanguageTag(tag), values[i]), tag + " " + values[i]);
    }
}
