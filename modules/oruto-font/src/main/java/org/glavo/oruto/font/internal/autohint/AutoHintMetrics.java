package org.glavo.oruto.font.internal.autohint;

import org.jetbrains.annotations.NotNullByDefault;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReferenceArray;
import org.glavo.oruto.font.*;
import org.jetbrains.annotations.*;

/// Immutable per-script alignment zones calibrated in design units.
@NotNullByDefault
public final class AutoHintMetrics {
    /// Flat and rounded heights in pairs.
    private final float @Unmodifiable [] zones;
    /// Profiles without script-specific zones use only a baseline anchor.
    private final boolean baselineOnly;
    /// Rounded lowercase top used for vertical scale adjustment.
    private final float xHeight;
    /// Shared joining stroke in horizontal design space, if present.
    private final @Nullable Spine spine;
    /// Standard horizontal stem height and strength of non-blue alignment.
    final float stem, strength;

    /// Measures the median of each group of reference glyphs.
    private AutoHintMetrics(FontFace face, AutoHintScript script) {
        var metrics = face.metrics();
        int em = face.unitsPerEm();
        var probe = new AutoHinter();
        var scratch = new GlyphOutlineScratch();
        float[] stems = new float[64], group = new float[16];
        int widths = 0;
        boolean measuredTop = false;
        float cap = metrics.capHeight() > 0 ? metrics.capHeight() : metrics.ascent();
        float[] values = {cap, cap, metrics.xHeight(), metrics.xHeight(), 0, 0, metrics.descent()};
        for (int i = 0; i < script.references.length; i++) {
            String refs = script.references[i];
            int n = 0;
            for (int j = 0; j < refs.length(); j++) {
                int id = face.glyphId(refs.charAt(j));
                if (id == 0) continue;
                probe.reset(em / 500f);
                try {
                    if (!face.emitOutline(id, em, false, probe, scratch)) continue;
                } catch (FontException ignored) {
                    continue;
                }
                float height = i < 4 ? probe.edges.top : probe.edges.bottom;
                if (Float.isFinite(height)) group[n++] = height;
                float width = probe.edges.stem(em);
                if (width > 0) stems[widths++] = width;
            }
            if (n > 0) {
                if (i == 3) measuredTop = true;
                Arrays.sort(group, 0, n);
                values[i] = group[n / 2];
            } else if ((i & 1) == 1) values[i] = values[i - 1];
        }
        xHeight = measuredTop && script == AutoHintScript.LATIN && face.hasTrueTypeOutlines() ? values[3] : 0;
        baselineOnly = script == AutoHintScript.DEFAULT || script == AutoHintScript.MONGOLIAN;
        spine = script == AutoHintScript.MONGOLIAN ? Spine.measure(face, probe, scratch) : null;
        zones = values;
        Arrays.sort(stems, 0, widths);
        stem = widths == 0 ? em / 13f : stems[widths / 2];
        strength = switch (script) {
            case CJK, HANGUL, MONGOLIAN, DEFAULT -> .15f;
            case ARABIC -> .15f;
            case INDIC, HEBREW -> .35f;
            default -> .6f;
        };
    }

    /// Keeps the dominant profile for unencoded forms without a matching joining stroke.
    private AutoHintMetrics(AutoHintMetrics dominant, AutoHintMetrics mongolian) {
        // Unencoded joining forms must retain their common design scale.
        xHeight = 0;
        zones = dominant.zones;
        baselineOnly = dominant.baselineOnly;
        stem = dominant.stem;
        strength = dominant.strength;
        spine = mongolian.spine;
    }

