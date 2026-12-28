package org.glavo.oruto.font;

import org.glavo.oruto.font.internal.autohint.AutoHintScript;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/// Horizontal stem widths and vertical alignment zones used by light alphabetic fitting.
@NotNullByDefault
record LatinMetrics(int width, int widest, int xHeight, int extent, Zone @Unmodifiable [] zones) implements LightMetrics {
    /// Reference and overshoot heights in design units.
    @NotNullByDefault
    record Zone(int flat, int round, boolean top, boolean neutral) {}

    /// FreeType reference group and the boundary it describes.
    @NotNullByDefault
    private record Sample(String text, boolean top, boolean adjust, boolean neutral) {}

    /// Selects the reference glyphs of the writing system.
    static LatinMetrics measure(TrueType outlines, FontFace face, int script) {
        return switch (AutoHintScript.values()[script]) {
            case GREEK -> measure(outlines, face, "grek", "\u03bf\u039f",
                    new Sample("\u0393\u0392\u0395\u0396\u0398\u039f\u03a9", true, false, false),
                    new Sample("\u0392\u0394\u0396\u039e\u0398\u039f", false, false, false),
                    new Sample("\u03b2\u03b8\u03b4\u03b6\u03bb\u03be", true, false, false),
                    new Sample("\u03b1\u03b5\u03b9\u03bf\u03c0\u03c3\u03c4\u03c9", true, true, false),
                    new Sample("\u03b1\u03b5\u03b9\u03bf\u03c0\u03c3\u03c4\u03c9", false, false, false),
                    new Sample("\u03b2\u03b3\u03b7\u03bc\u03c1\u03c6\u03c7\u03c8", false, false, false));
            case CYRILLIC -> measure(outlines, face, "cyrl", "\u043e\u041e",
                    new Sample("\u0411\u0412\u0415\u041f\u0417\u041e\u0421\u042d", true, false, false),
                    new Sample("\u0411\u0412\u0415\u0428\u0417\u041e\u0421\u042d", false, false, false),
                    new Sample("\u0445\u043f\u043d\u0448\u0435\u0437\u043e\u0441", true, true, false),
                    new Sample("\u0445\u043f\u043d\u0448\u0435\u0437\u043e\u0441", false, false, false),
                    new Sample("\u0440\u0443\u0444", false, false, false));
            case ARABIC -> measure(outlines, face, "arab", "\u0644\u062d\u0640",
                    new Sample("\u0627\u0625\u0644\u0643\u0637\u0638", true, false, false),
                    new Sample("\u062a\u062b\u0637\u0638\u0643", false, false, false),
                    new Sample("\u0640", false, false, true));
            case HEBREW -> measure(outlines, face, "hebr", "\u05dd",
                    new Sample("\u05d1\u05d3\u05d4\u05d7\u05da\u05db\u05dd\u05e1", true, false, false),
                    new Sample("\u05d1\u05d8\u05db\u05dd\u05e1\u05e6", false, false, false),
                    new Sample("\u05e7\u05da\u05df\u05e3\u05e5", false, false, false));
            default -> measure(outlines, face, "latn", "oO0",
                    new Sample("THEZOCQS", true, false, false),
                    new Sample("HEZLOCUS", false, false, false),
                    new Sample("fijkdbh", true, false, false),
                    new Sample("uvxzoesc", true, true, false),
                    new Sample("nrxzoesc", false, false, false),
                    new Sample("pqgjy", false, false, false));
        };
    }

    /// Samples original vertices and retains independent medians for curved and flat runs.
    private static LatinMetrics measure(TrueType outlines, FontFace face, String tag, String standard, Sample... samples) {
        int em = face.unitsPerEm();
        var s = new GlyphOutlineScratch();
        int @Unmodifiable [] lookups = referenceLookups(face, tag);
        int width = 50 * em / 2048, widest = 0;
        for (int i = 0; i < standard.length(); i++) {
            if (!load(outlines, reference(face, standard.charAt(i), lookups), s)) continue;
            var h = new LightHinter();
            width = h.standardWidth(s, em, false);
            widest = h.widest;
            break;
        }
        var zones = new Zone[samples.length];
        int used = 0, extent = em, adjust = 0;
        for (var sample : samples) {
            String text = sample.text;
            int[] flats = new int[text.length()], rounds = new int[text.length()];
            int nf = 0, nr = 0;
            for (int i = 0; i < text.length(); i++) {
                if (!load(outlines, reference(face, text.charAt(i), lookups), s)) continue;
                int best = -1, first = 0, last = 0;
                for (int c = 0, start = 0; c < s.contours; c++) {
                    int end = s.endPts[c];
                    for (int p = start; p <= end && start != end; p++) {
                        extent = Math.max(extent, Math.abs(Math.round(s.ys[p])));
                        if (best < 0 || (sample.top ? s.ys[p] > s.ys[best] : s.ys[p] < s.ys[best])) {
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
                    if (!sample.neutral) rounds[nr++] = value;
                } else flats[nf++] = value;
            }
            if (nf + nr == 0) continue;
            Arrays.sort(flats, 0, nf);
            Arrays.sort(rounds, 0, nr);
            int flat = nf == 0 ? rounds[nr / 2] : flats[nf / 2];
            int round = nr == 0 ? flat : rounds[nr / 2];
            if (sample.top ? flat > round : flat < round) flat = round = (flat + round) / 2;
            if (sample.adjust) adjust = round;
            zones[used++] = new Zone(flat, round, sample.top, sample.neutral);
        }
        return new LatinMetrics(width, widest, adjust, extent, Arrays.copyOf(zones, used));
    }

    /// Collects default single-character substitutions in lookup order.
    private static int @Unmodifiable [] referenceLookups(FontFace face, String tag) {
        @Nullable var table = face.gsub();
        if (table == null) return new int[0];
        try {
            var layout = table.layout();
            int lang = layout.languageOffset(layout.scriptOffset(TableTag.of(tag)), null);
            if (lang == 0) return new int[0];
            var enabled = new java.util.BitSet();
            int[] indices = new int[table.lookupCount()];
            int budget = 65536;
            for (int i = -1; i < layout.featureCount(lang); i++) {
                int feature = i < 0 ? layout.requiredFeatureIndex(lang) : layout.featureIndex(lang, i);
                if (feature < 0) continue;
                int name = layout.featureTag(feature);
                if (i >= 0 && name != TableTag.of("ccmp").value() && name != TableTag.of("locl").value()
                        && name != TableTag.of("liga").value() && name != TableTag.of("rlig").value()
                        && name != TableTag.of("calt").value()) continue;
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
