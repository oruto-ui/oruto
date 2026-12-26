package org.glavo.oruto.text.tests;

import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.text.unicode.BidiClass;
import org.glavo.oruto.text.unicode.EastAsianWidth;
import org.glavo.oruto.text.unicode.GraphemeBreakClass;
import org.glavo.oruto.text.unicode.IndicConjunctBreak;
import org.glavo.oruto.text.unicode.JoiningType;
import org.glavo.oruto.text.unicode.LineBreakClass;
import org.glavo.oruto.text.unicode.VerticalOrientation;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.LongBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.zip.GZIPOutputStream;
import org.jetbrains.annotations.NotNullByDefault;

/// Offline compiler for the extracted https://www.unicode.org/Public/17.0.0/ucd/UCD.zip.
/// Run from the text module with the extracted directory as the sole argument.
@NotNullByDefault
public final class UcdRangeCompiler {
    /// Directory containing PropertyValueAliases.txt and the UCD subdirectories.
    private final Path root;
    /// Uncompressed property words indexed by code point.
    private final long[] data = new long[0x110000];
    /// Script aliases and packed tag IDs.
    private final Map<String, String> scriptAliases = new HashMap<>();
    /// Script IDs in encounter order.
    private final Map<String, Integer> tags = new LinkedHashMap<>();
    /// Long bidi property names used by UCD default ranges.
    private final Map<String, String> bidiAliases = new HashMap<>();

    /// Prepares the aliases and default script.
    private UcdRangeCompiler(Path root) throws IOException {
        this.root = root;
        tags.put("DFLT", 0);
        for (String line : Files.readAllLines(root.resolve("PropertyValueAliases.txt"))) {
            String[] fields = line.split("\\s*;\\s*");
            switch (fields[0]) {
                case "sc" -> scriptAliases.put(fields[2], fields[1]);
                case "bc" -> bidiAliases.put(fields[2], fields[1]);
                default -> {}
            }
        }
    }

