package org.glavo.oruto.conformance;

import org.glavo.oruto.font.*;
import org.glavo.oruto.scene.SubpixelLayout;
import org.jetbrains.annotations.*;
import org.glavo.oruto.base.resource.VariationCoordinates;
import java.lang.foreign.MemorySegment;
import java.util.*;
import java.nio.ByteOrder;
import static java.lang.foreign.ValueLayout.*;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.freetype.*;
import static org.lwjgl.util.freetype.FreeType.*;

/// Single-threaded FreeType reference with one library and reusable outline callbacks.
@NotNullByDefault
public final class FreeTypeParityOracle implements AutoCloseable {
    /// Owned library handle.
    private final long library;
    /// Reference geometry.
    private final OutlineProbe reference = new OutlineProbe();
    /// Oruto geometry and raster scratch.
    private final OutlineProbe actual = new OutlineProbe();
    /// Native callbacks live until close.
    private final FT_Outline_Funcs callbacks;
    /// First differences for the current face.
    private final List<String> examples = new ArrayList<>();
    /// Total independent assertions.
    private int checks;
    /// Failed assertions.
    private int failures;
    /// Reusable mask storage.
    private float[] mask = new float[4096];

    /// Creates the library and binds non-throwing outline callbacks.
    public FreeTypeParityOracle() {
        try (var stack = MemoryStack.stackPush()) {
            var out = stack.mallocPointer(1);
            require(FT_Init_FreeType(out));
            library = out.get(0);
            var version = stack.malloc(Integer.BYTES).putInt(0, TT_INTERPRETER_VERSION_40);
            int error = FT_Property_Set(library, "truetype", "interpreter-version", version);
            if (error != 0) {
                FT_Done_FreeType(library);
                require(error);
            }
        }
        var bounds = reference;
        callbacks = FT_Outline_Funcs.calloc()
                .move_to((p, user) -> { bounds.contours++; return bounds.point(p); })
                .line_to((p, user) -> bounds.point(p))
                .conic_to((a, p, user) -> { bounds.point(a); return bounds.point(p); })
                .cubic_to((a, b, p, user) -> { bounds.point(a); bounds.point(b); return bounds.point(p); });
    }

    /// Releases native callback stubs and the library.
    @Override public void close() {
        callbacks.move_to().free();
        callbacks.line_to().free();
        callbacks.conic_to().free();
        callbacks.cubic_to().free();
        callbacks.free();
        require(FT_Done_FreeType(library));
    }

    /// Rejects native failures before any returned pointer is used.
    private static void require(int error) {
        if (error != 0) throw new IllegalArgumentException("FreeType error " + error);
    }

    /// Records differences without allocating a message on success.
    private void check(boolean ok, String kind, int id) {
        checks++;
        if (!ok) {
            failures++;
            if (examples.size() < 10) examples.add(kind + " " + id);
        }
    }

    /// Compares every face using the same decoded bytes for both implementations.
    public @Unmodifiable List<FontParityReport> compare(String name, byte[] bytes, List<VariationSetting> variations) {
        var fonts = FontCollection.parse(MemorySegment.ofArray(bytes));
        var data = DecodedFont.bytes(fonts);
        try (var arena = java.lang.foreign.Arena.ofConfined(); var stack = MemoryStack.stackPush()) {
            var pinned = arena.allocate(data.byteSize()).copyFrom(data).asByteBuffer();
            var reports = new ArrayList<FontParityReport>();
            var out = stack.mallocPointer(1);
            for (int i = 0; i < fonts.faceCount(); i++) {
                var font = fonts.face(i);
                require(FT_New_Memory_Face(library, pinned, i, out));
                var face = FT_Face.create(out.get(0));
                try {
                    if (!variations.isEmpty()) {
                        setVariations(face, variations);
                        font = font.withVariations(variations);
                    }
                    checks = failures = 0;
                    examples.clear();
                    compareMetrics(face, font);
                    compareCmap(face, font);
                    compareAdvances(face, font);
                    var coverage = new ArrayList<FontParityReport.Coverage>();
                    if (font.hasTrueTypeOutlines() || font.hasCffOutlines()) {
                        compareOutlines(face, font);
                        for (int size : new int[]{32, 12, 14, 16}) coverage.add(raster(face, font, size));
                    }
                    reports.add(new FontParityReport(name + "#" + i, font.hasCffOutlines(), checks, failures,
                            List.copyOf(examples), List.copyOf(coverage),
                            font.hasNativeHints() ? compareNativeHinting(face, font) : List.of()));
                } finally {
                    require(FT_Done_Face(face));
                }
            }
            return List.copyOf(reports);
        }
    }

