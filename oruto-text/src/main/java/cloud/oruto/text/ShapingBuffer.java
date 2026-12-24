package cloud.oruto.text;

import cloud.oruto.base.resource.GlyphOrientation;
import cloud.oruto.font.CorruptFontException;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;

/// Reusable logical-order glyph arrays. Only the prefix ending at size is valid.
@NotNullByDefault
final class ShapingBuffer {
    /// Number of emitted glyphs.
    int size;
    /// Font-local glyph indices.
    int[] glyphIds = new int[0];
    /// Absolute UTF-16 starts and exclusive ends of source clusters.
    int[] clusters = new int[0], clusterEnds = new int[0];
    /// Number of original components represented by each glyph.
    int[] component = new int[0];
    /// Number of source components.
    int[] ligatureComponentCount = new int[0];
    /// Eligible OpenType features and fallback classification.
    int[] featureMasks = new int[0];
    /// Positive inline advances and screen-space placement deltas.
    float[] advances = new float[0], xOffset = new float[0], yOffset = new float[0];
    /// Physical pen increments after GPOS and engine rotation.
    float[] xAdvance = new float[0], yAdvance = new float[0];
    /// Engine rotation after font substitutions.
    GlyphOrientation[] orientations = new GlyphOrientation[0];
    /// Inline pen position used to resolve attachment distances.
    float[] origins = new float[0];
    /// Logical base of each attached mark, or -1.
    int[] cursiveParent = new int[0];
    /// Mark attachment parent.
    int[] attachment = new int[0];
    /// Per-run expansion bound for untrusted substitution tables.
    private int limit;

    /// Clears prior output and reserves room for ordinary one-to-one mapping.
    void reset(int units) {
        size = 0;
        limit = (int) Math.min(Integer.MAX_VALUE, 65536L + 32L * units);
        reserve(units);
    }

    /// Grows all arrays together and rejects pathological cascades of MultipleSubst.
    private void reserve(int count) {
        if (count > limit) throw new CorruptFontException("Excessive substitution expansion");
        if (count <= glyphIds.length) return;
        int n = Math.max(count, Math.max(16, glyphIds.length * 2));
        glyphIds = Arrays.copyOf(glyphIds, n);
        clusters = Arrays.copyOf(clusters, n);
        clusterEnds = Arrays.copyOf(clusterEnds, n);
        component = Arrays.copyOf(component, n);
        ligatureComponentCount = Arrays.copyOf(ligatureComponentCount, n);
        featureMasks = Arrays.copyOf(featureMasks, n);
        advances = Arrays.copyOf(advances, n);
        origins = Arrays.copyOf(origins, n);
        xAdvance = Arrays.copyOf(xAdvance, n);
        yAdvance = Arrays.copyOf(yAdvance, n);
        xOffset = Arrays.copyOf(xOffset, n);
        yOffset = Arrays.copyOf(yOffset, n);
        cursiveParent = Arrays.copyOf(cursiveParent, n);
        attachment = Arrays.copyOf(attachment, n);
        orientations = Arrays.copyOf(orientations, n);
    }

    /// A cluster shares one orientation, including marks after a vertical substitution.
    void add(int id, int start, int end, int components, int mask, GlyphOrientation orientation) {
        reserve(size + 1);
        if (size > 0 && start < clusterEnds[size - 1]) {
            start = clusters[size - 1];
            orientation = orientations[size - 1];
        }
        component[size] = Integer.MAX_VALUE;
        glyphIds[size] = id;
        clusters[size] = start;
        clusterEnds[size] = end;
        ligatureComponentCount[size] = components;
        featureMasks[size] = mask;
        orientations[size] = orientation;
        xAdvance[size] = yAdvance[size] = xOffset[size] = yOffset[size] = 0;
        attachment[size] = -1;
        size++;
    }

    /// Copies metadata across a GSUB pass, suppressing engine rotation on a vertical alternate.
    void substitute(ShapingBuffer from, int i, int id, boolean verticalAlternate) {
        add(id, from.clusters[i], from.clusterEnds[i], from.ligatureComponentCount[i],
                from.featureMasks[i], verticalAlternate ? GlyphOrientation.HORIZONTAL_0 : from.orientations[i]);
        component[size - 1] = from.component[i];
    }

    /// Replaces a contiguous logical slice while preserving all unpositioned metadata.
    void replace(int start, int end, ShapingBuffer replacement) {
        int n = size - end, dest = start + replacement.size;
        reserve(dest + n);
        System.arraycopy(glyphIds, end, glyphIds, dest, n);
        System.arraycopy(replacement.glyphIds, 0, glyphIds, start, replacement.size);
        System.arraycopy(clusters, end, clusters, dest, n);
        System.arraycopy(replacement.clusters, 0, clusters, start, replacement.size);
        System.arraycopy(clusterEnds, end, clusterEnds, dest, n);
        System.arraycopy(replacement.clusterEnds, 0, clusterEnds, start, replacement.size);
        System.arraycopy(featureMasks, end, featureMasks, dest, n);
        System.arraycopy(replacement.featureMasks, 0, featureMasks, start, replacement.size);
        System.arraycopy(orientations, end, orientations, dest, n);
        System.arraycopy(replacement.orientations, 0, orientations, start, replacement.size);
        System.arraycopy(component, end, component, dest, n);
        System.arraycopy(replacement.component, 0, component, start, replacement.size);
        System.arraycopy(ligatureComponentCount, end, ligatureComponentCount, dest, n);
        System.arraycopy(replacement.ligatureComponentCount, 0, ligatureComponentCount, start, replacement.size);
        size = dest + n;
    }

    /// Retains the positioned separator advance while omitting Mongolian control ink.
    void hideControls() {
        int out = 0;
        for (int i = 0; i < size; i++) {
            if ((featureMasks[i] & (ShapingPlan.MVS | ShapingPlan.FVS)) != 0) {
                if (out > 0 && (featureMasks[i] & ShapingPlan.MVS) != 0) {
                    advances[out - 1] += advances[i];
                    clusterEnds[out - 1] = clusterEnds[i];
                }
                continue;
            }
            cursiveParent[i] = out;
            if (i != out) {
                glyphIds[out] = glyphIds[i];
                clusters[out] = clusters[i];
                clusterEnds[out] = clusterEnds[i];
                orientations[out] = orientations[i];
                advances[out] = advances[i];
                xOffset[out] = xOffset[i];
                yOffset[out] = yOffset[i];
                featureMasks[out] = featureMasks[i];
                ligatureComponentCount[out] = ligatureComponentCount[i];
                attachment[out] = attachment[i] < 0 ? -1 : cursiveParent[attachment[i]];
            }
            out++;
        }
        size = out;
    }

}
