package org.glavo.oruto.text;

import org.glavo.oruto.base.resource.GlyphOrientation;
import org.glavo.oruto.font.CorruptFontException;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.font.table.GdefTable;
import org.glavo.oruto.font.table.GsubTable;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.text.ShapingPlan.*;

/// Single-thread shaping workspace for runs sharing a face, script and direction.
@NotNullByDefault
final class TextShaper implements ContextMatcher.Action {
    /// Scratch reused across contextual rules.
    private final ContextMatcher matcher = new ContextMatcher();
    /// Current substitution directory.
    private @Nullable GsubTable directory;
    /// Current glyph classes.
    private @Nullable GdefTable classes;
    /// Logical buffer and scratch for length-changing substitutions.
    private final ShapingBuffer input = new ShapingBuffer(), output = new ShapingBuffer();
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
        mapper.map(input, text, start, end, face, script, rtl, vertical, style.textOrientation());
        boolean complex = false;
        for (int i = 0; i < input.size; i++) {
            if (IndicShaper.supported(text.charAt(input.clusters[i]))) {
                complex = true;
                break;
            }
        }
        @Nullable GsubTable gsub = face.gsub();
        if (gsub != null) {
            directory = gsub;
            classes = face.gdef();
            matcher.reset(input.size);
            plan.select(gsub.layout(), script, style, vertical);
            boolean cursive = ShapingPlan.cursive(script);
            for (int stage = 0; stage <= (complex ? LAST : cursive ? 5 : 0); stage++) {
                if (stage == REORDER) IndicShaper.finish(input, text);
                substitute(gsub, complex || cursive ? stage : -1);
            }
            directory = null;
            classes = null;
        } else if (complex) IndicShaper.finish(input, text);
        if (complex) IndicShaper.splitHalfForms(input, text);
        positioner.position(input, font, style, script, plan, vertical, rtl);
        if (mapper.hasJoiners || GlyphMapper.MONGOLIAN.equals(script)) input.hideControls();
        return input;
    }

    /// Executes each selected lookup once in the appropriate script phase.
    private void substitute(GsubTable gsub, int stage) {
        for (int lookup = 0; lookup < gsub.lookupCount(); lookup++) {
            if (stage >= 0 && plan.stages[lookup] != stage) continue;
            if (plan.masks[lookup] == 0) continue;
            plan.begin(gsub.layout(), lookup);
            if (plan.type == 8) {
                for (int i = input.size - 1; i >= 0; i--) applyAt(lookup, i, 0);
            } else {
                for (int i = 0; i < input.size;) i = Math.max(i + 1, applyAt(lookup, i, 0));
            }
        }
    }

    /// Tries subtables in order and never reprocesses a newly inserted glyph in the same pass.
    @Override
    public int applyAt(int lookup, int i, int depth) {
        var table = java.util.Objects.requireNonNull(directory);
        if (depth != 0) plan.begin(table.layout(), lookup);
        int mask = depth == 0 ? plan.masks[lookup] & input.featureMasks[i] : COMMON;
        if (mask == 0 || plan.ignored(input, i, classes)) return -1;
        int id = input.glyphIds[i], type = plan.type;
        boolean vert = (mask & VERT) != 0;
        for (int j = 0, count = plan.count; j < count; j++) {
            int sub = table.subtableOffset(lookup, j);
            switch (type) {
                case 1, 3 -> {
                    int choice = Math.max(1, plan.choices[lookup]);
                    int replacement = type == 1 ? table.lookupSingleSubst(sub, id)
                            : choice <= table.alternateCount(sub, id) ? table.alternateGlyph(sub, id, choice - 1) : -1;
                    if (replacement < 0) continue;
                    input.glyphIds[i] = replacement;
                    if (vert) input.orientations[i] = GlyphOrientation.HORIZONTAL_0;
                    return i + 1;
                }
                case 2 -> {
                    int n = table.multipleCount(sub, id);
                    if (n <= 0) continue;
                    output.reset(n);
                    for (int k = 0; k < n; k++) output.substitute(input, i, table.multipleGlyph(sub, id, k), vert);
                    // A preceding non-joiner separates the expansion from its neighbor, not its own marks.
                    for (int k = 1; k < n; k++) output.featureMasks[k] &= ~BARRIER;
                    input.replace(i, i + 1, output);
                    return i + n;
                }
                case 4 -> {
                    output.reset(0);
                    int last = ligature(table, sub, depth == 0 ? plan.masks[lookup] : COMMON, i, classes, vert);
                    if (last < 0) continue;
                    // Marks trailing the final component share the new ligature cluster.
                    int limit = input.clusterEnds[last];
                    for (int k = last + 1; k < input.size && input.clusters[k] < limit; k++)
                        input.clusters[k] = input.clusters[i];
                    input.replace(i, last + 1, output);
                    return i + output.size;
                }
                case 5, 6, 8 -> {
                    int end = matcher.match(table.layout(), sub, type != 5, type == 8,
                            input, i, plan, classes, depth, this);
                    if (end >= 0) return end;
                }
            }
        }
        return -1;
    }

    /// Matches a ligature and records the component preceding each skipped mark.
    private int ligature(GsubTable table, int sub, int mask, int start, @Nullable GdefTable gdef, boolean vert) {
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
                if (last < 0 || (mask & input.featureMasks[last]) == 0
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
            int component = input.ligatureComponentCount[start] - 1;
            for (int j = start + 1; j < last; j++) {
                if (plan.ignored(input, j, gdef)) {
                    output.add(input.glyphIds[j], begin, end, input.ligatureComponentCount[j],
                            input.featureMasks[j], input.orientations[j]);
                    output.component[output.size - 1] = component;
                } else component += input.ligatureComponentCount[j];
            }
            return last;
        }
        return -1;
    }
}
