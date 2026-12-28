package org.glavo.oruto.font.internal.autohint;

import org.glavo.oruto.font.FontException;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.font.table.GsubTable;
import org.glavo.oruto.font.table.OpenTypeLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Resolves unassigned glyphs from the writing systems that expose their GSUB lookups.
@NotNullByDefault
final class SubstitutionScripts {
    /// Optional layout data may not consume unbounded work during first-use calibration.
    private int budget = 2_000_000;
    /// Substitution table and shared layout directories.
    private final GsubTable table;
    /// Script and feature directories.
    private final OpenTypeLayout layout;
    /// Existing Unicode assignments, extended in script priority order.
    private final int[] mapping;
    /// Already processed lookup indices.
    private final BitSet seen = new BitSet();

    /// Script-specific single and alternate lookups, including those shared by several scripts.
    private final Map<Integer, BitSet> alternates = new java.util.LinkedHashMap<>();
    /// Whether any alternate inherited an accent rule.
    private boolean inferred;

    /// Additional lookups supplied by conditional versions of each feature.
    private final Map<Integer, List<Integer>> variants = new HashMap<>();

    /// Accent adjustments available for a given Unicode scalar.
    private final java.util.function.IntPredicate adjusted;

    /// Borrows the face's character map while building one immutable profile.
    SubstitutionScripts(GsubTable table, int[] mapping, java.util.function.IntPredicate adjusted) {
        this.adjusted = adjusted;
        this.table = table;
        layout = table.layout();
        this.mapping = mapping;
    }

    /// Visits named scripts first, followed by the default language system.
    void assign(FontFace face) {
        collectVariations();
        try {
            int list = layout.scriptListOffset();
            int count = layout.wordAt(list);
            for (var script : AutoHintScript.SCRIPTS) {
                if (script != AutoHintScript.CYRILLIC && script != AutoHintScript.GREEK && script != AutoHintScript.LATIN) continue;
                int offset = layout.scriptOffset(TableTag.of(script.tag));
                if (offset == 0 || offset == layout.scriptOffset(TableTag.of("DFLT"))) continue;
                int step = AutoHintScript.SCRIPTS.length;
                for (int profile = script.ordinal() + step; profile < AutoHintScript.PROFILE_COUNT; profile += step) {
                    int feature = TableTag.of(AutoHintScript.feature(profile)).value();
                    script(offset, profile, feature, face);
                }
            }
            seen.clear();
            for (var script : AutoHintScript.SCRIPTS) {
                String alias = switch (script) {
                    case DEVANAGARI -> "dev2";
                    case BENGALI -> "bng2";
                    case GUJARATI -> "gjr2";
                    case GURMUKHI -> "gur2";
                    case KANNADA -> "knd2";
                    case MALAYALAM -> "mlm2";
                    case TAMIL -> "tml2";
                    case TELUGU -> "tel2";
                    case MYANMAR -> "mym2";
                    case INDIC -> "ory2";
                    default -> script.tag;
                };
                int tag = TableTag.of(script.tag).value(), other = TableTag.of(alias).value();
                for (int i = 0; i < count; i++) {
                    if (--budget < 0) return;
                    int record = list + 2 + 6 * i;
                    int value = layout.wordAt(record) << 16 | layout.wordAt(record + 2);
                    if (value == tag || value == other) script(layout.reference(list, record + 4), script.ordinal(), 0, face);
                }
            }
            int fallback = layout.scriptOffset(TableTag.of("DFLT"));
            if (fallback != 0) script(fallback, AutoHintScript.LATIN.ordinal(), 0, face);
            resolveSharedAccents();
        } catch (FontException ignored) {
            // A malformed optional table must not prevent rendering an otherwise valid outline.
        }
    }