    /// Supplies design coordinates in FreeType axis order, including defaults for omitted axes.
    private void setVariations(FT_Face face, List<VariationSetting> values) {
        try (var stack = MemoryStack.stackPush()) {
            var out = stack.mallocPointer(1);
            require(FT_Get_MM_Var(face, out));
            var design = FT_MM_Var.create(out.get(0));
            try {
                var coords = stack.mallocCLong(design.num_axis());
                for (var axis : design.axis()) {
                    long value = axis.def();
                    for (var v : values) {
                        if (v.tag().value() == (int) axis.tag()) value = Math.round(v.value() * 65536.0);
                    }
                    coords.put(value);
                }
                require(FT_Set_Var_Design_Coordinates(face, coords.flip()));
                var selected = stack.mallocCLong(design.num_axis());
                require(FT_Get_Var_Design_Coordinates(face, selected));
                for (int i = 0; i < design.num_axis(); i++) {
                    if (selected.get(i) != coords.get(i)) throw new IllegalArgumentException("Axis mismatch at " + i);
                }
            } finally {
                require(FT_Done_MM_Var(library, design));
            }
        }
    }

    /// Compares design metrics including the typographic line gap.
    private void compareMetrics(FT_Face face, FontFace font) {
        var m = font.metrics();
        check(m.unitsPerEm() == face.units_per_EM(), "unitsPerEm", m.unitsPerEm());
        check(font.glyphCount() == face.num_glyphs(), "glyphCount", font.glyphCount());
        check(m.ascent() == face.ascender(), "ascent", m.ascent());
        check(m.descent() == face.descender(), "descent", m.descent());
        check(m.lineGap() == face.height() - face.ascender() + face.descender(), "lineGap", m.lineGap());
    }

    /// Checks the union of mapped Unicode scalars without counting absent characters as passes.
    private void compareCmap(FT_Face face, FontFace font) {
        try (var stack = MemoryStack.stackPush()) {
            var id = stack.mallocInt(1);
            long next = FT_Get_First_Char(face, id);
            for (int cp = 0; cp <= Character.MAX_CODE_POINT; cp++) {
                int glyph = font.glyphId(cp);
                if (glyph != 0 || cp == next) check(glyph == FT_Get_Char_Index(face, cp), "cmap", cp);
                if (cp == next) next = FT_Get_Next_Char(face, cp, id);
            }
        }
    }

    /// Checks exact design advances and rounded 26.6 advances at 32 pixels.
    private void compareAdvances(FT_Face face, FontFace font) {
        require(FT_Set_Pixel_Sizes(face, 0, 32));
        var slot = face.glyph();
        for (int id = 0; id < font.glyphCount(); id++) {
            require(FT_Load_Glyph(face, id, FT_LOAD_NO_SCALE | FT_LOAD_NO_HINTING));
            check(slot.metrics().horiAdvance() == font.horizontalAdvance(id), "advance", id);
            require(FT_Load_Glyph(face, id, FT_LOAD_NO_HINTING | FT_LOAD_NO_BITMAP));
            // FreeType rounds the two phantom points independently in 26.6 pixels.
            long scaled = Math.round(font.scaledHorizontalAdvance(id, 32) * 64);
            check(Math.abs(slot.metrics().horiAdvance() - scaled) <= 1, "scaled", id);
        }
    }

