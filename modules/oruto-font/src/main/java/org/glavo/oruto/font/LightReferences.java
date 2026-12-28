package org.glavo.oruto.font;

import org.glavo.oruto.font.table.GsubTable;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Arrays;

/// Bounded OpenType substitutions and attachments for automatic hinting reference samples.
@NotNullByDefault
final class LightReferences {
    /// No instances.
    private LightReferences() {}

    /// Measures a multicharacter sample once, using the joined outline when available.
    static int @Unmodifiable [] cluster(FontFace face, String text, int first, int end, int @Unmodifiable [] lookups) {
        @Nullable var table = face.gsub();
        int[] glyphs = new int[end - first];
        int n = 0;
        for (int i = first; i < end;) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (cp != 0x200d) glyphs[n++] = reference(face, cp, lookups);
        }
        if (n <= 1 || table == null) return Arrays.copyOf(glyphs, n);
        int budget = 4096;
        try {
            for (int lookup : lookups) {
                int type = table.lookupType(lookup);
                if (type != 4 && type != 6) continue;
                for (int i = 0; i < n; i++) {
                    subtables:
                    for (int j = 0; j < table.subtableCount(lookup); j++) {
                        if (--budget < 0) return new int[0];
                        int offset = table.subtableOffset(lookup, j);
                        if (type == 6) {
                            if (context(table, offset, glyphs, i, n, face.glyphCount())) break;
                            continue;
                        }
                        int count = table.ligatureCount(offset, glyphs[i]);
                        candidates:
                        for (int k = 0; k < count; k++) {
                            if (--budget < 0) return new int[0];
                            int ligature = table.ligatureOffset(offset, glyphs[i], k);
                            int extra = table.componentCount(ligature);
                            if (extra < 1 || extra >= n - i) continue;
                            for (int l = 0; l < extra; l++) {
                                if (table.componentGlyph(ligature, l) != glyphs[i + 1 + l]) continue candidates;
                            }
                            int id = table.ligatureGlyph(ligature);
                            if (id >= face.glyphCount()) return new int[0];
                            glyphs[i] = id;
                            n -= extra;
                            System.arraycopy(glyphs, i + 1 + extra, glyphs, i + 1, n - i - 1);
                            break subtables;
                        }
                    }
                }
            }
        } catch (FontException ignored) {
            return new int[0];
        }
        return Arrays.copyOf(glyphs, n);
    }

    /// Applies a single contextual alternate surrounded by coverage-based constraints.
    private static boolean context(GsubTable table, int start, int[] glyphs, int at, int length, int count) {
        var layout = table.layout();
        if (layout.wordAt(start) != 3) return false;
        int p = start + 2;
        int back = layout.wordAt(p);
        p += 2;
        if (back > at) return false;
        for (int i = 1; i <= back; i++) {
            if (layout.coverage(layout.reference(start, p), glyphs[at - i]) < 0) return false;
            p += 2;
        }
        if (layout.wordAt(p) != 1 || layout.coverage(layout.reference(start, p + 2), glyphs[at]) < 0) return false;
        p += 4;
        int ahead = layout.wordAt(p);
        if (ahead >= length - at) return false;
        for (int i = 1; i <= ahead; i++) {
            p += 2;
            if (layout.coverage(layout.reference(start, p), glyphs[at + i]) < 0) return false;
        }
        if (layout.wordAt(p + 2) != 1 || layout.wordAt(p + 4) != 0) return false;
        int lookup = layout.wordAt(p + 6);
        if (table.lookupType(lookup) != 1) return false;
        for (int i = 0; i < Math.min(64, table.subtableCount(lookup)); i++) {
            int id = table.lookupSingleSubst(table.subtableOffset(lookup, i), glyphs[at]);
            if (id < 0) continue;
            if (id >= count) return false;
            glyphs[at] = id;
            return true;
        }
        return false;
    }

    /// Vertical attachment of a dependent mark, in the same design units as its base.
    static int markOffset(FontFace face, int base, int mark) {
        @Nullable var table = face.gpos();
        if (table == null || base == 0) return 0;
        int[] delta = new int[1];
        int budget = 4096;
        try {
            for (int i = 0; i < table.lookupCount() && --budget >= 0; i++) {
                if (table.lookupType(i) != 4) continue;
                for (int j = 0; j < table.subtableCount(i) && --budget >= 0; j++) {
                    if (table.lookupMarkBasePos(table.subtableOffset(i, j), base, mark,
                            (x, y, mx, my) -> delta[0] = y - my)) return delta[0];
                }
            }
        } catch (FontException ignored) {
            return 0;
        }
        return 0;
    }

    /// Optional styles are calibrated only by characters actually changed by the feature.
    static int sampleGlyph(FontFace face, int cp, int @Unmodifiable [] lookups, int @Unmodifiable [] normal) {
        int selected = reference(face, cp, lookups);
        return lookups != normal && selected == reference(face, cp, normal) ? 0 : selected;
    }

    /// Modern layout tags take precedence over the corresponding legacy systems.
    private static String versionedTag(String tag) {
        return switch (tag) {
            case "deva" -> "dev2";
            case "beng" -> "bng2";
            case "guru" -> "gur2";
            case "knda" -> "knd2";
            case "mlym" -> "mlm2";
            case "gujr" -> "gjr2";
            case "taml" -> "tml2";
            case "telu" -> "tel2";
            default -> tag;
        };
    }

    /// Khmer inserts a dotted base even when the font has no matching layout system.
    static int dottedCircle(FontFace face, String tag) {
        if (tag.equals("khmr")) return face.glyphId(0x25cc);
        @Nullable var table = face.gsub();
        String version = versionedTag(tag);
        if (table == null || version.equals(tag)) return 0;
        try {
            var layout = table.layout();
            int script = layout.scriptOffset(TableTag.of(version), TableTag.of(tag));
            return script == 0 || script == layout.scriptOffset(TableTag.of("DFLT")) ? 0 : face.glyphId(0x25cc);
        } catch (FontException ignored) {
            return 0;
        }
    }

    /// Collects default and requested substitutions in lookup order.
    static int @Unmodifiable [] referenceLookups(FontFace face, String tag, String optional) {
        @Nullable var table = face.gsub();
        if (table == null) return new int[0];
        try {
            var layout = table.layout();
            String version = versionedTag(tag);
            int lang = layout.languageOffset(layout.scriptOffset(TableTag.of(version), TableTag.of(tag)), null);
            if (lang == 0) return new int[0];
            int requested = optional.isEmpty() ? 0 : TableTag.of(optional).value();
            var enabled = new java.util.BitSet();
            int[] indices = new int[table.lookupCount()];
            int budget = 65536;
            for (int i = -1; i < layout.featureCount(lang); i++) {
                int feature = i < 0 ? layout.requiredFeatureIndex(lang) : layout.featureIndex(lang, i);
                if (feature < 0) continue;
                int name = layout.featureTag(feature);
                if (i >= 0 && name != requested && name != TableTag.of("ccmp").value() && name != TableTag.of("locl").value()
                        && name != TableTag.of("liga").value() && name != TableTag.of("rlig").value()
                        && name != TableTag.of("calt").value() && name != TableTag.of("akhn").value()
                        && name != TableTag.of("pres").value() && name != TableTag.of("abvs").value()
                        && name != TableTag.of("blwf").value() && name != TableTag.of("pstf").value()
                        && name != TableTag.of("blws").value() && name != TableTag.of("psts").value()) continue;
                int n = layout.featureLookupCount(feature);
                if (n > indices.length || (budget -= n) < 0) break;
                layout.collectLookups(feature, indices, 0);
                for (int j = 0; j < n; j++) enabled.set(indices[j]);
            }
            return enabled.stream().toArray();
        } catch (FontException ignored) {
            return new int[0];
        }
    }

    /// Resolves a reference character as a stand-alone default-language run.
    private static int reference(FontFace face, int cp, int @Unmodifiable [] lookups) {
        int id = face.glyphId(cp);
        @Nullable var table = face.gsub();
        if (id == 0 || table == null) return id;
        @Nullable var definition = face.gdef();
        int budget = 4096;
        try {
            for (int lookup : lookups) {
                int type = table.lookupType(lookup);
                if (type != 1 && type != 2 && type != 3) continue;
                if (definition != null) {
                    int kind = definition.glyphClass(id);
                    if (kind >= 1 && kind <= 3 && (table.lookupFlag(lookup) & 1 << kind) != 0) continue;
                }
                for (int j = 0; j < table.subtableCount(lookup); j++) {
                    if (--budget < 0) return id;
                    int offset = table.subtableOffset(lookup, j);
                    int next;
                    if (type == 1) next = table.lookupSingleSubst(offset, id);
                    else if (type == 2) {
                        int n = table.multipleCount(offset, id);
                        if (n == 0) continue;
                        if (n > 1) return 0;
                        next = table.multipleGlyph(offset, id, 0);
                    } else {
                        if (table.alternateCount(offset, id) == 0) continue;
                        next = table.alternateGlyph(offset, id, 0);
                    }
                    if (next >= face.glyphCount()) return 0;
                    if (next >= 0) {
                        id = next;
                        break;
                    }
                }
            }
        } catch (FontException ignored) {
            return face.glyphId(cp);
        }
        return id;
    }
}
