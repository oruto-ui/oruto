package org.glavo.oruto.conformance;

import org.glavo.oruto.font.*;
import org.jetbrains.annotations.*;
import java.util.*;
import org.glavo.oruto.text.FontFeature;
import org.glavo.oruto.text.unicode.UnicodeProperties;

/// One logical run and the requested output columns.
@NotNullByDefault
public record ShapeCase(String font, String text, String script, String direction, String language,
                        @Unmodifiable List<FontFeature> features, @Unmodifiable List<VariationSetting> variations,
                        boolean clusters, boolean positions, boolean numeric, boolean removeIgnorables, String expected) {
    /// Reads one hb-shape test line with Unicode scalar input.
    public static ShapeCase parse(String line) {
        var fields = line.strip().split(";", 4);
        if (fields.length != 4) throw new IllegalArgumentException("Expected four fields");
        var input = new StringBuilder();
        for (String token : fields[2].strip().split("[,\\s]+")) {
            if (!token.isEmpty()) input.appendCodePoint(Integer.parseInt(token.replaceFirst("(?i)^U\\+", ""), 16));
        }
        String text = input.toString();
        String script = inferScript(text);
        String direction = "";
        String language = "und";
        boolean clusters = true, positions = true, numeric = false, removeIgnorables = false;
        var features = new ArrayList<FontFeature>();
        var variations = new ArrayList<VariationSetting>();
        for (String option : fields[1].strip().split("\\s+")) {
            String[] parts = option.split("=", 2);
            String value = parts.length == 2 ? parts[1].replace("'", "").replace("\"", "") : "";
            switch (parts[0]) {
                case "" -> {}
                case "--script" -> script = value.toLowerCase(Locale.ROOT);
                case "--direction" -> direction = value.toLowerCase(Locale.ROOT);
                case "--language" -> language = value;
                case "--remove-default-ignorables" -> removeIgnorables = true;
                case "--no-glyph-names" -> numeric = true;
                case "--no-clusters" -> clusters = false;
                case "--no-positions" -> positions = false;
                case "--features" -> {
                    for (String item : value.split(",")) {
                        var pair = item.replaceFirst("^[+-]", "").split("=", 2);
                        if (pair[0].length() != 4) throw new UnsupportedOperationException(item);
                        int selector = pair.length == 2 ? Integer.parseInt(pair[1]) : item.startsWith("-") ? 0 : 1;
                        features.add(new FontFeature(TableTag.of(pair[0]), selector));
                    }
                }
                case "--variations" -> {
                    for (String item : value.split(",")) {
                        var pair = item.split("=", 2);
                        if (pair.length != 2) throw new IllegalArgumentException(item);
                        variations.add(new VariationSetting(TableTag.of(pair[0]), Float.parseFloat(pair[1])));
                    }
                }
                default -> throw new UnsupportedOperationException(option);
            }
        }
        if (direction.isEmpty()) direction = switch (script) {
            case "arab", "hebr", "syrc", "thaa", "nkoo" -> "rtl";
            default -> "ltr";
        };
        if (!Set.of("ltr", "rtl", "ttb").contains(direction)) throw new UnsupportedOperationException(direction);
        return new ShapeCase(fields[0].strip(), text, script, direction, language,
                List.copyOf(features), List.copyOf(variations), clusters, positions, numeric, removeIgnorables, fields[3].strip());
    }

    /// Selects the first strong script for untagged runs.
    private static String inferScript(String text) {
        for (int cp : text.codePoints().toArray()) {
            var tag = UnicodeProperties.openTypeScriptTag(cp).toAscii();
            if (!tag.equals("DFLT")) return tag;
        }
        return "zyyy";
    }
}
