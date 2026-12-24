package cloud.oruto.text;

import cloud.oruto.base.resource.GlyphOrientation;
import cloud.oruto.font.CorruptFontException;
import cloud.oruto.font.TableTag;
import cloud.oruto.font.table.GdefTable;
import cloud.oruto.font.table.GsubTable;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static cloud.oruto.text.ShapingPlan.*;

/// Single-thread shaping workspace for runs sharing a face, script and direction.
@NotNullByDefault
final class TextShaper {
    /// Input and output swap after each substitution lookup.
    private ShapingBuffer input = new ShapingBuffer(), output = new ShapingBuffer();
    /// Character and joining state.
    private final GlyphMapper mapper = new GlyphMapper();
    /// Reusable feature selection.
    private final ShapingPlan plan = new ShapingPlan();
    /// Design-unit positioning workspace.
    private final GlyphPositioner positioner = new GlyphPositioner();

    /// Shapes a grapheme-aligned slice in logical order. The next call invalidates the returned prefix.
    ShapingBuffer shape(String text, int start, int end, TextStyle style, FontEntry font, TableTag script,
                        boolean rtl, WritingMode mode) {
        input.reset(end - start);
        var face = font.face();
        boolean vertical = mode.isVertical();
        if (!font.syntheticBold() && !rtl && !vertical && GlyphMapper.grid(text, start, end, face, style)) {
            GlyphMapper.mapGrid(input, text, start, end, face, style);
            return input;
        }
        mapper.map(input, text, start, end, face, script, rtl, vertical);
        @Nullable GsubTable gsub = face.gsub();
        if (gsub != null) {
            plan.select(gsub.layout(), script, style, vertical);
            for (int lookup = 0, count = gsub.lookupCount(); lookup < count; lookup++) {
                if (plan.masks[lookup] == 0) continue;
                int type = gsub.lookupType(lookup);
                if (type < 1 || type > 4) continue;
                plan.begin(gsub.layout(), lookup);
                output.reset(end - start);
                substitute(gsub, face.gdef(), lookup, type);
                ShapingBuffer old = input;
                input = output;
                output = old;
            }
        }
        positioner.position(input, font, style, script, plan, vertical, rtl);
        return input;
    }

    /// Tries subtables in order and never reprocesses a newly inserted glyph in the same pass.
    private void substitute(GsubTable table, @Nullable GdefTable gdef, int lookup, int type) {
        int count = table.subtableCount(lookup);
        for (int i = 0; i < input.size; i++) {
            int mask = plan.masks[lookup] & input.featureMasks[i];
            int id = input.glyphIds[i];
            if (mask == 0 || plan.ignored(input, i, gdef)) {
                output.substitute(input, i, id, false);
                continue;
            }
            int last = -1;
            for (int j = 0; j < count && last < 0; j++) {
                int sub = table.subtableOffset(lookup, j);
                boolean vert = (mask & VERT) != 0;
                switch (type) {
                    case 1 -> {
                        int replacement = table.lookupSingleSubst(sub, id);
                        if (replacement >= 0) {
                            output.substitute(input, i, replacement, vert);
                            last = i;
                        }
                    }
                    case 2 -> {
                        int n = table.multipleCount(sub, id);
                        for (int k = 0; k < n; k++) {
                            output.substitute(input, i, table.multipleGlyph(sub, id, k), vert);
                            last = i;
                        }
                    }
                    case 3 -> {
                        int choice = plan.choices[lookup];
                        if (choice <= table.alternateCount(sub, id)) {
                            output.substitute(input, i, table.alternateGlyph(sub, id, choice - 1), vert);
                            last = i;
                        }
                    }
                    case 4 -> last = ligature(table, sub, lookup, i, gdef, vert);
                    default -> throw new AssertionError(type);
                }
            }
            if (last < 0) output.substitute(input, i, id, false);
            else i = last;
        }
    }

    /// Returns the last consumed index on a match. Ignored marks survive in the merged cluster.
    private int ligature(GsubTable table, int sub, int lookup, int start, @Nullable GdefTable gdef, boolean vert) {
        int first = input.glyphIds[start];
        candidates:
        for (int k = 0, n = table.ligatureCount(sub, first); k < n; k++) {
            int lig = table.ligatureOffset(sub, first, k);
            int last = start;
            long components = input.ligatureComponentCount[start];
            int count = table.componentCount(lig);
            if (count >= input.size - start) continue;
            for (int j = 0; j < count; j++) {
                last = plan.next(input, last, gdef);
                if (last < 0 || (plan.masks[lookup] & input.featureMasks[last]) == 0
                        || input.glyphIds[last] != table.componentGlyph(lig, j)) continue candidates;
                components += input.ligatureComponentCount[last];
            }
            if (components > Integer.MAX_VALUE) throw new CorruptFontException("Ligature component overflow");
            int begin = input.clusters[start], end = input.clusterEnds[last];
            int sm = input.featureMasks[start], lm = input.featureMasks[last];
            int joinBits = ISOL | INIT | MEDI | FINA;
            int joinMask = 0;
            if (((sm | lm) & joinBits) != 0) {
                boolean back = (sm & (MEDI | FINA)) != 0;
                boolean fwd = (lm & (INIT | MEDI)) != 0;
                joinMask = back && fwd ? MEDI : back ? FINA : fwd ? INIT : ISOL;
            }
            int mergedMask = (sm & ~joinBits) | joinMask;
            output.add(table.ligatureGlyph(lig), begin, end, (int) components, mergedMask,
                    vert ? GlyphOrientation.HORIZONTAL_0 : input.orientations[start]);
            for (int j = start + 1; j < last; j++) {
                if (plan.ignored(input, j, gdef)) {
                    output.add(input.glyphIds[j], begin, end, input.ligatureComponentCount[j],
                            input.featureMasks[j], input.orientations[j]);
                }
            }
            return last;
        }
        return -1;
    }
}
