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
                Arrays.sort(group, 0, n);
                values[i] = group[n / 2];
            } else if ((i & 1) == 1) values[i] = values[i - 1];
        }
        baselineOnly = script == AutoHintScript.DEFAULT || script == AutoHintScript.MONGOLIAN;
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
        private final AtomicReferenceArray<@Nullable AutoHintMetrics> entries = new AtomicReferenceArray<>(SCRIPTS.length);

        /// Returns the immutable calibration, sampling only on the first miss.
        public AutoHintMetrics get(FontFace face, int index) {
            @Nullable var entry = entries.get(index);
            if (entry == null) synchronized (this) {
                entry = entries.get(index);
                if (entry == null) entries.set(index, entry = new AutoHintMetrics(face, SCRIPTS[index]));
            }
            return entry;
        }
    }
}
