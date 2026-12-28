package org.glavo.oruto.font;

import org.glavo.oruto.font.internal.autohint.AutoHintScript;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/// Horizontal stem widths and vertical alignment zones used by light alphabetic fitting.
@NotNullByDefault
record LatinMetrics(int width, int widest, int xHeight, int extent, boolean descending, Zone @Unmodifiable [] zones) implements LightMetrics {
    /// Reference and overshoot heights in design units.
    @NotNullByDefault
    record Zone(int flat, int round, AutoHintScript.Sample sample) {
        /// Matches a maximum instead of a minimum.
        boolean top() {
            return sample.top();
        }

        /// Accepts edges facing either way.
        boolean neutral() {
            return sample.neutral();
        }
    }

    /// Samples control polygons for this face, retaining independent medians for flat and curved runs.
    static LatinMetrics measure(TrueType outlines, FontFace face, int index) {
        var script = AutoHintScript.script(index);
        String feature = AutoHintScript.feature(index);
        var samples = script.samples;
        String standard = script.standard;
        int em = face.unitsPerEm();
        var s = new GlyphOutlineScratch();
        int @Unmodifiable [] lookups = referenceLookups(face, script.tag, feature);
        int @Unmodifiable [] normal = feature.isEmpty() ? lookups : referenceLookups(face, script.tag, "");
        int width = 50 * em / 2048, widest = 0;
        for (int i = 0; i < standard.length();) {
            int cp = standard.codePointAt(i);
            i += Character.charCount(cp);
            if (!load(outlines, sampleGlyph(face, cp, lookups, normal), s)) continue;
            var h = new LightHinter();
            width = h.standardWidth(s, em, false);
            widest = h.widest;
            break;
        }
        var zones = new Zone[samples.length];
        int used = 0, extent = em, adjust = 0;
        for (var sample : samples) {
            String text = sample.text();
            int[] flats = new int[text.length()], rounds = new int[text.length()];
            int nf = 0, nr = 0;
            boolean clusters = text.indexOf(' ') >= 0;
            for (int i = 0; i < text.length();) {
                int cp = text.codePointAt(i);
                int limit = clusters ? text.indexOf(' ', i) : i + Character.charCount(cp);
                if (limit < 0) limit = text.length();
                int id = limit == i + Character.charCount(cp) ? sampleGlyph(face, cp, lookups, normal)
                        : cluster(face, text, i, limit, lookups);
                i = clusters ? limit + 1 : limit;
                if (!load(outlines, id, s)) continue;
                int best = -1, first = 0, last = 0;
                for (int c = 0, start = 0; c < s.contours; c++) {
                    int end = s.endPts[c];
                    for (int p = start; p <= end && start != end; p++) {
                        extent = Math.max(extent, Math.abs(Math.round(s.ys[p])));
                        if (best < 0 || (sample.top() ? s.ys[p] > s.ys[best] : s.ys[p] < s.ys[best])) {
                            best = p;
                            first = start;
                            last = end;
                        }
                    }
                    start = end + 1;
                }
                if (best < 0) continue;
                int value = Math.round(s.ys[best]);
                if (curved(s, best, first, last, em)) {
                    if (!sample.neutral()) rounds[nr++] = value;
                } else flats[nf++] = value;
            }
            if (nf + nr == 0) continue;
            Arrays.sort(flats, 0, nf);
            Arrays.sort(rounds, 0, nr);
            int flat = nf == 0 ? rounds[nr / 2] : flats[nf / 2];
            int round = nr == 0 ? flat : rounds[nr / 2];
            if (sample.top() ? flat > round : flat < round) flat = round = (flat + round) / 2;
            if (sample.adjust()) adjust = round;
            zones[used++] = new Zone(flat, round, sample);
        }
        return new LatinMetrics(width, widest, adjust, extent, script.descending, Arrays.copyOf(zones, used));
    }

    /// Measures a multicharacter sample once, using the joined outline when available.
    private static int cluster(FontFace face, String text, int first, int end, int @Unmodifiable [] lookups) {
        @Nullable var table = face.gsub();
        int[] glyphs = new int[end - first];
        int n = 0;
        for (int i = first; i < end;) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (cp != 0x200d) glyphs[n++] = reference(face, cp, lookups);
        }
        if (n <= 1 || table == null) return glyphs[0];
        int budget = 4096;
        try {
            for (int lookup : lookups) {
                if (table.lookupType(lookup) != 4) continue;
                for (int j = 0; j < table.subtableCount(lookup); j++) {
                    if (--budget < 0) return 0;
                    int offset = table.subtableOffset(lookup, j);
                    int count = table.ligatureCount(offset, glyphs[0]);
                    candidates:
                    for (int k = 0; k < count; k++) {
                        if (--budget < 0) return 0;
                        int ligature = table.ligatureOffset(offset, glyphs[0], k);
                        if (table.componentCount(ligature) != n - 1) continue;
                        for (int l = 1; l < n; l++) {
                            if (table.componentGlyph(ligature, l - 1) != glyphs[l]) continue candidates;
                        }
                        int id = table.ligatureGlyph(ligature);
                        return id < face.glyphCount() ? id : 0;
                    }
                }
            }
        } catch (FontException ignored) {
            return 0;
        }
        return glyphs[0];
    }

    /// Optional styles are calibrated only by characters actually changed by the feature.
    private static int sampleGlyph(FontFace face, int cp, int @Unmodifiable [] lookups, int @Unmodifiable [] normal) {
        int selected = reference(face, cp, lookups);
        return lookups != normal && selected == reference(face, cp, normal) ? 0 : selected;
    }

    /// Collects default single-character substitutions in lookup order.
    private static int @Unmodifiable [] referenceLookups(FontFace face, String tag, String optional) {
        @Nullable var table = face.gsub();
        if (table == null) return new int[0];
        try {
            var layout = table.layout();
            String version = switch (tag) {
                case "knda" -> "knd2";
                case "mlym" -> "mlm2";
                case "gujr" -> "gjr2";
                default -> tag;
            };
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

    /// Ignores missing or malformed samples without hiding errors in the requested glyph.
    private static boolean load(TrueType outlines, int id, GlyphOutlineScratch s) {
        try {
            return id != 0 && outlines.loadDesign(id, s);
        } catch (FontException ignored) {
            return false;
        }
    }

    /// A long on-curve plateau takes precedence over curved endpoints.
    private static boolean curved(GlyphOutlineScratch s, int best, int first, int last, int em) {
        int a = best, b = best;
        int left = (s.flags[best] & 1) != 0 ? best : -1, right = left;
        do {
            int j = a == first ? last : a - 1;
            if (!level(s, best, j)) break;
            a = j;
            if ((s.flags[a] & 1) != 0) {
                left = a;
                if (right < 0) right = a;
            }
        } while (a != best);
        do {
            int j = b == last ? first : b + 1;
            if (!level(s, best, j)) break;
            b = j;
            if ((s.flags[b] & 1) != 0) {
                right = b;
                if (left < 0) left = b;
            }
        } while (b != best);
        return (left < 0 || Math.abs(s.xs[left] - s.xs[right]) <= em / 14) && (s.flags[a] & s.flags[b] & 1) == 0;
    }

    /// Accepts small vertical deviations and long nearly horizontal tangents.
    private static boolean level(GlyphOutlineScratch s, int best, int j) {
        float dy = Math.abs(s.ys[best] - s.ys[j]);
        return dy <= 5 || Math.abs(s.xs[best] - s.xs[j]) > 20 * dy;
    }
}