    /// Includes alternate features regardless of the current design coordinates.
    private void collectVariations() {
        try {
            if (layout.wordAt(0) != 1 || layout.wordAt(2) < 1) return;
            int start = unsignedInt(10);
            if (start == 0 || layout.wordAt(start) != 1) return;
            int records = unsignedInt(start + 4);
            int remaining = 65536;
            for (int i = 0; i < records && --remaining >= 0; i++) {
                int substitution = offset(start, start + 12 + 8 * i);
                if (substitution == start || layout.wordAt(substitution) != 1) continue;
                int count = layout.wordAt(substitution + 4);
                for (int j = 0; j < count && --remaining >= 0; j++) {
                    int field = substitution + 6 + 6 * j;
                    int feature = layout.wordAt(field);
                    int alternate = offset(substitution, field + 2);
                    if (alternate == substitution) continue;
                    int n = layout.wordAt(alternate + 2);
                    for (int k = 0; k < n && --remaining >= 0; k++) {
                        int lookup = layout.wordAt(alternate + 4 + 2 * k);
                        if (lookup < table.lookupCount()) {
                            variants.computeIfAbsent(feature, _ -> new ArrayList<>()).add(lookup);
                        }
                    }
                }
            }
        } catch (FontException ignored) {
            // A malformed variation record must not hide the default features.
        }
    }

    /// Reads an unsigned count or offset representable by the layout API.
    private int unsignedInt(int field) {
        int value = layout.wordAt(field) << 16 | layout.wordAt(field + 2);
        org.glavo.oruto.font.internal.Bytes.require(value >= 0);
        return value;
    }

    /// Resolves a 32-bit relative offset within the addressable layout table.
    private int offset(int base, int field) {
        long value = (long) base + unsignedInt(field);
        org.glavo.oruto.font.internal.Bytes.require(value <= Integer.MAX_VALUE);
        return (int) value;
    }

    /// Collects all language-specific features without applying language selection.
    private void script(int offset, int style, int requested, FontFace face) {
        int languages = layout.wordAt(offset + 2);
        for (int i = -1; i < languages && --budget >= 0; i++) {
            int lang = i < 0 ? layout.languageOffset(offset, null) : layout.reference(offset, offset + 8 + i * 6);
            if (lang == 0) continue;
            int n = layout.featureCount(lang);
            for (int j = -1; j < n && --budget >= 0; j++) {
                int feature = j < 0 ? layout.requiredFeatureIndex(lang) : layout.featureIndex(lang, j);
                if (feature < 0 || requested != 0 && layout.featureTag(feature) != requested) continue;
                int p = layout.featureOffset(feature);
                int count = layout.featureLookupCount(feature);
                if (requested != 0 && !affectsSample(face, style, p, count)) continue;
                for (int k = 0; k < count && --budget >= 0; k++) {
                    int lookup = layout.wordAt(p + 4 + 2 * k);
                    visit(lookup, style, 0);
                }
                @Nullable var extra = variants.get(feature);
                if (extra != null) {
                    for (int k : extra) {
                        if (--budget < 0) return;
                        visit(k, style, 0);
                    }
                }
            }
        }
    }

    /// Ignores decorative features without any usable alignment reference.
    private boolean affectsSample(FontFace face, int style, int feature, int count) {
        for (int i = 0; i < count && --budget >= 0; i++) {
            int lookup = layout.wordAt(feature + 4 + i * 2);
            if (lookup >= table.lookupCount() || table.lookupType(lookup) != 1) continue;
            int n = table.subtableCount(lookup);
            for (int j = 0; j < n && --budget >= 0; j++) {
                int subtable = table.subtableOffset(lookup, j);
                for (var sample : AutoHintScript.script(style).samples) {
                    for (int k = 0; k < sample.text().length(); k++) {
                        int id = face.glyphId(sample.text().charAt(k));
                        if (id != 0 && table.lookupSingleSubst(subtable, id) >= 0) return true;
                    }
                }
            }
        }
        return false;
    }

    /// Includes nested substitutions referenced only by contextual rules.
    private void visit(int lookup, int style, int depth) {
        if (depth > 16 || lookup >= table.lookupCount()) return;
        if (depth == 0 && style < AutoHintScript.SCRIPTS.length) {
            int kind = table.lookupType(lookup);
            if (kind == 1 || kind == 3) alternates.computeIfAbsent(style, _ -> new BitSet()).set(lookup);
        }
        if (seen.get(lookup)) return;
        seen.set(lookup);
        int type = table.lookupType(lookup);
        int n = table.subtableCount(lookup);
        for (int i = 0; i < n && --budget >= 0; i++) {
            int p = table.subtableOffset(lookup, i);
            if (type >= 1 && type <= 4) outputs(p, type, style, null);
            else if (type == 5 || type == 6) context(p, type == 6, style, depth);
            else if (type == 8) {
                int results = skip(skip(p + 4));
                int count = layout.wordAt(results);
                for (int j = 0; j < count && --budget >= 0; j++) add(layout.wordAt(results + 2 + j * 2), style);
            }
        }
    }