    /// Two recurring edges of a Mongolian joining stroke.
    @NotNullByDefault
    private record Spine(int bottom, int top) {
        /// Counts each ordinate once per distinct reference glyph, including curved joins.
        private static @Nullable Spine measure(FontFace face, AutoHinter probe, GlyphOutlineScratch scratch) {
            int em = face.unitsPerEm();
            int[] votes = new int[em + 1], ids = new int[32];
            int samples = 0;
            letters:
            for (int cp = 0x1820; cp < 0x1820 + ids.length; cp++) {
                int id = face.glyphId(cp);
                if (id == 0) continue;
                for (int i = 0; i < samples; i++) if (ids[i] == id) continue letters;
                probe.reset(em / 500f);
                try {
                    if (!face.emitOutline(id, em, false, probe, scratch)) continue;
                } catch (FontException ignored) {
                    continue;
                }
                ids[samples] = id;
                probe.vote(votes, 1 << samples++);
            }
            if (samples < 4) return null;
            int first = 0;
            for (int i = 1; i <= em; i++) {
                if (Integer.bitCount(votes[i]) > Integer.bitCount(votes[first])) first = i;
            }
            int second = 0, best = 0;
            for (int i = 0; i <= em; i++) {
                int width = Math.abs(i - first);
                if (width < em / 32 || width > em / 6) continue;
                int shared = Integer.bitCount(votes[i] & votes[first]);
                if (shared > best) {
                    second = i;
                    best = shared;
                }
            }
            return best * 3 >= samples * 2 ? new Spine(Math.min(first, second), Math.max(first, second)) : null;
        }
    }

    /// Translates connected forms together without changing the thickness of their shared stroke.
    float joiningShift(AutoHinter probe, float scale) {
        if (spine == null || !probe.contains(spine.bottom, spine.top)) return Float.NaN;
        float y = spine.bottom * scale;
        // Near a pixel boundary the local edge fit already preserves the join.
        float delta = Math.round(y) - y;
        return Math.abs(delta) < .125f ? Float.NaN : delta * .75f;
    }

    /// Aligns the lowercase top unless scaling would move an em by two pixels or more.
    float verticalScale(float scale, int em) {
        if (!(xHeight > 0 && xHeight < em)) return scale;
        // The device scale converts design units to 26.6 pixels with 16 fractional bits.
        long fixed = Math.round(scale * (64.0 * 65536));
        if (fixed > Integer.MAX_VALUE) return scale;
        long height = Math.round((double) xHeight * fixed / 65536);
        // Bias the lowercase top upward from a fraction of 3/8 px.
        long target = (height + 40) & ~63L;
        if (target <= 0 || height == target) return scale;
        long adjusted = Math.round((double) fixed * target / height);
        if (Math.abs(adjusted - fixed) * em >= 128L * 65536) return scale;
        float candidate = adjusted / (64f * 65536);
        // Keep interior strokes at their design scale when both alignment rows already agree.
        if (Math.round(zones[0] * scale) == Math.round(zones[0] * candidate)
                && Math.round(zones[2] * scale) == Math.round(zones[2] * candidate)) return scale;
        return candidate;
    }

    /// Suppresses overshoot only while it is smaller than three quarters of a pixel.
    float snap(float y, boolean round, float scale) {
        float best = Math.min(stem / 3, .28f / scale), result = Float.NaN;
        for (int i = 0; i < zones.length; i += 2) {
            if (baselineOnly && i != 4) continue;
            float flat = zones[i], edge = round && i + 1 < zones.length ? zones[i + 1] : flat;
            float distance = Math.abs(y - edge);
            if (distance <= best) {
                best = distance;
                float over = (edge - flat) * scale;
                result = Math.round(flat * scale) + (Math.abs(over) < .75f ? 0 : Math.round(over));
            }
        }
        return result;
    }

    /// One entry per profile, independent for each variation instance.
    @NotNullByDefault
    public static final class Cache {
        /// Stable ordinal lookup without cloning the enum on hits.
        private static final AutoHintScript @Unmodifiable [] SCRIPTS = AutoHintScript.values();
        /// Safely published calibrations.
        private final AtomicReferenceArray<@Nullable AutoHintMetrics> entries = new AtomicReferenceArray<>(2 * SCRIPTS.length);

        /// Returns the immutable calibration, sampling only on the first miss.
        public AutoHintMetrics get(FontFace face, int index) {
            @Nullable var entry = entries.get(index);
            if (entry == null) synchronized (this) {
                entry = entries.get(index);
                if (entry == null) {
                    entry = index < SCRIPTS.length ? new AutoHintMetrics(face, SCRIPTS[index])
                            : new AutoHintMetrics(get(face, index - SCRIPTS.length), get(face, AutoHintScript.MONGOLIAN.ordinal()));
                    entries.set(index, entry);
                }
            }
            return entry;
        }
    }
}
