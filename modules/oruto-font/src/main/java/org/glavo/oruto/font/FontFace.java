package org.glavo.oruto.font;

import org.glavo.oruto.font.internal.hint.*;
import org.glavo.oruto.font.internal.autohint.*;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.font.color.*;
import org.glavo.oruto.font.table.GdefTable;
import org.glavo.oruto.font.table.GposTable;
import java.util.concurrent.atomic.AtomicReferenceArray;
import org.glavo.oruto.font.table.GsubTable;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.List;
import org.jetbrains.annotations.Unmodifiable;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.font.TableTag.*;
import static org.glavo.oruto.font.internal.Bytes.*;

/// Immutable face over borrowed storage. Keep the source alive and unchanged.
/// Share only storage accessible to all reader threads and use one scratch per active outline.
@NotNullByDefault
public final class FontFace {
    /// Script classification shared by all coordinates of this font.
    private volatile int @Nullable @Unmodifiable [] hintScripts;
    /// TrueType alignment metrics indexed by writing system.
    private volatile @Nullable AtomicReferenceArray<@Nullable LightMetrics> lightMetrics;
    /// Shared lazy bytecode definitions and per-instance size cache.
    private volatile @Nullable TrueTypeFontProgram fontProgram;
    /// Prepared sizes for this variation instance.
    private volatile @Nullable TrueTypeProgramCache hintCache;
    /// Unknown, absent or present instruction status on the origin.
    private volatile int instructionStatus;
    /// Optional grid-fitting ranges.
    private final @Nullable MemorySegment gasp;

    /// Original file, including any TTC prefix.
    private final MemorySegment data;
    /// Offset table within the file.
    private final long directory;
    /// Collection index and number of glyphs.
    private final int faceIndex, glyphCount;
    /// Design metrics.
    private final FontMetrics metrics;
    /// Classification.
    private final FontStyle style;
    /// OS/2 coverage hints shared by all instances of the face.
    private final long unicodeRangeLo, unicodeRangeHi, codePageRange;
    /// Embedding rights.
    private final FontEmbeddingLicense license;
    /// Selected character maps.
    private final CharacterMap cmap;
    /// Horizontal metric records.
    private final MemorySegment horizontal;
    /// Optional mixed-script baseline directory.
    private final @Nullable MemorySegment baseData;
    /// Shared validation of BASE axis records.
    private volatile @Nullable BaseTable baseTable;
    /// Embedded SVG document data, validated on first lookup.
    private final @Nullable MemorySegment svg;
    /// Parsed document ranges shared by all variations.
    private volatile @Nullable SVGTable svgTable;
    /// Optional vertical metrics, legacy kerning, color, and bitmap tables.
    final @Nullable MemorySegment vertical, kern, vorg, colr, cpal, sbix, cbdt, cblc;
    /// Cached palette view populated lazily so parse tolerates stub CPAL tables.
    private volatile @Nullable ColorPalette cachedPalette;
    /// Long metric counts.
    private final int hCount, vCount;
    /// Borrowed compact outlines, interpreted only on demand.
    private final @Nullable MemorySegment cff;
    /// TrueType outline reader.
    private final @Nullable TrueType outlines;
    /// Glyph properties.
    private final @Nullable GdefTable gdef;
    /// Shared GDEF bytes for allocation-free VariationIndex resolution.
    private final @Nullable MemorySegment definition;
    /// Substitution view.
    private final @Nullable GsubTable gsub;
    /// Positioning view.
    private final @Nullable GposTable gpos;

    /// Shared axis and variation directory.
    private final @Nullable Variations design;
    /// Default face for absolute instance selection.
    private final FontFace origin;
    /// Normalized design position.
    private final VariationCoordinates coords;

    /// Opens the first face.
    public static FontFace parse(MemorySegment data) {
        return parse(data, 0);
    }

    /// Opens a face by its zero-based collection index.
    public static FontFace parse(MemorySegment data, int faceIndex) {
        return FontCollection.parse(data).face(faceIndex);
    }