    /// Advances over a counted array of 16-bit indices or offsets.
    private int skip(int p) {
        return p + 2 + layout.wordAt(p) * 2;
    }

    /// Handles glyph, class, and coverage-based rule sets.
    private void context(int p, boolean chained, int style, int depth) {
        int format = layout.wordAt(p);
        if (format == 3) {
            actions(p + 2, chained, true, style, depth);
        } else if (format == 1 || format == 2) {
            int sets = p + (format == 1 ? 4 : chained ? 10 : 6);
            int count = layout.wordAt(sets);
            for (int i = 0; i < count && --budget >= 0; i++) {
                int field = sets + 2 + 2 * i;
                if (layout.wordAt(field) == 0) continue;
                int set = layout.reference(p, field);
                int n = layout.wordAt(set);
                for (int j = 0; j < n && --budget >= 0; j++) {
                    actions(layout.reference(set, set + 2 + 2 * j), chained, false, style, depth);
                }
            }
        }
    }

    /// Class and glyph rules omit the first input, already selected by their rule set.
    private void actions(int p, boolean chained, boolean coverage, int style, int depth) {
        int count;
        if (chained) {
            p = skip(p);
            if (layout.wordAt(p) == 0) return;
            p = skip(skip(p) - (coverage ? 0 : 2));
            count = layout.wordAt(p);
            p += 2;
        } else {
            int inputs = layout.wordAt(p);
            if (inputs == 0) return;
            count = layout.wordAt(p + 2);
            p += 4 + 2 * (inputs - (coverage ? 0 : 1));
        }
        for (int i = 0; i < count && --budget >= 0; i++) visit(layout.wordAt(p + 4 * i + 2), style, depth + 1);
    }

    /// Reads the output side of single, multiple, alternate and ligature substitutions.
    private void outputs(int p, int type, int style, @Nullable Sources sources) {
        int format = layout.wordAt(p);
        if (type == 1 && format == 1) {
            int delta = layout.wordAt(p + 4);
            int cov = layout.reference(p, p + 2);
            int kind = layout.wordAt(cov);
            int count = layout.wordAt(cov + 2);
            for (int i = 0; i < count && --budget >= 0; i++) {
                if (kind == 1) {
                    int input = layout.wordAt(cov + 4 + 2 * i);
                    add((input + delta) & 0xffff, style, input, sources);
                }
                else if (kind == 2) {
                    int first = layout.wordAt(cov + 4 + 6 * i), last = layout.wordAt(cov + 6 + 6 * i);
                    // FreeType's reverse accent map stops after the first glyph of the final range.
                    if (sources != null && i + 1 == count) last = first;
                    for (int id = first; id <= last && --budget >= 0; id++) add((id + delta) & 0xffff, style, id, sources);
                }
            }
        } else if (format == (type == 1 ? 2 : 1)) {
            int count = layout.wordAt(p + 4);
            int cov = layout.reference(p, p + 2);
            int kind = layout.wordAt(cov), ranges = layout.wordAt(cov + 2), range = 0;
            for (int i = 0; i < count && --budget >= 0; i++) {
                int field = p + 6 + 2 * i;
                int input = 0;
                if (kind == 1 && i < ranges) input = layout.wordAt(cov + 4 + i * 2);
                if (kind == 2) {
                    while (range + 1 < ranges && layout.wordAt(cov + 14 + range * 6) <= i) range++;
                    if (sources != null && range + 1 == ranges
                            && i > layout.wordAt(cov + 8 + range * 6)) break;
                    if (range < ranges) input = layout.wordAt(cov + 4 + range * 6) + i - layout.wordAt(cov + 8 + range * 6);
                }
                if (type == 1) add(layout.wordAt(field), style, input, sources);
                else {
                    int set = layout.reference(p, field);
                    int n = layout.wordAt(set);
                    for (int j = 0; j < n && --budget >= 0; j++) {
                        int item = set + 2 + 2 * j;
                        add(layout.wordAt(type == 4 ? layout.reference(set, item) : item), style, type == 3 ? input : 0, sources);
                    }
                }
            }
        }
    }

