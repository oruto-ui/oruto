package org.glavo.oruto.text.tests;

import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.unicode.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.StringJoiner;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional offline checks against an extracted UCD release. Normal CI needs no downloads.
@NotNullByDefault
public final class UnicodeConformance {
    /// Only the command entry point is used.
    private UnicodeConformance() {}

    /// Validates all four standard data sets, failing on the first unexpected result.
    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Expected a Unicode database directory");
        var root = Path.of(args[0]);
        checkBidi(root.resolve("BidiTest.txt"));
        checkBidi(root.resolve("BidiCharacterTest.txt"));
        checkBreaks(root.resolve("auxiliary/GraphemeBreakTest.txt"), false);
        checkBreaks(root.resolve("auxiliary/LineBreakTest.txt"), true);
    }

    /// Chooses one representative per directional class for the abstract BidiTest vectors.
    private static char example(BidiClass type) {
        return switch (type) {
            case L -> 'a';
            case R -> '\u05d0';
            case AL -> '\u0627';
            case LRE -> '\u202a';
            case RLE -> '\u202b';
            case PDF -> '\u202c';
            case LRO -> '\u202d';
            case RLO -> '\u202e';
            case EN -> '1';
            case ES -> '+';
            case ET -> '$';
            case AN -> '\u0660';
            case CS -> ',';
            case NSM -> '\u0301';
            case BN -> '\u00ad';
            case B -> '\n';
            case S -> '\t';
            case WS -> ' ';
            case ON -> '!';
            case LRI -> '\u2066';
            case RLI -> '\u2067';
            case FSI -> '\u2068';
            case PDI -> '\u2069';
        };
    }

    /// BidiCharacterTest specifies a base level. BidiTest instead gives a mask of input directions.
    private static void checkBidi(Path file) throws IOException {
        int cases = 0;
        var directions = TextDirection.values();
        String levels = "", order = "";
        try (var reader = Files.newBufferedReader(file)) {
            for (@Nullable String line; (line = reader.readLine()) != null;) {
                if (line.isBlank() || line.startsWith("#")) continue;
                if (line.startsWith("@Levels:")) {
                    levels = line.substring(8).strip();
                } else if (line.startsWith("@Reorder:")) {
                    order = line.substring(9).strip();
                } else {
                    var fields = line.split(";", -1);
                    var text = new StringBuilder();
                    if (fields.length == 5) {
                        for (var hex : fields[0].split(" ")) text.appendCodePoint(Integer.parseInt(hex, 16));
                        checkRuns(text.toString(), directions[Integer.parseInt(fields[1])],
                                Integer.parseInt(fields[2]), fields[3], fields[4]);
                        cases++;
                    } else {
                        for (var name : fields[0].split(" ")) text.append(example(BidiClass.valueOf(name)));
                        int mask = Integer.parseInt(fields[1].strip());
                        for (int bit = 0; bit < 3; bit++) {
                            if ((mask & (1 << bit)) == 0) continue;
                            checkRuns(text.toString(), directions[(bit + 2) % 3], -1, levels, order);
                            cases++;
                        }
                    }
                }
            }
        }
        System.out.println(file.getFileName() + " passed " + cases + " cases");
    }

    /// Converts L2 UTF-16 runs to visual scalar indices, excluding X9 controls.
    private static void checkRuns(String text, TextDirection direction, int base, String levels, String order) {
        var paragraph = BidiResolver.resolve(text, direction);
        var expected = levels.split(" ");
        var actual = new StringJoiner(" ");
        int p = 0;
        for (String level : expected) {
            actual.add(level.equals("x") ? "x" : Byte.toString(paragraph.levelAt(p)));
            p += Character.charCount(text.codePointAt(p));
        }
        var visual = new StringJoiner(" ");
        for (var run : paragraph.visualRuns(0, text.length())) {
            int a = text.codePointCount(0, run.start());
            int b = text.codePointCount(0, run.end());
            for (int i = a; i < b; i++) {
                int index = run.direction() == TextDirection.RTL ? b - 1 - i + a : i;
                if (!expected[index].equals("x")) visual.add(Integer.toString(index));
            }
        }
        if (base >= 0 && paragraph.resolvedBaseDirection().ordinal() != base
                || !actual.toString().equals(levels) || !visual.toString().equals(order)) {
            throw new AssertionError(direction + " " + text.codePoints().boxed().toList()
                    + " expected " + levels + "/" + order + " got " + actual + "/" + visual);
        }
    }

    /// Checks UAX #14 with grapheme safety and an SA policy matching the default test data.
    private static void checkBreaks(Path file, boolean lines) throws IOException {
        int cases = 0, tailored = 0;
        try (var reader = Files.newBufferedReader(file)) {
            for (@Nullable String line; (line = reader.readLine()) != null;) {
                if (line.isBlank() || line.startsWith("#")) continue;
                var text = new StringBuilder();
                var expected = new TreeSet<Integer>();
                for (String token : line.substring(0, line.indexOf('#')).strip().split("\\s+")) {
                    switch (token) {
                        case "÷" -> expected.add(text.length());
                        case "×" -> { }
                        default -> text.appendCodePoint(Integer.parseInt(token, 16));
                    }
                }
                var result = new TreeSet<Integer>();
                if (lines) {
                    LineBreaker.forEachBreak(text, (s, offset) -> false, (i, kind) -> result.add(i));
                    if (expected.removeIf(i -> !GraphemeBreaker.isBoundary(text, i))) tailored++;
                } else {
                    for (int i = 0; i <= text.length(); i++) {
                        if (GraphemeBreaker.isBoundary(text, i)) result.add(i);
                        if (i < text.length() && GraphemeBreaker.nextBoundary(text, i) != expected.higher(i)
                                || i > 0 && GraphemeBreaker.previousBoundary(text, i) != expected.lower(i)) {
                            throw new AssertionError(line);
                        }
                    }
                }
                if (!expected.equals(result)) throw new AssertionError(result + " for " + line);
                cases++;
            }
        }
        System.out.println(file.getFileName() + " passed " + cases + " cases, " + tailored + " grapheme adjustments");
    }
}