    /// Reads scalar metadata and retains only frequently used table views.
    FontFace(MemorySegment data, long directory, int faceIndex) {
        this.data = data;
        this.directory = directory;
        this.faceIndex = faceIndex;
        var head = required(HEAD);
        int units = u16(head, 18);
        require(units >= 16 && units <= 16384);
        glyphCount = u16(required(MAXP), 4);
        require(glyphCount > 0);
        int left = s16(head, 36), bottom = s16(head, 38), right = s16(head, 40), top = s16(head, 42);
        require(left <= right && bottom <= top);
        int mac = u16(head, 44);
        var hhea = required(HHEA);
        horizontal = required(HMTX);
        hCount = metricCount(hhea, horizontal);
        vorg = tableData(VORG);
        if (vorg != null) {
            if (vorg.byteSize() < 8 || u16(vorg, 0) != 1 || u16(vorg, 2) != 0
                    || vorg.byteSize() < 8 + 4L * u16(vorg, 6))
                throw new CorruptFontException("Invalid VORG header");
            int previous = -1;
            for (int i = 0; i < u16(vorg, 6); i++) {
                int id = u16(vorg, 8 + i * 4);
                if (id <= previous || id >= glyphCount) throw new CorruptFontException("Invalid VORG glyph index");
                previous = id;
            }
        }
        vertical = hasVerticalMetrics() ? required(VMTX) : null;
        vCount = vertical == null ? 0 : metricCount(required(VHEA), vertical);
        @Nullable MemorySegment os = tableData(OS2);
        @Nullable MemorySegment post = tableData(POST);
        unicodeRangeLo = rangePair(os, 42);
        unicodeRangeHi = rangePair(os, 50);
        codePageRange = codePageRange(os);
        boolean typo = os != null && os.byteSize() >= 74 && (u16(os, 62) & 128) != 0;
        boolean heights = os != null && os.byteSize() >= 90 && u16(os, 0) >= 2;
        metrics = new FontMetrics(units, typo ? s16(os, 68) : s16(hhea, 4),
                typo ? s16(os, 70) : s16(hhea, 6), typo ? s16(os, 72) : s16(hhea, 8),
                heights ? s16(os, 88) : 0, heights ? s16(os, 86) : 0,
                decorationMetric(post, 8, -units / 10), decorationMetric(post, 10, Math.max(1, units / 20)),
                decorationMetric(os, 28, units * 3 / 10), decorationMetric(os, 26, Math.max(1, units / 20)),
                Rect.ofLTRB(left, bottom, right, top));
        style = style(mac, os, post);
        license = new FontEmbeddingLicense(os == null || os.byteSize() < 10 ? 0 : u16(os, 8));
        cmap = new CharacterMap(tableData(CMAP));
        kern = tableData(KERN);
        colr = tableData(COLR);
        cpal = tableData(CPAL);
        baseData = tableData(BASE);
        svg = tableData(SVG);
        sbix = tableData(SBIX);
        cbdt = tableData(CBDT);
        cblc = tableData(CBLC);
        require(hasTable(GLYF) == hasTable(LOCA));
        outlines = hasTable(GLYF) ? new TrueType(required(GLYF), required(LOCA), s16(head, 50), glyphCount) : null;
        gasp = outlines == null ? null : tableData(GASP);
        cff = hasTable(CFF2) ? required(CFF2) : tableData(CFF);
        definition = tableData(GDEF);
        gdef = definition == null ? null : new GdefTable(definition);
        gsub = hasTable(GSUB) ? new GsubTable(required(GSUB)) : null;
        gpos = hasTable(GPOS) ? new GposTable(required(GPOS)) : null;
        design = hasTable(FVAR) ? new Variations(this,required(FVAR)) : null;
        origin = this;
        coords = VariationCoordinates.DEFAULT;
    }

    /// Shares table readers and resource identity across the design space.
    private FontFace(FontFace source, Variations design, VariationCoordinates coords) {
        origin = source;
        this.design = design;
        this.coords = coords;
        data = source.data;
        directory = source.directory;
        faceIndex = source.faceIndex;
        glyphCount = source.glyphCount;
        style = source.style;
        unicodeRangeLo = source.unicodeRangeLo;
        unicodeRangeHi = source.unicodeRangeHi;
        codePageRange = source.codePageRange;
        license = source.license;
        cmap = source.cmap;
        horizontal = source.horizontal;
        vertical = source.vertical;
        vorg = source.vorg;
        kern = source.kern;
        colr = source.colr;
        cpal = source.cpal;
        baseData = source.baseData;
        svg = source.svg;
        sbix = source.sbix;
        cbdt = source.cbdt;
        cblc = source.cblc;
        cachedPalette = source.cachedPalette;
        hCount = source.hCount;
        vCount = source.vCount;
        cff = source.cff;
        gasp = source.gasp;
        definition = source.definition;
        gdef = source.gdef;
        gsub = source.gsub;
        gpos = source.gpos == null ? null : new GposTable(required(GPOS), this);
        metrics = design.global == null ? source.metrics : VariationStore.metrics(design.global,source.metrics,coords);
        outlines = source.outlines == null || design.outlines == null ? source.outlines
                : new TrueType(source.outlines,design.outlines,coords);
    }

    /// Whether the face declares design axes.
    public boolean isVariable() { return design != null; }

    /// Ordered fvar axis definitions.
    public @Unmodifiable List<VariationAxis> variationAxes() { return design == null ? List.of() : design.axes; }

    /// Named fvar positions.
    public @Unmodifiable List<NamedInstance> namedInstances() { return design == null ? List.of() : design.instances; }

    /// Canonical coordinates for shaping and raster cache keys.
    public VariationCoordinates variations() { return coords; }

    /// Full fvar-order tuple including implicit zeros.
    public short @Unmodifiable [] normalizedVariationCoordsF2Dot14() {
        short[] result = new short[variationAxes().size()];
        for (int i=0;i<result.length;i++) result[i] = coords.coordF2Dot14(i);
        return result;
    }

    /// Selects a single axis without allocating a varargs array.
    public FontFace withVariations(VariationSetting setting) {
        return design == null ? this : withVariations(design.normalize(coords,List.of(),setting));
    }

    /// Overrides selected user-space axes.
    public FontFace withVariations(VariationSetting... values) { return withVariations(List.of(values)); }

    /// Unknown axes are ignored.
    public FontFace withVariations(List<VariationSetting> values) {
        return design == null || values.isEmpty() ? this : withVariations(design.normalize(coords,values,null));
    }

    /// Selects an already normalized position without applying avar again.
    public FontFace withVariations(VariationCoordinates position) {
        if (design == null || coords.equals(position)) return this;
        if (position.isDefault()) return origin;
        if (position.axisCount() > design.axes.size()) throw new IllegalArgumentException("Excess variation axes");
        @Nullable var last = design.recent;
        if (last != null && last.coords.equals(position)) return last;
        var selected = new FontFace(origin, design, position);
        design.recent = selected;
        return selected;
    }

