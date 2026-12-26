package org.glavo.oruto.i18n.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.i18n.*;
import org.glavo.oruto.i18n.compiler.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Build-time syntax and signature diagnostics.
@NotNullByDefault
final class FluentAndMf2ParserValidatorTest {
    /// Attributes and nested expressions contribute ordered signatures.
    @Test void patterns() {
        var result = FluentParser.parse("en.ftl", """
                ### Header
                title = { -brand }
                    with { $name }
                    .tooltip = { DATETIME($when, dateStyle: "long") }
                -brand = Oruto
                choices = { $mode ->
                    [edit] { $count -> [one] One *[other] Many }
                   *[view] { PERCENT($ratio) }
                }
                """);
        assertEquals(3, result.entries().size());
        assertEquals(ParamType.ZONED_DATE_TIME, result.entries().get("title.tooltip").parameters().get("when"));
        assertEquals(Map.of("mode", ParamType.STRING, "count", ParamType.LONG, "ratio", ParamType.DOUBLE),
                result.entries().get("choices").parameters());
        var mf = Mf2Parser.parse("en.mf2", """
                count = .input { $n :integer }
                    .match $n 0 {{None}} one {{One}} * {{Total {$n}}}
                price = {$amount :currency currency=USD}
                raw = \\{text\\} \\\\
                """);
        assertEquals(ParamType.LONG, mf.entries().get("count").parameters().get("n"));
        assertEquals(new MessagePart.Literal("{text} \\"), mf.entries().get("raw").parts().getFirst());
    }

    /// Errors carry the input name and original line number.
    @Test void errors() {
        for (String value : List.of("a = Hi\na = Bye", "-a = { -b }\n-b = { -a }", "a = { $n -> [one] yes }",
                "a = { INTEGER($n) } { DATE($n) }", "a = { NUMBER($n, maximumFractionDigits: -1) }")) {
            assertThrows(I18nCompileException.class, () -> FluentParser.parse("broken.ftl", value));
        }
        var failure = assertThrows(I18nCompileException.class,
                () -> FluentParser.parse("x.ftl", "# Intro\nname = Hi\nname = Again"));
        assertEquals(3, failure.line());
        assertEquals(1, failure.column());
        assertEquals("x.ftl", failure.file());
        assertThrows(I18nCompileException.class, () -> Mf2Parser.parse("bad.mf2", "x = .match $n one {{One}}"));
        var base = FluentParser.parse("base", "name = { INTEGER($n) }\nhelp = Help");
        for (String bad : List.of("name = { $unknown }", "name = { DATE($n) }", "typo = X")) {
            var other = FluentParser.parse("translation", bad);
            assertThrows(I18nCompileException.class, () -> CatalogValidator.validate(base, other, MissingKeyPolicy.FALLBACK_TO_BASE));
        }
        var partial = FluentParser.parse("translation", "name = { $n }");
        CatalogValidator.validate(base, partial, MissingKeyPolicy.FALLBACK_TO_BASE);
        assertThrows(I18nCompileException.class, () -> CatalogValidator.validate(base, partial, MissingKeyPolicy.ERROR));
        var conflict = FluentParser.parse("base", "a-b = A\na.b = B");
        assertThrows(I18nCompileException.class, () -> BundleCodegen.generate("demo", "Messages", Locale.ENGLISH,
                Map.of(Locale.ENGLISH, conflict), MissingKeyPolicy.ERROR));
        var term = FluentParser.parse("term.ftl", "-brand =\n    Oruto\nmsg = { -brand } UI");
        assertEquals("Oruto", ((MessagePart.Literal) term.entries().get("msg").parts().getFirst()).text());
        assertThrows(I18nCompileException.class, () -> FluentParser.parse("bad.ftl", "x = { PERCENT($v, minimumFractionDigits: 2) }"));
        var currencySelect = Mf2Parser.parse("cur.mf2", """
                total = .input {$v :currency currency=USD}
                    .match $v 0 {{free}} * {{{$v :currency currency=USD}}}
                """);
        assertEquals(ParamType.DOUBLE, currencySelect.entries().get("total").parameters().get("v"));
        var pkg = BundleCodegen.generate("cloud.example.locale", "Messages", Locale.ENGLISH,
                Map.of(Locale.ENGLISH, term), MissingKeyPolicy.ERROR);
        assertTrue(pkg.contains("package cloud.example.locale;"));
    }
}
