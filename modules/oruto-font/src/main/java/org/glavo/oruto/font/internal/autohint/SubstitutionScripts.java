package org.glavo.oruto.font.internal.autohint;

import org.glavo.oruto.font.FontException;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.font.table.GsubTable;
import org.glavo.oruto.font.table.OpenTypeLayout;
import org.jetbrains.annotations.NotNullByDefault;

import java.util.BitSet;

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

    /// Borrows the face's character map while building one immutable profile.
    SubstitutionScripts(GsubTable table, int[] mapping) {
        this.table = table;
        layout = table.layout();
        this.mapping = mapping;
    }

    /// Visits named scripts first, followed by the default language system.
    void assign() {
        try {
            int list = layout.scriptListOffset();
            int count = layout.wordAt(list);
            for (var script : AutoHintScript.values()) {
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
                    if (value == tag || value == other) script(layout.reference(list, record + 4), script.ordinal());
                }
            }
            int fallback = layout.scriptOffset(TableTag.of("DFLT"));
            if (fallback != 0) script(fallback, AutoHintScript.LATIN.ordinal());
        } catch (FontException ignored) {
            // A malformed optional table must not prevent rendering an otherwise valid outline.
        }
    }

    /// Collects all language-specific features without applying language selection.
    private void script(int offset, int style) {
        int languages = layout.wordAt(offset + 2);
        for (int i = -1; i < languages && --budget >= 0; i++) {
            int lang = i < 0 ? layout.languageOffset(offset, null) : layout.reference(offset, offset + 8 + i * 6);
            if (lang == 0) continue;
            int n = layout.featureCount(lang);
            for (int j = -1; j < n && --budget >= 0; j++) {
                int feature = j < 0 ? layout.requiredFeatureIndex(lang) : layout.featureIndex(lang, j);
                if (feature < 0) continue;
                int p = layout.featureOffset(feature);
                int count = layout.featureLookupCount(feature);
                for (int k = 0; k < count && --budget >= 0; k++) {
                    int lookup = layout.wordAt(p + 4 + 2 * k);
                    visit(lookup, style, 0);
                }
            }
        }
    }

    /// Includes nested substitutions referenced only by contextual rules.
    private void visit(int lookup, int style, int depth) {
        if (depth > 16 || seen.get(lookup) || lookup >= table.lookupCount()) return;
        seen.set(lookup);
        int type = table.lookupType(lookup);
        int n = table.subtableCount(lookup);
        for (int i = 0; i < n && --budget >= 0; i++) {
            int p = table.subtableOffset(lookup, i);
            if (type >= 1 && type <= 4) outputs(p, type, style);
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
    private void outputs(int p, int type, int style) {
        int format = layout.wordAt(p);
        if (type == 1 && format == 1) {
            int delta = layout.wordAt(p + 4);
            int cov = layout.reference(p, p + 2);
            int kind = layout.wordAt(cov);
            int count = layout.wordAt(cov + 2);
            for (int i = 0; i < count && --budget >= 0; i++) {
                if (kind == 1) add((layout.wordAt(cov + 4 + 2 * i) + delta) & 0xffff, style);
                else if (kind == 2) {
                    int first = layout.wordAt(cov + 4 + 6 * i), last = layout.wordAt(cov + 6 + 6 * i);
                    for (int id = first; id <= last && --budget >= 0; id++) add((id + delta) & 0xffff, style);
                }
            }
        } else if (format == (type == 1 ? 2 : 1)) {
            int count = layout.wordAt(p + 4);
            for (int i = 0; i < count && --budget >= 0; i++) {
                int field = p + 6 + 2 * i;
                if (type == 1) add(layout.wordAt(field), style);
                else {
                    int set = layout.reference(p, field);
                    int n = layout.wordAt(set);
                    for (int j = 0; j < n && --budget >= 0; j++) {
                        int item = set + 2 + 2 * j;
                        add(layout.wordAt(type == 4 ? layout.reference(set, item) : item), style);
                    }
                }
            }
        }
    }

    /// Unicode and higher-priority assignments take precedence over inferred scripts.
    private void add(int id, int style) {
        if (id > 0 && id < mapping.length && mapping[id] < 0) mapping[id] = style;
    }
}