    /// HVAR and VVAR take precedence over phantom point interpolation.
    private int adjustment(int glyph, boolean upright, boolean bearing) {
        if (design == null || coords.isDefault()) return 0;
        @Nullable var table = upright ? design.vertical : design.horizontal;
        if (table != null && (!bearing || u32(table,12)!=0))
            return VariationStore.metric(table,glyph,bearing,coords);
        return outlines == null ? 0 : outlines.metric(glyph,upright,bearing);
    }

    /// Checks both the long records and the trailing bearings.
    private int metricCount(MemorySegment header, MemorySegment records) {
        int n = u16(header, 34);
        require(n > 0 && n <= glyphCount);
        range(records, 0, 2L * (n + glyphCount));
        return n;
    }

    /// Reads classification without touching layout tables or outline offsets.
    static FontStyle style(int mac, @Nullable MemorySegment os, @Nullable MemorySegment post) {
        int selection = os == null || os.byteSize() < 64 ? 0 : u16(os, 62);
        return new FontStyle(os == null || os.byteSize() < 6 ? ((mac & 1) != 0 ? 700 : 400) : u16(os, 4),
                os == null || os.byteSize() < 8 ? 5 : u16(os, 6), (selection & 1) != 0 || (mac & 2) != 0,
                (selection & 512) != 0, post != null && post.byteSize() >= 16 && word(post, 12) != 0);
    }

    /// Missing and zero metrics use em-relative defaults. Thickness must be positive.
    private static int decorationMetric(@Nullable MemorySegment table, int offset, int fallback) {
        int value = table == null || table.byteSize() < offset + 2 ? 0 : s16(table, offset);
        return value == 0 || value < 0 && (offset == 10 || offset == 26) ? fallback : value;
    }

    /// OS/2 stores the lower-numbered flags in the first big-endian word.
    static long rangePair(@Nullable MemorySegment os, int offset) {
        return os == null || os.byteSize() < offset + 8 ? 0L : u32(os, offset) | u32(os, offset + 4) << 32;
    }

    /// Version zero has no code page flags.
    static long codePageRange(@Nullable MemorySegment os) {
        return os == null || os.byteSize() < 86 || u16(os, 0) < 1 ? 0L : rangePair(os, 78);
    }

    /// Unicode range bits 0 through 63.
    public long unicodeRangeLo() { return unicodeRangeLo; }

    /// Unicode range bits 64 through 127.
    public long unicodeRangeHi() { return unicodeRangeHi; }

    /// Code page range bits 0 through 63.
    public long codePageRange() { return codePageRange; }

    /// Finds a directory record without requiring sorted tags.
    private static long record(MemorySegment data, long directory, TableTag tag) {
        int n = u16(data, directory + 4);
        for (int i = 0; i < n; i++) {
            long p = directory + 12 + i * 16L;
            if (word(data, p) == tag.value()) return p;
        }
        return -1;
    }

    /// Whether the directory contains this table.
    public boolean hasTable(TableTag tag) {
        return record(data, directory, tag) >= 0;
    }

    /// Returns a borrowed read-only slice or null for an absent table.
    public @Nullable MemorySegment tableData(TableTag tag) {
        return table(data, directory, tag);
    }

    /// Returns one borrowed table for the directory scanner or a full face.
    static @Nullable MemorySegment table(MemorySegment data, long directory, TableTag tag) {
        long p = record(data, directory, tag);
        return p < 0 ? null : slice(data, u32(data, p + 8), u32(data, p + 12));
    }

    /// Rejects missing mandatory data.
    private MemorySegment required(TableTag tag) {
        @Nullable MemorySegment table = tableData(tag);
        if (table == null) throw new CorruptFontException("Missing " + tag);
        return table;
    }

    /// Collection index.
    public int faceIndex() {
        return faceIndex;
    }

    /// Number of addressable glyphs.
    public int glyphCount() {
        return glyphCount;
    }

    /// Design units per em.
    public int unitsPerEm() {
        return metrics.unitsPerEm();
    }

    /// Unscaled face metrics.
    public FontMetrics metrics() {
        return metrics;
    }

    /// Weight, width and style.
    public FontStyle style() {
        return style;
    }

    /// Embedding flags, defaulting to zero without OS/2.
    public FontEmbeddingLicense embeddingLicense() {
        return license;
    }

    /// Both glyf and loca are present.
    public boolean hasTrueTypeOutlines() {
        return outlines != null;
    }

    /// A CFF or CFF2 table is present.
    public boolean hasCFFOutlines() {
        return hasTable(CFF) || hasTable(CFF2);
    }

    /// Whether the font contains a BASE table.
    public boolean hasBaselineTable() { return baseData != null; }

    /// Opens shared baseline directories on first use.
    private BaseTable baselines() {
        @Nullable var table = origin.baseTable;
        if (table == null) synchronized (origin) {
            table = origin.baseTable;
            if (table == null) origin.baseTable = table = new BaseTable(Objects.requireNonNull(baseData));
        }
        return table;
    }

