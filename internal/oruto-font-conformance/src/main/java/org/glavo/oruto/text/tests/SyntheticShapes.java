package org.glavo.oruto.text.tests;

import java.util.Map;
import java.util.function.BiConsumer;
import org.glavo.oruto.font.VariationAxis;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.text.tests.TestFontBuilder.*;

/// Generates complete in-memory SFNT files shared by both shaping engines.
@NotNullByDefault
public final class SyntheticShapes {
    /// No instances.
    private SyntheticShapes() {}

    /// TrueType composite whose own hmtx bearing must not shift inherited outlines.
    public static byte[] inheritedOrigin() {
        return new TestFontBuilder().inheritedOrigin().buildBytes();
    }

    /// Supplies one hb-shape input and its font at a time.
    public static void visit(BiConsumer<String, byte[]> emit) {
        byte[] basic = new TestFontBuilder().buildBytes();
        for (String input : new String[]{"tnum;31", "ss01;58", "salt=2;58", "liga;66,69", "ss02;58",
                "kern;41,56", "kern;54,6F", "mark;41,301", "ss03;58", "ss04;66,69",
                "ss05;42,300", "ss05;42,301", "ss06;42,300", "ss06;42,301", "liga;66,301,69"}) {
            emit.accept("features;--script=latn --features=" + input + ";[]", basic);
        }
        for (boolean chain : new boolean[]{false, true}) {
            for (int format = 1; format <= 3; format++) {
                var rule = contextRule(format, chain);
                String name = (chain ? "chain" : "context") + format;
                emit.accept(name + "-sub;--script=latn;61,2D,3E,62;[]", new TestFontBuilder().contextual("GSUB",
                        lookup(chain ? 6 : 5, 8, rule), lookup(1, 0, words(1, 6, 100, 1, 1, '>'))).buildBytes());
                emit.accept(name + "-pos;--script=latn;61,2D,3E,62;[]", new TestFontBuilder().contextual("GPOS",
                        lookup(chain ? 8 : 7, 0, rule), lookup(1, 0, words(1, 8, 1, 100, 1, 1, '>'))).buildBytes());
            }
        }
        single(emit, "reverse", "GSUB", "61,61,62", lookup(8, 0, words(1, 14, 0, 1, 20, 1, 'b',
                1, 1, 'a', 1, 1, 'b')));
        single(emit, "extension-sub", "GSUB", "58", lookup(7, 0, words(1, 1, 0, 8, 1, 6, 100, 1, 1, 'X')));
        single(emit, "extension-pos", "GPOS", "58", lookup(9, 0, words(1, 1, 0, 8, 1, 8, 1, 100, 1, 1, 'X')));
        single(emit, "cursive", "GPOS", "61,62", lookup(3, 0, words(1, 14, 2, 0, 22, 28, 0, 1, 2, 'a', 'b',
                1, 480, 100, 1, 80, 50)));
        single(emit, "ligature", "GPOS", "66,69,301", lookup(5, 0, words(1, 12, 18, 1, 24, 36, 1, 1, 2, 1, 1, 160,
                1, 0, 6, 1, 0, 0, 1, 4, 2, 6, 12, 1, 100, 500, 1, 400, 500)));
        single(emit, "stack", "GPOS", "65,301,301,301", lookup(6, 0, words(1, 12, 18, 1, 24, 36, 1, 1, 2, 1, 1, 2,
                1, 0, 6, 1, 0, 0, 1, 4, 1, 50, 100)));
        var fvar = cat(words(1, 0, 16, 2, 1, 20, 0, 8), ints(VariationAxis.WGHT.value(),
                100 << 16, 400 << 16, 900 << 16), words(0, 256));
        var store = cat(words(1), ints(12), words(1), ints(22),
                words(1, 1, 0, 16384, 16384, 1, 1, 1, 0, 30));
        var gdef = cat(words(1, 3, 0, 0, 0, 0, 0), ints(18), store);
        var value = lookup(1, 0, words(1, 8, 64, 14, 1, 1, 'X', 0, 0, 0x8000));
        var variable = new TestFontBuilder().table("fvar", fvar).table("GDEF", gdef)
                .contextual("GPOS", value, value).buildBytes();
        for (int weight : new int[]{400, 650, 900})
            emit.accept("variable;--script=latn --variations=wght=" + weight + ";58;[]", variable);
        scripts(emit);
    }

    /// Enables one lookup through the default language system.
    private static void single(BiConsumer<String, byte[]> emit, String name, String table, String text, byte[] lookup) {
        emit.accept(name + ";--script=latn;" + text + ";[]",
                new TestFontBuilder().contextual(table, lookup, lookup).buildBytes());
    }

    /// Exercises complex shaping with explicit script records and known glyph repertoires.
    private static void scripts(BiConsumer<String, byte[]> emit) {
        var lig = lookup(4, 0, words(1, 18, 1, 8, 1, 4, 160, 2, 11, 1, 1, 10));
        var half = lookup(1, 0, words(1, 6, 100, 1, 1, 10));
        emit.accept("reph;--script=deva;930,94D,915;[]", new TestFontBuilder()
                .scriptSystem("dev2", "\u0930\u094d\u0915", Map.of("rphf", lig)).buildBytes());
        emit.accept("half;--script=deva;915,94D,915;[]", new TestFontBuilder()
                .scriptSystem("dev2", "\u0915\u094d", Map.of("half", half)).buildBytes());
        emit.accept("hangul;--script=hang;1100,1161,11A8;[]", new TestFontBuilder()
                .script("\u1100\u1161\u11a8\uac01", Map.of()).buildBytes());
        emit.accept("syriac;--script=syrc;712,712,712;[]", new TestFontBuilder()
                .scriptSystem("syrc", "\u0712", Map.of(
                        "init", lookup(1, 0, words(1, 6, 1, 1, 1, 10)),
                        "medi", lookup(1, 0, words(1, 6, 2, 1, 1, 10)),
                        "fina", lookup(1, 0, words(1, 6, 3, 1, 1, 10)))).buildBytes());
        for (String row : new String[]{"deva;915,93F", "deva;915,93C", "beng;995,9C7", "taml;B95,BC6",
                "telu;C15,C3F", "mlym;D15,D46", "mymr;1000,103C", "khmr;1780,17D2,179A",
                "java;A98F,A9B6", "tibt;F40,F90", "sinh;D9A,DD9", "syrc;712,712"}) {
            var alphabet = new StringBuilder();
            String[] pair = row.split(";");
            for (String cp : pair[1].split(",")) {
                char c = (char) Integer.parseInt(cp, 16);
                if (alphabet.indexOf(String.valueOf(c)) < 0) alphabet.append(c);
            }
            emit.accept("script;--script=" + row + ";[]",
                    new TestFontBuilder().scriptSystem(switch (pair[0]) {
                        case "deva" -> "dev2";
                        case "beng" -> "bng2";
                        case "taml" -> "tml2";
                        case "telu" -> "tel2";
                        case "mlym" -> "mlm2";
                        case "mymr" -> "mym2";
                        default -> pair[0];
                    }, alphabet.toString(), Map.of()).buildBytes());
        }
    }
}