    /// Reads an extracted UCD release without network access.
    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Expected an extracted UCD directory");
        var compiler = new UcdRangeCompiler(Path.of(args[0]));
        compiler.compile();
        compiler.write(Path.of("src/main/java/org/glavo/oruto/text/unicode/UcdData.java"));
    }

    /// Decodes every property in the same bit order as UnicodeProperties.
    private void compile() throws IOException {
        read("extracted/DerivedBidiClass", 0, 5, f -> BidiClass.valueOf(bidiAliases.getOrDefault(f[1], f[1])).ordinal());
        read("LineBreak", 5, 6, f -> LineBreakClass.valueOf(f[1]).ordinal());
        read("auxiliary/GraphemeBreakProperty", 11, 4,
                f -> GraphemeBreakClass.valueOf(f[1].replace("SpacingMark", "Spacing_Mark").toUpperCase(Locale.ROOT)).ordinal());
        read("DerivedCoreProperties", 15, 2, f -> f[1].equals("InCB")
                ? IndicConjunctBreak.valueOf(f[2].toUpperCase(Locale.ROOT)).ordinal() : -1);
        read("VerticalOrientation", 17, 2, f -> VerticalOrientation.valueOf(f[1].toUpperCase(Locale.ROOT)).ordinal());
        read("EastAsianWidth", 19, 3, f -> EastAsianWidth.valueOf(f[1].toUpperCase(Locale.ROOT)).ordinal());
        read("extracted/DerivedJoiningType", 22, 3, f ->
                JoiningType.valueOf(f[1].equals("Non_Joining") ? "U" : f[1]).ordinal());
        read("emoji/emoji-data", 25, 1, f -> f[1].equals("Extended_Pictographic") ? 1 : -1);
        read("BidiMirroring", 40, 21, f -> f[1].equals("<none>") ? 0 : Integer.parseInt(f[1], 16));
        read("BidiBrackets", 26, 2, f -> {
            // A single mapping can serve both properties only if all pairs agree.
            int cp = Integer.parseInt(f[0], 16);
            if (data[cp] >>> 40 != Integer.parseInt(f[1], 16)) {
                throw new IllegalArgumentException("Distinct bracket and mirror at " + f[0]);
            }
            return f[2].equals("o") ? 3 : 2;
        });
        read("extracted/DerivedGeneralCategory", 28, 4, f -> switch (f[1]) {
            case "Pi" -> 1;
            case "Pf" -> 2;
            case "Mn", "Mc" -> 4;
            case "Cn" -> 8;
            default -> 0;
        });
        read("Scripts", 32, 8, f -> scriptId(Objects.requireNonNull(scriptAliases.get(f[1]), f[1])));
        read("ScriptExtensions", 32, 8, f -> f[1].equals("Hira Kana") ? scriptId("Kana") : -1);
        read("DerivedCoreProperties", 61, 1, f -> f[1].equals("Default_Ignorable_Code_Point") ? 1 : -1);
    }

    /// Handles OpenType script tags differing from lowercase ISO 15924 codes.
    private int scriptId(String alias) {
        String tag = switch (alias) {
            case "Zyyy", "Zinh", "Zzzz" -> "DFLT";
            case "Hira" -> "kana";
            case "Laoo" -> "lao ";
            case "Nkoo" -> "nko ";
            case "Vaii" -> "vai ";
            case "Yiii" -> "yi  ";
            case "Mymr" -> "mym2";
            default -> alias.toLowerCase(Locale.ROOT);
        };
        return tags.computeIfAbsent(tag, key -> tags.size());
    }

    /// Returns a packed field value or -1 to ignore unrelated ranges.
    @FunctionalInterface
    @NotNullByDefault
    private interface Decoder {
        /// Receives trimmed fields including the code point range at index zero.
        int decode(String[] fields);
    }

    /// Applies default ranges in declaration order before explicit assignments.
    private void read(String name, int shift, int bits, Decoder decoder) throws IOException {
        var lines = Files.readAllLines(root.resolve(name + ".txt"));
        long mask = (1L << bits) - 1;
        for (int pass = 0; pass < 2; pass++) {
            for (String line : lines) {
                if ((pass == 0) != line.startsWith("# @missing:")) continue;
                if (pass == 0) line = line.substring("# @missing:".length());
                int comment = line.indexOf('#');
                if (comment >= 0) line = line.substring(0, comment);
                if (line.isBlank()) continue;
                String[] fields = line.strip().split("\\s*;\\s*");
                int value = decoder.decode(fields);
                if (value == -1) continue;
                if (value < 0 || value > mask) throw new IllegalArgumentException("Property overflow in " + line);
                String[] range = fields[0].split("\\.\\.");
                int first = Integer.parseInt(range[0], 16);
                int last = Integer.parseInt(range[range.length - 1], 16);
                for (int i = first; i <= last; i++) {
                    data[i] = (data[i] & ~(mask << shift)) | ((long) value << shift);
                }
            }
        }
    }

    /// Deduplicates equal blocks and writes a deterministic big-endian resource.
    private void write(Path path) throws IOException {
        var blocks = new LinkedHashMap<LongBuffer, Integer>();
        short[] index = new short[data.length >>> 6];
        for (int i = 0; i < index.length; i++) {
            var block = LongBuffer.wrap(data, i << 6, 64).asReadOnlyBuffer();
            index[i] = blocks.computeIfAbsent(block, key -> blocks.size()).shortValue();
        }
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(bytes)))) {
            out.writeInt(0x55434401);
            out.writeShort(tags.size());
            for (String tag : tags.keySet()) out.writeInt(TableTag.of(tag).value());
            out.writeShort(blocks.size());
            for (short id : index) out.writeShort(id);
            for (var block : blocks.keySet()) {
                for (int i = 0; i < 64; i++) out.writeLong(block.get(block.position() + i));
            }
        }
        String packed = Base64.getMimeEncoder(100, new byte[]{'\n'})
                .encodeToString(bytes.toByteArray()).replace("\n", "\"\n            + \"");
        Files.writeString(path, """
                package org.glavo.oruto.text.unicode;

                import org.jetbrains.annotations.NotNullByDefault;

                /// Generated by UcdRangeCompiler. See the accompanying Unicode LICENSE.txt.
                @NotNullByDefault
                final class UcdData {
                    /// Gzip-compressed, big-endian property blocks and script tags.
                    static final String PACKED =
                            "%s";

                    /// Static data only.
                    private UcdData() {}
                }
                """.formatted(packed));
    }
}