    /// Returns the script's dominant baseline tag (or its {@code DFLT} fallback) declared by {@code BASE}, if present.
    /// This identifies the script's natural baseline rather than shifting the glyph coordinate origin.
    public @Nullable BaselineTag defaultBaseline(String openTypeScriptTag, boolean vertical) {
        return baseData == null ? null : baselines().defaultBaseline(openTypeScriptTag, vertical);
    }

    /// Returns the unhinted {@code BASE} coordinate in design units at this instance's variation settings,
    /// relative to the axis origin ({@code y = 0} for horizontal {@code HorizAxis}; left em-box edge {@code x = 0}
    /// for vertical {@code VertAxis}), rather than relative to {@link #defaultBaseline(String, boolean)}.
    public java.util.OptionalInt baselineOffset(BaselineTag baseline, String openTypeScriptTag, boolean vertical) {
        return baseData == null ? java.util.OptionalInt.empty()
                : baselines().baseline(baseline, openTypeScriptTag, vertical, coords);
    }

    /// Whether the face contains embedded vector artwork.
    public boolean hasSVGOutlines() { return svg != null; }

    /// Returns the lazily validated document directory.
    private SVGTable svgDirectory() {
        @Nullable var table = origin.svgTable;
        if (table == null) synchronized (origin) {
            table = origin.svgTable;
            if (table == null) origin.svgTable = table = new SVGTable(Objects.requireNonNull(svg), glyphCount);
        }
        return table;
    }

    /// Checks whether a glyph is covered by an SVG record without decoding XML.
    public boolean hasSVGGlyph(int glyphId) {
        Objects.checkIndex(glyphId, glyphCount);
        return svg != null && svgDirectory().hasGlyph(glyphId);
    }

    /// Returns the decoded document shared by the glyph range, or null when absent.
    public @Nullable SVGGlyphDocument findSVGGlyph(int glyphId) {
        Objects.checkIndex(glyphId, glyphCount);
        return svg == null ? null : svgDirectory().find(glyphId);
    }

    /// Reports whether the face advertises COLR, SVG or bitmap artwork for any glyph.
    public boolean hasColorArtwork() {
        return hasColorOutlines() || hasSVGOutlines() || hasBitmapStrikes();
    }

    /// Both color layers and palettes are present.
    public boolean hasColorOutlines() {
        return colr != null && cpal != null;
    }

    /// Embedded bitmap data is available.
    public boolean hasBitmapStrikes() {
        return sbix != null || cbdt != null && cblc != null;
    }

    /// Vertical metrics are available.
    public boolean hasVerticalMetrics() {
        return hasTable(VHEA) && hasTable(VMTX);
    }

    /// Optional glyph definitions.
    public @Nullable GdefTable gdef() {
        return gdef;
    }

    /// Optional substitutions.
    public @Nullable GsubTable gsub() {
        return gsub;
    }

    /// Optional positioning.
    public @Nullable GposTable gpos() {
        return gpos;
    }

    /// Typographic family, falling back to the legacy family.
    public @Nullable String familyName() {
        return familyName(tableData(NAME));
    }

    /// Both scanners and full faces prefer the typographic family.
    static @Nullable String familyName(@Nullable MemorySegment names) {
        @Nullable String value = name(names, 16);
        return value == null || value.isBlank() ? name(names, 1) : value;
    }

    /// Distinct typographic and legacy family names in name-table order.
    public @Unmodifiable List<String> localizedFamilies() {
        return localizedFamilies(tableData(NAME));
    }

    /// Malformed alternate records do not disqualify an otherwise usable family.
    static @Unmodifiable List<String> localizedFamilies(@Nullable MemorySegment names) {
        if (names == null) return List.of();
        int count = u16(names, 2), storage = u16(names, 4);
        range(names, 6, 12L * count);
        var families = new LinkedHashSet<String>();
        for (int i = 0; i < count; i++) {
            int p = 6 + i * 12;
            int id = u16(names, p + 6);
            if ((id != 1 && id != 16) || nameRank(names, p) == 0) continue;
            int length = u16(names, p + 8), start = storage + u16(names, p + 10);
            if ((length & 1) != 0 || start + length > names.byteSize()) continue;
            var text = decodeName(names, start, length);
            if (!text.isBlank()) families.add(text);
        }
        return List.copyOf(families);
    }

    /// Typographic style, falling back to the legacy subfamily.
    public @Nullable String subfamilyName() {
        @Nullable String value = name(17);
        return value == null || value.isBlank() ? name(2) : value;
    }

    /// Full font name.
    public @Nullable String fullName() {
        return name(4);
    }

    /// PostScript name.
    public @Nullable String postScriptName() {
        return name(6);
    }

    /// Decodes the best Windows Unicode or Unicode record, preferring US English within a platform.
    public @Nullable String name(int nameId) {
        return name(tableData(NAME), nameId);
    }

    /// Shared name decoder used by metadata-only scans.
    static @Nullable String name(@Nullable MemorySegment names, int nameId) {
        if (names == null) return null;
        int count = u16(names, 2), storage = u16(names, 4), best = -1, score = 0;
        range(names, 6, 12L * count);
        for (int i = 0; i < count; i++) {
            int p = 6 + i * 12;
            if (u16(names, p + 6) != nameId) continue;
            int rank = nameRank(names, p);
            if (rank == 0) continue;
            if (u16(names, p + 4) == 0x409) rank++;
            if (rank > score) {
                score = rank;
                best = p;
            }
        }
        if (best < 0) return null;
        int length = u16(names, best + 8);
        require(length % 2 == 0);
        return decodeName(names, storage + u16(names, best + 10), length);
    }