    /// FreeType shifts TrueType coordinates by the left phantom point before decomposition.
    private static int originShift(FontFace font, int id) {
        if (!font.hasTrueTypeOutlines()) return 0;
        // The glyf header stores the default box, so pair it with the default bearing.
        font = font.withVariations(VariationCoordinates.DEFAULT);
        id = DecodedFont.horizontalMetricSource(font, id);
        var head = Objects.requireNonNull(font.tableData(TableTag.HEAD));
        var loca = Objects.requireNonNull(font.tableData(TableTag.LOCA));
        var glyf = Objects.requireNonNull(font.tableData(TableTag.GLYF));
        var word = JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
        long start = head.get(word, 50) == 0 ? 2L * Short.toUnsignedInt(loca.get(word, 2L * id))
                : Integer.toUnsignedLong(loca.get(JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN), 4L * id));
        long end = head.get(word, 50) == 0 ? 2L * Short.toUnsignedInt(loca.get(word, 2L * (id + 1)))
                : Integer.toUnsignedLong(loca.get(JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN), 4L * (id + 1)));
        return font.leftSideBearing(id) - (end == start ? 0 : glyf.get(word, start + 2));
    }

    /// Compares decomposed geometry including empty glyphs.
    private void compareOutlines(FT_Face face, FontFace font) {
        for (int id = 0; id < font.glyphCount(); id++) {
            require(FT_Load_Glyph(face, id, FT_LOAD_NO_SCALE | FT_LOAD_NO_HINTING));
            reference.reset();
            require(FT_Outline_Decompose(face.glyph().outline(), callbacks, 0));
            actual.measure(font, id);
            if (actual.contours > 0) {
                int shift = originShift(font, id);
                actual.left += shift;
                actual.right += shift;
            }
            boolean match = actual.matches(reference, font.unitsPerEm() * 0.001f);
            check(match, !match && examples.size() < 10
                    ? ConformanceDiagnostics.outline(font, id, 0, actual, reference, face.glyph().outline()) : "outline", id);
        }
    }

    /// Enables FreeType oversampling for coincident contours, including those formed by variation.
    static boolean prepareOverlap(FT_Outline outline) {
        if (outline.n_contours() < 2) return false;
        if ((outline.flags() & FT_OUTLINE_OVERLAP) != 0) return true;
        var ends = outline.contours();
        var points = outline.points();
        var tags = outline.tags();
        for (int i = 1; i < ends.limit(); i++) {
            int start = ends.get(i - 1) + 1;
            int length = ends.get(i) + 1 - start;
            // A closed path through fewer than three points cannot enclose ink.
            if (length < 3) continue;
            for (int j = 0; j < i; j++) {
                int other = j == 0 ? 0 : ends.get(j - 1) + 1;
                if (ends.get(j) + 1 - other != length) continue;
                int k = 0;
                for (; k < length; k++) {
                    var a = points.get(start + k);
                    var b = points.get(other + k);
                    if (a.x() != b.x() || a.y() != b.y()
                            || (tags.get(start + k) & 3) != (tags.get(other + k) & 3)) break;
                }
                if (k == length) {
                    // LWJGL exposes only a getter. Update the loaded slot, never the font bytes.
                    MemoryUtil.memPutInt(outline.address() + FT_Outline.FLAGS, outline.flags() | FT_OUTLINE_OVERLAP);
                    return true;
                }
            }
        }
        return false;
    }

    /// Uses a common pixel origin and one-pixel fringe around both ink boxes.
    private FontParityReport.Coverage raster(FT_Face face, FontFace font, int size) {
        boolean hinted = size != 32;
        boolean compactLight = hinted && font.hasCffOutlines();
        int compactDifferences = 0;
        int flags = FT_LOAD_NO_BITMAP | (hinted ? FT_LOAD_TARGET_LIGHT : FT_LOAD_NO_HINTING);
        require(FT_Set_Pixel_Sizes(face, 0, size));
        var slot = face.glyph();
        int count = 0, peak = 0, topDelta = 0, baselineDelta = 0, xHeightDelta = -1;
        int oversampled = 0, rasterFailures = 0, overlapping = 0, overlapRecoveries = 0;
        int xGlyph = font.glyphId('x');
        long squared = 0, pixels = 0;
        double worst = 0;
        for (int id = 0; id < font.glyphCount(); id++) {
            require(FT_Load_Glyph(face, id, flags));
            if (compactLight) {
                actual.measureHinted(font, id, size, OutlineHinting.AUTO_LIGHT);
                // Compare the original point array before rendering replaces the slot outline.
                if ((actual.contours != 0 || slot.outline().n_contours() != 0)
                        && actual.compactDelta(slot.outline()) != 0) compactDifferences++;
            }
            if (prepareOverlap(slot.outline())) oversampled++;
            require(FT_Render_Glyph(slot, FT_RENDER_MODE_NORMAL));
            var bitmap = slot.bitmap();
            int w = bitmap.width(), h = bitmap.rows(), pitch = bitmap.pitch();
            actual.measure(font, id);
            if (actual.contours == 0 && w * h == 0) continue;
            float k = (float) size / font.unitsPerEm();
            int origin = actual.contours == 0 ? 0 : originShift(font, id);
            // Light outlines already include the design-space phantom point translation.
            float shift = hinted ? 0 : FT_MulFix(origin, face.size().metrics().x_scale()) / 64f;
            int left = slot.bitmap_left(), top = -slot.bitmap_top();
            int x = 1 - Math.min(left, (int) Math.floor(actual.left * k + shift));
            int y = 1 - Math.min(top, (int) Math.floor(-actual.top * k));
            int width = x + Math.max(left + w, (int) Math.ceil(actual.right * k + shift)) + 1;
            int height = y + Math.max(top + h, (int) Math.ceil(-actual.bottom * k)) + 1;
            int area = Math.multiplyExact(width, height);
            if (mask.length < area) mask = new float[area];
            actual.render(font, id, size, x + shift, y, width, height, mask,
                    hinted ? OutlineHinting.AUTO_LIGHT : OutlineHinting.NONE, false);
            @Nullable var data = bitmap.buffer(Math.abs(pitch) * h);
            long error = 0;
            int first = height, last = -1;
            int referenceFirst = height, referenceLast = -1;
            for (int row = 0; row < height; row++) {
                int j = row - y - top;
                for (int col = 0; col < width; col++) {
                    int i = col - x - left;
                    int expected = i < 0 || i >= w || j < 0 || j >= h ? 0 :
                            Objects.requireNonNull(data).get((pitch < 0 ? h - j - 1 : j) * Math.abs(pitch) + i) & 255;
                    if (expected > 0) {
                        referenceFirst = Math.min(referenceFirst, row);
                        referenceLast = row;
                    }
                    int value = Math.round(mask[row * width + col] * 255);
                    if (value > 0) {
                        first = Math.min(row, first);
                        last = row;
                    }
                    int delta = Math.abs(expected - value);
                    peak = Math.max(peak, delta);
                    error += (long) delta * delta;
                }
            }
            if (last >= 0 && referenceLast >= 0) {
                int upper = Math.abs(first - referenceFirst);
                if (id == xGlyph && id != 0) xHeightDelta = upper;
                topDelta = Math.max(topDelta, upper);
                baselineDelta = Math.max(baselineDelta, Math.abs(last - referenceLast));
            }
            count++;
            squared += error;
            pixels += area;
            double mse = (double) error / area;
            worst = Math.max(worst, mse);
            // Require at least 26 dB per glyph, including the one-pixel fringe.
            if (!hinted) {
                double limit = 255 * 255 / Math.pow(10, 2.6);
                if (mse > limit) {
                    rasterFailures++;
                    require(FT_Load_Glyph(face, id, flags));
                    if (OutlineOverlap.detect(slot.outline())) overlapping++;
                    double alternate = overlapError(slot, x, y, width, height);
                    if (alternate <= limit) overlapRecoveries++;
                    check(false, String.format(Locale.ROOT, "raster MSE %.2f (oversampled %.2f) gid", mse, alternate), id);
                } else check(true, "raster", id);
            }
        }
        return new FontParityReport.Coverage(size, count, peak, (double) squared / Math.max(1, pixels),
                worst, topDelta, baselineDelta, xHeightDelta, oversampled, rasterFailures, overlapping, overlapRecoveries, compactDifferences);
    }

    /// Diagnostic second rendering on the same pixel grid. The original failure remains in the score.
    private double overlapError(FT_GlyphSlot slot, int x, int y, int width, int height) {
        var outline = slot.outline();
        MemoryUtil.memPutInt(outline.address() + FT_Outline.FLAGS, outline.flags() | FT_OUTLINE_OVERLAP);
        require(FT_Render_Glyph(slot, FT_RENDER_MODE_NORMAL));
        var bitmap = slot.bitmap();
        int w = bitmap.width(), h = bitmap.rows(), pitch = bitmap.pitch();
        int left = slot.bitmap_left() + x, top = y - slot.bitmap_top();
        if (left < 0 || top < 0 || left + w > width || top + h > height) return Double.POSITIVE_INFINITY;
        @Nullable var data = bitmap.buffer(Math.abs(pitch) * h);
        long squared = 0;
        for (int row = 0; row < height; row++) {
            int j = row - top;
            for (int col = 0; col < width; col++) {
                int i = col - left;
                int expected = i < 0 || i >= w || j < 0 || j >= h ? 0 :
                        Objects.requireNonNull(data).get((pitch < 0 ? h - j - 1 : j) * Math.abs(pitch) + i) & 255;
                int delta = expected - Math.round(mask[row * width + col] * 255);
                squared += (long) delta * delta;
            }
        }
        return (double) squared / (width * height);
    }

    /// Compares the same glyph set in NORMAL and LCD rendering modes at six device sizes.
    private @Unmodifiable List<FontParityReport.NativeCoverage> compareNativeHinting(FT_Face face, FontFace font) {
        var rows = new ArrayList<FontParityReport.NativeCoverage>();
        for (int size : new int[]{10, 12, 14, 16, 20, 24}) {
            require(FT_Set_Pixel_Sizes(face, 0, size));
            var slot = face.glyph();
            int glyphs = 0, fallbacks = 0, different = 0, topology = 0, first = -1, fittedPeak = 0;
            String diagnostic = "";
            float maxPoint = 0, maxBounds = 0;
            var gray = new Errors();
            var lcd = new Errors();
            for (int id = 0; id < font.glyphCount(); id++) {
                require(FT_Load_Glyph(face, id, FT_LOAD_DEFAULT | FT_LOAD_TARGET_NORMAL | FT_LOAD_NO_BITMAP));
                reference.reset();
                require(FT_Outline_Decompose(slot.outline(), callbacks, 0));
                actual.measureHinted(font, id, size, OutlineHinting.SMOOTH);
                if (actual.contours == 0 && reference.contours == 0) continue;
                glyphs++;
                boolean fitted = font.hasCffOutlines() || DecodedFont.fitted(actual.scratch);
                if (!fitted) fallbacks++;
                float delta = font.hasCffOutlines() ? actual.compactDelta(slot.outline())
                        : fitted ? DecodedFont.pointDelta(actual.scratch, slot.outline()) : 0;
                if (Float.isNaN(delta)) topology++;
                else maxPoint = Math.max(maxPoint, delta);
                float bounds = 0;
                if (fitted && actual.contours != 0 && reference.contours != 0) {
                    bounds = Math.max(Math.max(Math.abs(actual.left - reference.left / 64),
                            Math.abs(actual.right - reference.right / 64)),
                            Math.max(Math.abs(actual.top - reference.top / 64),
                                    Math.abs(actual.bottom - reference.bottom / 64)));
                    maxBounds = Math.max(maxBounds, bounds);
                }
                if (delta > 1f / 32 || bounds > 1f / 32 || Float.isNaN(delta)) {
                    different++;
                    if (first < 0) {
                        first = id;
                        diagnostic = ConformanceDiagnostics.outline(font, id, size, actual, reference, slot.outline());
                    }
                }
                if (actual.contours == 0) continue;
                int grayPeak = compareMask(slot, font, id, size, false, gray);
                require(FT_Load_Glyph(face, id, FT_LOAD_DEFAULT | FT_LOAD_TARGET_NORMAL | FT_LOAD_NO_BITMAP));
                int lcdPeak = compareMask(slot, font, id, size, true, lcd);
                if (fitted) fittedPeak = Math.max(fittedPeak, Math.max(grayPeak, lcdPeak));
            }
            rows.add(new FontParityReport.NativeCoverage(size, glyphs, fallbacks, different, topology, maxPoint, maxBounds,
                    gray.mse(), gray.peak, lcd.mse(), lcd.peak, fittedPeak, first, diagnostic));
        }
        return List.copyOf(rows);
    }

    /// Byte coverage errors accumulated over the union of both ink boxes.
    @NotNullByDefault
    private static final class Errors {
        /// Sample count and squared differences.
        long count, sum;
        /// Largest absolute error.
        int peak;
        /// Mean squared error per channel.
        double mse() { return (double) sum / Math.max(1, count); }
    }

    /// Rasterizes with identical pixel origins and the renderer's LCD sampling policy.
    private int compareMask(FT_GlyphSlot slot, FontFace font, int id, int size, boolean lcd, Errors errors) {
        prepareOverlap(slot.outline());
        require(FT_Render_Glyph(slot, lcd ? FT_RENDER_MODE_LCD : FT_RENDER_MODE_NORMAL));
        var bitmap = slot.bitmap();
        int w = bitmap.width(), h = bitmap.rows(), pitch = bitmap.pitch(), channels = lcd ? 3 : 1;
        int left = slot.bitmap_left(), top = -slot.bitmap_top();
        int x = 2 - Math.min(left, (int) Math.floor(actual.left));
        int y = 1 - Math.min(top, (int) Math.floor(-actual.top));
        int width = x + Math.max(left + w / channels, (int) Math.ceil(actual.right)) + 2;
        int height = y + Math.max(top + h, (int) Math.ceil(-actual.bottom)) + 1;
        int stride = Math.multiplyExact(width, channels), area = Math.multiplyExact(stride, height);
        if (area > 16_777_216) throw new IllegalArgumentException("Excessive glyph bounds");
        if (mask.length < area) mask = new float[area];
        boolean resolved = actual.render(font, id, size, x, y, width, height, mask, OutlineHinting.SMOOTH, lcd);
        @Nullable var data = bitmap.buffer(Math.abs(pitch) * h);
        int peak = 0;
        for (int row = 0; row < height; row++) {
            int j = row - y - top;
            for (int col = 0; col < stride; col++) {
                int i = col - (x + left) * channels;
                int expected = i < 0 || i >= w || j < 0 || j >= h ? 0 :
                        Objects.requireNonNull(data).get((pitch < 0 ? h - j - 1 : j) * Math.abs(pitch) + i) & 255;
                int p = row * stride + col;
                int value = lcd && !resolved && col > 0 && col + 1 < stride
                        ? SubpixelLayout.filter(mask, p) : Math.round(mask[p] * 255);
                int d = Math.abs(value - expected);
                peak = Math.max(peak, d);
                errors.sum += (long) d * d;
            }
        }
        errors.peak = Math.max(errors.peak, peak);
        errors.count += area;
        return peak;
    }
}
