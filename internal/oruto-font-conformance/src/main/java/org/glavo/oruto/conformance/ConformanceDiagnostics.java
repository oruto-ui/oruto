package org.glavo.oruto.conformance;

import java.util.*;
import java.util.stream.Collectors;
import org.glavo.oruto.font.*;
import org.jetbrains.annotations.*;
import org.lwjgl.util.freetype.FT_Outline;
import static org.glavo.oruto.font.internal.Bytes.*;

/// Compact replay context for live differential failures.
@NotNullByDefault
final class ConformanceDiagnostics {
    /// No instances.
    private ConformanceDiagnostics() {}

    /// Visual-order glyph string accepted by the frozen test reader.
    static String format(List<ShapedGlyph> glyphs) {
        return glyphs.stream().map(ShapedGlyph::toString).collect(Collectors.joining("|", "[", "]"));
    }

    /// Distinguishes substitution, cluster mapping and placement.
    static String shaping(ShapeCase run, ShapingDiffResult diff, List<ShapedGlyph> actual, List<ShapedGlyph> reference) {
        var input = run.text().codePoints().mapToObj(cp -> String.format(Locale.ROOT, "U+%04X", cp))
                .collect(Collectors.joining(","));
        var kind = !diff.glyphs() ? "GSUB" : !diff.clusters() ? "cluster" : "GPOS";
        return run.script() + " " + run.direction() + " " + input + " " + kind
                + " Oruto=" + format(actual) + " HarfBuzz=" + format(reference);
    }

    /// Identifies compound glyphs from the signed glyf contour count.
    private static boolean composite(FontFace face, int id) {
        if (!face.hasTrueTypeOutlines()) return false;
        var loca = Objects.requireNonNull(face.tableData(TableTag.LOCA));
        boolean shortOffsets = u16(Objects.requireNonNull(face.tableData(TableTag.HEAD)), 50) == 0;
        long start = shortOffsets ? 2L * u16(loca, 2L * id) : u32(loca, 4L * id);
        long end = shortOffsets ? 2L * u16(loca, 2L * id + 2) : u32(loca, 4L * id + 4);
        return end > start && s16(Objects.requireNonNull(face.tableData(TableTag.GLYF)), start) < 0;
    }

    /// Compares control boxes in a common coordinate system.
    static String outline(FontFace face, int id, int ppem, OutlineProbe actual, OutlineProbe reference,
                          FT_Outline points) {
        int unit = ppem == 0 ? 1 : 64;
        return "gid=" + id + " ppem=" + ppem + (face.hasCFFOutlines() ? " CFF" : " TT")
                + (composite(face, id) ? " composite" : "") + (face.isVariable() ? " variable" : "")
                + " Oruto=" + box(actual, 1) + " FreeType=" + box(reference, unit)
                + (ppem == 0 || face.hasCFFOutlines() ? "" : DecodedFont.firstDifference(actual.scratch, points));
    }

    /// Reports the contour count and all four bounds.
    private static String box(OutlineProbe probe, float unit) {
        return probe.contours + " contours [" + probe.left / unit + "," + probe.bottom / unit + ","
                + probe.right / unit + "," + probe.top / unit + "]";
    }
}