    /// Windows Unicode records outrank generic Unicode records.
    private static int nameRank(MemorySegment names, int p) {
        int platform = u16(names, p), encoding = u16(names, p + 2);
        return platform == 3 && (encoding == 1 || encoding == 10) ? 3 : platform == 0 ? 1 : 0;
    }

    /// Detaches only the selected string from the file mapping.
    private static String decodeName(MemorySegment names, int start, int length) {
        var text = slice(names, start, length);
        return new String(text.toArray(ValueLayout.JAVA_BYTE), StandardCharsets.UTF_16BE);
    }

    /// Returns zero for invalid or unmapped Unicode scalars.
    public int glyphId(int codepoint) {
        return index(cmap.glyph(codepoint), glyphCount);
    }

    /// Resolves the first mapped Unicode scalar value for each requested glyph ID using this face's character map.
    public java.util.@Unmodifiable Map<Integer, Integer> unicodeMappingsForGlyphs(java.util.Collection<Integer> glyphIds) {
        if (glyphIds.isEmpty()) return java.util.Map.of();
        var wanted = new java.util.HashSet<Integer>();
        for (int gid : glyphIds) {
            if (gid > 0 && gid < glyphCount) wanted.add(gid);
        }
        return java.util.Map.copyOf(cmap.unicodeMappingsForGlyphs(wanted, glyphCount));
    }

    /// Uses the default mapping for unknown variation sequences.
    public int glyphId(int codepoint, int variationSelector) {
        return index(cmap.glyph(codepoint, variationSelector), glyphCount);
    }

    /// Horizontal advance in design units, honoring TrueType component metric inheritance.
    public int horizontalAdvance(int glyphId) {
        Objects.checkIndex(glyphId, glyphCount);
        int source = horizontalMetricSource(glyphId);
        return u16(horizontal, 4 * Math.min(source, hCount - 1)) + adjustment(source, false, false);
    }

    /// TrueType component supplying both horizontal phantom points.
    int horizontalMetricSource(int glyphId) {
        return outlines == null ? glyphId : outlines.advanceSource(glyphId);
    }

    /// Returns the horizontal offset translating Oruto's unscaled TrueType origin to FreeType's left phantom point.
    int unscaledOriginShift(int glyphId) {
        if (outlines == null) return 0;
        int source = horizontalMetricSource(glyphId);
        int base = origin.leftSideBearing(source) - outlines.xMin(source);
        return coords.isDefault() ? base : base - outlines.leftPhantomDelta(source);
    }

    /// Returns HVAR and gvar horizontal advance deltas in design units, or null when either table is inactive.
    int @Nullable [] hvarAndGvarAdvanceDeltas(int glyphId) {
        if (coords.isDefault() || design == null || design.horizontal == null
                || outlines == null || design.outlines == null) return null;
        int source = horizontalMetricSource(glyphId);
        return new int[]{
                VariationStore.metric(design.horizontal, source, false, coords),
                outlines.metric(source, false, false)
        };
    }

    /// Horizontal left bearing in design units.
    public int leftSideBearing(int glyphId) {
        Objects.checkIndex(glyphId, glyphCount);
        return s16(horizontal, bearing(glyphId, hCount)) + adjustment(glyphId,false,true);
    }

    /// Offset of a bearing in the long or compressed part of a metrics table.
    private static int bearing(int id, int count) {
        return id < count ? id * 4 + 2 : 2 * (count + id);
    }

    /// Horizontal advance scaled to local units.
    public float scaledHorizontalAdvance(int glyphId, float fontSize) {
        return horizontalAdvance(glyphId) * metrics.factor(fontSize);
    }

    /// Falls back to ascent minus descent when vertical metrics are absent.
    public int verticalAdvance(int glyphId) {
        Objects.checkIndex(glyphId, glyphCount);
        return vertical == null ? metrics.ascent() - metrics.descent() : u16(vertical, 4 * Math.min(glyphId, vCount - 1)) + adjustment(glyphId,true,false);
    }

    /// Returns zero without vertical metrics.
    public int topSideBearing(int glyphId) {
        Objects.checkIndex(glyphId, glyphCount);
        return vertical == null ? 0 : s16(vertical, bearing(glyphId, vCount)) + adjustment(glyphId,true,true);
    }

    /// Adds legacy format-zero horizontal pairs, honoring override subtables.
    public int kerning(int leftGlyphId, int rightGlyphId) {
        Objects.checkIndex(leftGlyphId, glyphCount);
        Objects.checkIndex(rightGlyphId, glyphCount);
        if (kern == null || u16(kern, 0) != 0) return 0;
        int target = leftGlyphId << 16 | rightGlyphId;
        int count = u16(kern, 2), result = 0;
        long p = 4;
        for (int i = 0; i < count; i++) {
            int length = u16(kern, p + 2), coverage = u16(kern, p + 4);
            boolean horizontalPairs = (coverage & 0xff07) == 1;
            int pairs = horizontalPairs ? u16(kern, p + 6) : 0;
            int required = horizontalPairs ? 14 + 6 * pairs : 6;
            // Some fonts wrap or saturate the final subtable's 16-bit length.
            if (required > 0xffff && i + 1 == count && (length == (required & 0xffff) || length == 0xffff)) {
                length = required;
            }
            require(length >= required);
            range(kern, p, length);
            if (horizontalPairs) {
                int lo = 0, hi = pairs;
                while (lo < hi) {
                    int mid = (lo + hi) >>> 1;
                    long pair = p + 14 + mid * 6;
                    int order = Integer.compareUnsigned(word(kern, pair), target);
                    if (order < 0) lo = mid + 1;
                    else if (order > 0) hi = mid;
                    else {
                        result = ((coverage & 8) == 0 ? result : 0) + s16(kern, pair + 4);
                        break;
                    }
                }
            }
            p += length;
        }
        return result;
    }

