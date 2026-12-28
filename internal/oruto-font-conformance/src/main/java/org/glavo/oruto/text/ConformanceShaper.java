package org.glavo.oruto.text;

import java.util.*;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.conformance.*;
import org.glavo.oruto.font.*;
import org.jetbrains.annotations.*;

/// Classpath-only adapter for Oruto's single-run shaping workspace.
@NotNullByDefault
public final class ConformanceShaper {
    /// No instances.
    private ConformanceShaper() {}

    /// Converts UTF-16 clusters, logical order and screen coordinates to hb-shape conventions.
    public static @Unmodifiable List<ShapedGlyph> shape(FontFace source, ShapeCase run) {
        var font = run.variations().isEmpty() ? source : source.withVariations(run.variations());
        var entry = new FontEntry(new FontResourceId(1), font);
        boolean rtl = run.direction().equals("rtl"), vertical = run.direction().equals("ttb");
        var style = TextStyle.builder(FontFallbackChain.of(entry), font.unitsPerEm())
                .features(run.features()).language(TextStyle.openTypeLanguage(Locale.forLanguageTag(run.language())))
                .textOrientation(TextOrientation.UPRIGHT).build();
        var text = run.text();
        var tag = TableTag.of(switch (run.script()) {
            case "zyyy", "zinh" -> "DFLT";
            case "laoo" -> "lao ";
            case "yiii" -> "yi  ";
            case "nkoo" -> "nko ";
            default -> run.script();
        });
        var result = new TextShaper().shape(text, 0, text.length(), style, entry, tag, rtl,
                vertical ? WritingMode.VERTICAL_RL : WritingMode.HORIZONTAL_TB);
        var out = new ArrayList<ShapedGlyph>(result.size);
        for (int j = 0; j < result.size; j++) {
            int i = rtl ? result.size - j - 1 : j;
            int id = result.glyphIds[i];
            int advance = Math.round(result.advances[i]);
            int cross = Math.round(result.crossAdvance[i]);
            int x = Math.round(result.xOffset[i]);
            int y = -Math.round(result.yOffset[i]);
            if (vertical) {
                int base = result.attachment[i] < 0 ? id : result.glyphIds[result.attachment[i]];
                x -= font.horizontalAdvance(base) / 2;
                y -= font.verticalOriginY(base);
            }
            int start = result.clusters[i];
            // A removed non-joiner belongs to the preceding visual cluster in hb-shape.
            // Oruto's caret intervals always retain it on the preceding logical grapheme.
            if (rtl && run.removeIgnorables()) {
                while (start > 0 && text.charAt(start - 1) == 0x200c) start--;
            }
            out.add(new ShapedGlyph(id, text.codePointCount(0, start),
                    vertical ? cross : advance, vertical ? -advance : -cross, x, y));
        }
        return List.copyOf(out);
    }
}