    /// Candidate sources of ambiguous accent rules for one script.
    @NotNullByDefault
    private static final class Sources {
        /// Distinct input glyphs determine the size of the reverse lookup table.
        final BitSet inputs = new BitSet();
        /// Pairs of input and output glyph IDs packed into unsigned halves.
        final List<Integer> pairs = new ArrayList<>();

        /// FreeType walks numeric hash slots in order when several adjustments compete.
        static int slot(int glyph, int capacity) {
            return ((glyph & 255) * 31 + (glyph >>> 8)) * 31 * 31 % capacity;
        }
    }

    /// Breaks ties among direct accent sources independently of feature traversal order.
    private void resolveSharedAccents() {
        if (!inferred) return;
        int[] best = new int[mapping.length];
        java.util.Arrays.fill(best, Integer.MAX_VALUE);
        for (var entry : alternates.entrySet()) {
            int style = entry.getKey();
            var lookups = entry.getValue();
            var sources = new Sources();
            for (int i = lookups.nextSetBit(0); i >= 0; i = lookups.nextSetBit(i + 1)) {
                if (--budget < 0) return;
                int type = table.lookupType(i);
                int count = table.subtableCount(i);
                for (int j = 0; j < count && --budget >= 0; j++) {
                    outputs(table.subtableOffset(i, j), type, style, sources);
                }
            }
            if (budget < 0) return;
            int capacity = 241;
            int size = sources.inputs.cardinality();
            while (capacity / 3 < size) capacity *= 2;
            for (int pair : sources.pairs) {
                int input = pair >>> 16, id = pair & 65535;
                int slot = Sources.slot(input, capacity);
                if (slot < best[id]) {
                    best[id] = slot;
                    mapping[id] = (mapping[id] & 2047) | (mapping[input] & ~2047);
                }
            }
        }
        // Only a substitute accessible in its assigned script can inherit an adjustment.
        for (int i = 0; i < mapping.length; i++) {
            if (mapping[i] >= 0 && (mapping[i] & AutoHintScript.INFERRED) != 0 && best[i] == Integer.MAX_VALUE) {
                mapping[i] &= AutoHintScript.PROFILE_MASK;
            }
        }
    }

    /// Carries accent adjustments through single and alternate substitutions.
    private void add(int id, int style, int input, @Nullable Sources sources) {
        if (sources != null) {
            if (input <= 0 || input >= mapping.length || id <= 0 || id >= mapping.length) return;
            sources.inputs.set(input);
            if (mapping[id] >= 0 && (mapping[id] & AutoHintScript.INFERRED) != 0
                    && (mapping[id] & AutoHintScript.PROFILE_MASK) % AutoHintScript.SCRIPTS.length == style
                    && mapping[input] >= 0 && adjusted.test(mapping[input] >>> 11)) {
                sources.pairs.add(input << 16 | id);
            }
            return;
        }
        add(id, style);
        if (id <= 0 || id >= mapping.length || input <= 0 || input >= mapping.length || mapping[input] < 0) return;
        int from = mapping[input] >>> 11, to = mapping[id] >>> 11;
        // A plain character must not claim an alternate shared with an accented one.
        if (to == 0 && adjusted.test(from)) {
            inferred = true;
            mapping[id] = (mapping[id] & AutoHintScript.PROFILE_MASK) | AutoHintScript.INFERRED | (from << 11);
        }
    }

    /// Unicode and higher-priority assignments take precedence over inferred scripts.
    private void add(int id, int style) {
        if (id == 0 || id >= mapping.length) return;
        if (mapping[id] < 0 || style >= AutoHintScript.SCRIPTS.length
                && (mapping[id] & AutoHintScript.PROFILE_MASK) < AutoHintScript.SCRIPTS.length
                && (mapping[id] & AutoHintScript.PROFILE_MASK) >= style % AutoHintScript.SCRIPTS.length) {
            mapping[id] = (mapping[id] < 0 ? 0 : mapping[id] & ~2047) | style;
        }
    }
}