    /// Number of named or unnamed color palettes.
    public int colorPaletteCount() {
        @Nullable ColorPalette palette = colorPalette();
        return palette == null ? 0 : palette.paletteCount();
    }

    /// Opens a borrowed view of the palette table.
    public @Nullable ColorPalette colorPalette() {
        if (cpal == null) return null;
        var palette = origin.cachedPalette;
        if (palette == null) {
            palette = new ColorPalette(cpal);
            origin.cachedPalette = palette;
        }
        return palette;
    }

    /// Whether a vector paint graph or legacy layer list exists.
    public boolean hasColorGlyph(int glyphId) {
        Objects.checkIndex(glyphId, glyphCount);
        return colr != null && org.glavo.oruto.font.COLR.find(colr, glyphId) != 0;
    }

    /// Streams design-space paints, preferring version one over legacy layers.
    public boolean paintColorGlyph(int glyphId, int paletteIndex, Color foreground, COLRPainter painter) {
        Objects.checkIndex(glyphId, glyphCount);
        return colr != null && new COLR(colr, coords, glyphCount, colorPalette(), paletteIndex, foreground, painter).glyph(glyphId, 0);
    }

    /// Reports whether any embedded bitmap strike contains the given glyph without allocating a slice.
    public boolean hasBitmapGlyph(int glyphId) {
        Objects.checkIndex(glyphId, glyphCount);
        return Bitmaps.hasGlyph(this, glyphId);
    }

    /// Prefers downsampling for CBDT and the closest strike for sbix.
    public @Nullable GlyphBitmap findBitmapGlyph(int glyphId, float requestedPpem) {
        Objects.checkIndex(glyphId, glyphCount);
        if (!(requestedPpem > 0 && Float.isFinite(requestedPpem))) throw new IllegalArgumentException("Invalid ppem");
        return Bitmaps.find(this, glyphId, requestedPpem);
    }

    /// Extracts one unhinted glyph with temporary workspace. Empty glyphs return false.
    public boolean emitOutline(int glyphId, float fontSize, boolean flipY, GlyphOutlineSink sink) {
        return emitOutline(glyphId, fontSize, flipY, sink, new GlyphOutlineScratch());
    }

    /// Streams a scaled outline, optionally reflecting Y for screen coordinates.
    /// Reuse scratch across sequential calls to avoid allocations after capacity warmup.
    public boolean emitOutline(int glyphId, float fontSize, boolean flipY, GlyphOutlineSink sink,
                               GlyphOutlineScratch scratch) {
        Objects.checkIndex(glyphId, glyphCount);
        float scale = metrics.factor(fontSize);
        if (outlines == null) {
            if (cff == null) throw new UnsupportedFontException("No supported outlines");
            if (scratch.cff == null) scratch.cff = new CFF();
            return scratch.cff.emit(cff, glyphId, fontSize, flipY, sink, coords, null, OutlineHinting.NONE, 0);
        }
        return outlines.emit(glyphId, scale, flipY, sink, scratch);
    }

    /// Emits an unhinted raster outline in screen pixels relative to the design pen.
    /// Use emitOutline for geometry without device quantization.
    private boolean emitUnhintedRasterOutline(int glyphId, float ppem, GlyphOutlineSink sink, GlyphOutlineScratch scratch) {
        Objects.checkIndex(glyphId, glyphCount);
        metrics.factor(ppem);
        long size26Dot6 = Math.round((double) ppem * 64);
        int scale = size26Dot6 <= 0 || size26Dot6 > Integer.MAX_VALUE
                ? 0 : FixedMath.divFix((int) size26Dot6, unitsPerEm());
        if (scale <= 0) return emitOutline(glyphId, ppem, true, sink, scratch);
        if (outlines == null) {
            if (cff == null) throw new UnsupportedFontException("No supported outlines");
            if (scratch.cff == null) scratch.cff = new CFF();
            return scratch.cff.emit(cff, glyphId, unitsPerEm(), true, sink, coords, null, OutlineHinting.NONE, scale);
        }
        return outlines.emitUnhintedRasterOutline(this, glyphId, scale, sink, scratch);
    }

    /// Associates each glyph with the closest available calibration profile.
    private int hintScript(int glyph) {
        int @Nullable @Unmodifiable [] scripts = origin.hintScripts;
        if (scripts == null) synchronized (origin) {
            scripts = origin.hintScripts;
            if (scripts == null) {
                scripts = AutoHintScript.classify(origin, cp -> AccentFitter.adjustment(cp) != 0);
                origin.hintScripts = scripts;
            }
        }
        return scripts[glyph];
    }

