package org.glavo.oruto.font;

import org.glavo.oruto.font.internal.autohint.AutoHintScript;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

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
        int @Unmodifiable [] lookups = LightReferences.referenceLookups(face, script.tag, feature);
        int @Unmodifiable [] normal = feature.isEmpty() ? lookups : LightReferences.referenceLookups(face, script.tag, "");
        int width = 50 * em / 2048, widest = 0;
        for (int i = 0; i < standard.length();) {
            int cp = standard.codePointAt(i);
            i += Character.charCount(cp);
            if (!load(outlines, LightReferences.sampleGlyph(face, cp, lookups, normal), s)) continue;
            var h = new LightHinter();
            width = h.standardWidth(s, em, false);
            widest = h.widest;
            break;
        }
        var zones = new Zone[samples.length];
        int used = 0, extent = em, adjust = 0;
        int circle = LightReferences.dottedCircle(face, script.tag);
        for (var sample : samples) {
            String text = sample.text();
            int[] flats = new int[text.length()], rounds = new int[text.length()];
            int nf = 0, nr = 0;
            boolean clusters = text.indexOf(' ') >= 0;
            for (int i = 0; i < text.length();) {
                int cp = text.codePointAt(i);
                int limit = clusters ? text.indexOf(' ', i) : i + Character.charCount(cp);
                if (limit < 0) limit = text.length();
                boolean single = limit == i + Character.charCount(cp);
                int @Unmodifiable [] glyphs = single ? new int[]{LightReferences.sampleGlyph(face, cp, lookups, normal)}
                        : LightReferences.cluster(face, text, i, limit, lookups);
                if (single && circle != 0 && (Character.getType(cp) == Character.COMBINING_SPACING_MARK
                        || Character.getType(cp) == Character.NON_SPACING_MARK)) {
                    glyphs = new int[]{circle, glyphs[0]};
                }
                i = clusters ? limit + 1 : limit;
                int extreme = sample.top() ? Integer.MIN_VALUE : Integer.MAX_VALUE;
                boolean rounded = false, found = false;
                for (int g = 0; g < glyphs.length; g++) {
                    int id = glyphs[g];
                    if (!load(outlines, id, s) || s.points <= 2) continue;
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
                    if (g > 0) value += LightReferences.markOffset(face, glyphs[0], id);
                    if (sample.top() ? value <= extreme : value >= extreme) continue;
                    boolean curve = curved(s, best, first, last, em);
                    if (sample.neutral() && curve) continue;
                    rounded = curve;
                    extreme = value;
                    found = true;
                }
                if (!found) continue;
                if (rounded) rounds[nr++] = extreme;
                else flats[nf++] = extreme;
            }
            if (nf + nr == 0) continue;
            Arrays.sort(flats, 0, nf);
            Arrays.sort(rounds, 0, nr);
            int flat = nf == 0 ? rounds[nr / 2] : flats[nf / 2];
            int round = nr == 0 ? flat : rounds[nr / 2];
            if (sample.top() ? flat > round : flat < round) flat = round = (flat + round) / 2;
            zones[used++] = new Zone(flat, round, sample);
        }
        // Clip overlapping zones in order of their lower boundaries, keeping lookup priority intact.
        var order = new Integer[used];
        for (int i = 0; i < used; i++) order[i] = i;
        Arrays.sort(order, java.util.Comparator.comparingInt(i -> zones[i].top() ? zones[i].flat() : zones[i].round()));
        for (int i = 0; i + 1 < used; i++) {
            var a = zones[order[i]];
            var b = zones[order[i + 1]];
            int limit = b.top() ? b.round() : b.flat();
            if ((a.top() ? a.round() : a.flat()) > limit) {
                zones[order[i]] = a.top() ? new Zone(a.flat(), limit, a.sample()) : new Zone(limit, a.round(), a.sample());
            }
        }
        for (int i = 0; i < used; i++) {
            if (zones[i].sample().adjust()) {
                adjust = zones[i].round();
                break;
            }
        }
        return new LatinMetrics(width, widest, adjust, extent, script.descending, Arrays.copyOf(zones, used));
    }

    /// Ignores missing or malformed samples without hiding errors in the requested glyph.
    private static boolean load(TrueType outlines, int id, GlyphOutlineScratch s) {
        try {
            return id != 0 && outlines.loadDesign(id, s, true);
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
