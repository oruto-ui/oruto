package org.glavo.oruto.conformance;

import org.glavo.oruto.font.*;
import org.jetbrains.annotations.*;
import java.util.List;

/// Separates substitution, cluster and positioning differences.
@NotNullByDefault
public record ShapingDiffResult(boolean glyphs, boolean clusters, long advanceError, long offsetError) {
    /// Allows one design unit for position rounding.
    public boolean passed() {
        return glyphs && clusters && advanceError <= 1 && offsetError <= 1;
    }

    /// Compares visual sequences, respecting explicit output omissions.
    public static ShapingDiffResult compare(List<ShapedGlyph> a, List<ShapedGlyph> b,
                                            boolean clusters, boolean positions) {
        boolean ids = a.size() == b.size(), indices = ids;
        long advance = 0, offset = 0;
        for (int i = 0; i < Math.min(a.size(), b.size()); i++) {
            var x = a.get(i);
            var y = b.get(i);
            ids &= x.id() == y.id();
            indices &= x.cluster() == y.cluster();
            if (positions) {
                advance = Math.max(advance, Math.max(Math.abs((long) x.xAdvance() - y.xAdvance()),
                        Math.abs((long) x.yAdvance() - y.yAdvance())));
                offset = Math.max(offset, Math.max(Math.abs((long) x.xOffset() - y.xOffset()),
                        Math.abs((long) x.yOffset() - y.yOffset())));
            }
        }
        return new ShapingDiffResult(ids, !clusters || indices, advance, offset);
    }
}