    /// Calibrates original vertices once for each variation instance and script.
    private LightMetrics lightMetrics(TrueType data, int script) {
        @Nullable var cache = lightMetrics;
        if (cache == null) synchronized (this) {
            cache = lightMetrics;
            if (cache == null) lightMetrics = cache = new AtomicReferenceArray<>(AutoHintScript.PROFILE_COUNT);
        }
        @Nullable var profile = cache.get(script);
        if (profile == null) synchronized (cache) {
            profile = cache.get(script);
            if (profile == null) {
                profile = switch (AutoHintScript.script(script)) {
                    case CJK -> CjkMetrics.measure(data, this, true);
                    case INDIC -> CjkMetrics.measure(data, this, false);
                    default -> LatinMetrics.measure(data, this, script);
                };
                cache.set(script, profile);
            }
        }
        return profile;
    }

    /// Identifies the fitting engine used by the light rendering policy.
    public OutlineHinting lightHinting() {
        return outlines == null && cff != null ? OutlineHinting.SMOOTH : OutlineHinting.AUTO_LIGHT;
    }

    /// Whether the face supports embedded TrueType programs or CFF stem hints.
    public boolean hasNativeHints() { return hasTrueTypeInstructions() || hasCFFOutlines(); }

    /// Whether this TrueType face carries global or glyph-specific hinting data.
    public boolean hasTrueTypeInstructions() {
        if (outlines == null) return false;
        if (origin.instructionStatus == 0)
            origin.instructionStatus = hasTable(FPGM) || hasTable(PREP) || hasTable(CVT)
                    || outlines.hasInstructions() ? 1 : -1;
        return origin.instructionStatus > 0;
    }

    /// Uses legacy grid fitting for gasp v0 and symmetric grid fitting for v1.
    /// Missing or unusable ranges leave grid fitting available.
    public boolean shouldGridFit(float ppem) {
        if (gasp == null || gasp.byteSize() < 4) return true;
        int version = u16(gasp, 0);
        int count = u16(gasp, 2);
        if (version > 1 || gasp.byteSize() < 4L + 4L * count) return true;

        int gridFitMask = version == 0 ? 0x01 : 0x04;
        int size = Math.round(ppem);
        for (int i = 0; i < count; i++) {
            if (size <= u16(gasp, 4 + 4 * i)) {
                return (u16(gasp, 6 + 4 * i) & gridFitMask) != 0;
            }
        }
        return true;
    }

    /// Builds definitions only on the origin and only on first requested use.
    private synchronized TrueTypeFontProgram program() {
        if (fontProgram == null) fontProgram = new TrueTypeFontProgram(this,
                TrueTypeLimits.read(required(MAXP), unitsPerEm(), u16(required(HEAD), 16)));
        return fontProgram;
    }

    /// Obtains the bounded cache without allocating on hits.
    private TrueTypeProgramCache cache() {
        @Nullable var cache = hintCache;
        if (cache == null) synchronized (this) {
            cache = hintCache;
            if (cache == null) hintCache = cache = new TrueTypeProgramCache(origin.program());
        }
        return cache;
    }

    /// Initializes unvaried metric points with gvar displacements applied exactly once.
    void phantomPoints(TrueTypeHintState hint, int depth, int glyph, int xMin, int yMax,
                       Gvar.@Nullable Work variation, int n) {
        int left = xMin - s16(horizontal, bearing(glyph, hCount));
        int right = left + u16(horizontal, 4 * Math.min(glyph, hCount - 1));
        int top = vertical == null ? metrics.ascent() : yMax + s16(vertical, bearing(glyph, vCount));
        int bottom = vertical == null ? metrics.descent() : top - u16(vertical, 4 * Math.min(glyph, vCount - 1));
        if (variation != null) {
            left += Math.round(variation.x[n]);
            right += Math.round(variation.x[n + 1]);
            top += Math.round(variation.y[n + 2]);
            bottom += Math.round(variation.y[n + 3]);
        }
        hint.metrics(depth, left, right, top, bottom);
    }

    /// Streams the outline with the requested device grid fitting.
    public boolean emitOutline(int glyphId, float fontSize, boolean flipY, OutlineHinting hinting,
                               GlyphOutlineSink sink) {
        return emitOutline(glyphId, fontSize, flipY, hinting, sink, new GlyphOutlineScratch());
    }

    /// Emits Y-down mask geometry at physical ppem. Unhinted and rejected programs retain the design pen.
    public boolean emitRasterOutline(int glyphId, float ppem, OutlineHinting hinting,
                                     GlyphOutlineSink sink, GlyphOutlineScratch scratch) {
        return emitOutline(glyphId, ppem, true, hinting, sink, scratch, true);
    }

    /// Fits outlines at physical ppem. Unsupported or failed programs use the design outline.
    public boolean emitOutline(int glyphId, float fontSize, boolean flipY, OutlineHinting hinting,
                               GlyphOutlineSink sink, GlyphOutlineScratch scratch) {
        return emitOutline(glyphId, fontSize, flipY, hinting, sink, scratch, false);
    }

    /// Selects the fallback geometry before exposing any points to the sink.
    private boolean emitOutline(int glyphId, float fontSize, boolean flipY, OutlineHinting hinting,
                                GlyphOutlineSink sink, GlyphOutlineScratch scratch, boolean raster) {
        Objects.requireNonNull(hinting);
        if (hinting != OutlineHinting.NONE && outlines == null && cff != null) {
            Objects.checkIndex(glyphId, glyphCount);
            metrics.factor(fontSize);
            if (scratch.cff == null) scratch.cff = new CFF();
            if (scratch.cffHints == null) scratch.cffHints = new CFFHintMap();
            // Native smooth masks and LIGHT share the device grid even without declared stems.
            var mode = raster && hinting == OutlineHinting.SMOOTH ? OutlineHinting.AUTO_LIGHT : hinting;
            return scratch.cff.emit(cff, glyphId, fontSize, flipY, sink, coords, scratch.cffHints, mode, 0);
        }
        if (hinting == OutlineHinting.AUTO_LIGHT) {
            Objects.checkIndex(glyphId, glyphCount);
            metrics.factor(fontSize);
            if (outlines == null) return false;
            int mapping = hintScript(glyphId);
            var profile = lightMetrics(outlines, mapping & AutoHintScript.PROFILE_MASK);
            int cp = mapping >>> 11;
            if ((mapping & AutoHintScript.INFERRED) != 0) cp = -cp;
            return outlines.emitLight(origin, glyphId, cp, fontSize, profile, flipY, sink, scratch);
        }
        if (hinting != OutlineHinting.NONE && outlines != null && (raster || hasTrueTypeInstructions())) {
            Objects.checkIndex(glyphId, glyphCount);
            metrics.factor(fontSize);
            if (scratch.hintState == null) scratch.hintState = new TrueTypeHintState(GlyphOutlineScratch.MAX_DEPTH);
            scratch.hintState.fitted = false;
            if (cache().begin(this, Math.round(fontSize * 64), hinting, scratch.hintState)) {
                int status = outlines.tryEmitHinted(this, glyphId, flipY, raster, sink, scratch);
                if (status >= 0) return status > 0;
            }
        }
        if (raster) {
            float fallbackSize = hinting != OutlineHinting.NONE && outlines != null
                    && (u16(required(HEAD), 16) & 8) != 0 ? Math.max(1f, Math.round(fontSize)) : fontSize;
            return emitUnhintedRasterOutline(glyphId, fallbackSize, sink, scratch);
        }
        return emitOutline(glyphId, fontSize, flipY, sink, scratch);
    }

    /// Evaluates a GPOS variation index at this face's normalized coordinates.
    public int gdefVariationDelta(int outerIndex, int innerIndex) {
        if (coords.isDefault() || definition == null) return 0;
        var data = definition;
        if (u16(data, 2) < 3) return 0;
        long store = u32(data, 14);
        return store == 0 ? 0 : VariationStore.delta(data, store, outerIndex, innerIndex, coords);
    }

    /// Selects the first suitable CPAL palette or the default palette.
    public int selectColorPalette(boolean darkBackground) {
        @Nullable var palette = colorPalette();
        if (palette != null) {
            for (int i = 0; i < palette.paletteCount(); i++) {
                if (darkBackground ? palette.isUsableWithDarkBackground(i)
                        : palette.isUsableWithLightBackground(i)) return i;
            }
        }
        return 0;
    }

    /// Tests an unscaled Y-up ink band. Unknown bounds conservatively return true.
    public boolean mayIntersectBand(int glyph, float bottom, float top) {
        Objects.checkIndex(glyph, glyphCount);
        return outlines == null || outlines.intersects(glyph, bottom, top);
    }

    /// Supplies blank-line metrics for a family consisting solely of unloaded CSS slices.
    public static FontFace missingGlyphFace() {
        var head = java.nio.ByteBuffer.allocate(54).putShort(18, (short)1000);
        var hhea = java.nio.ByteBuffer.allocate(36).putShort(4, (short)800)
                .putShort(6, (short)-200).putShort(34, (short)1);
        var face = new org.glavo.oruto.font.internal.SFNT.Face(0x10000, java.util.Map.of(
                HEAD.value(), head.array(), HHEA.value(), hhea.array(),
                HMTX.value(), new byte[]{2, 0, 0, 0}, MAXP.value(), new byte[]{0, 1, 0, 0, 0, 1}));
        return parse(MemorySegment.ofArray(org.glavo.oruto.font.internal.SFNT.write(0, java.util.List.of(face))));
    }

    /// Whether vertical origins are explicit or derivable from vertical metrics.
    public boolean hasVerticalOrigin() { return vorg != null || hasVerticalMetrics(); }

    /// Vertical origin relative to the horizontal baseline, in font units.
    /// Without vertical metrics, centers TrueType ink in the line height or uses ascent for empty glyphs.
    public int verticalOriginY(int glyphId) {
        Objects.checkIndex(glyphId, glyphCount);
        if (vorg != null) {
            int base = s16(vorg, 4);
            int lo = 0, hi = u16(vorg, 6);
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                int offset = 8 + mid * 4;
                int id = u16(vorg, offset);
                if (glyphId == id) {
                    base = s16(vorg, offset + 2);
                    break;
                }
                if (glyphId < id) hi = mid;
                else lo = mid + 1;
            }
            if (design != null && !coords.isDefault() && design.vertical != null
                    && design.vertical.byteSize() >= 24 && u32(design.vertical, 20) != 0) {
                base += VariationStore.mappedDelta(design.vertical, u32(design.vertical, 4),
                        u32(design.vertical, 20), glyphId, coords);
            }
            return base;
        }
        if (vertical == null) {
            return outlines == null ? metrics.ascent()
                    : outlines.centeredOrigin(glyphId, metrics.ascent() - metrics.descent(), metrics.ascent());
        }
        return outlines == null ? metrics.ascent() : outlines.yMax(glyphId, metrics.ascent()) + topSideBearing(glyphId);
    }

}
