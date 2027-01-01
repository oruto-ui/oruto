package org.glavo.oruto.font;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.glavo.oruto.font.color.*;
import org.glavo.oruto.font.internal.SFNT;
import org.glavo.oruto.font.internal.hint.TrueTypeHintState;
import org.glavo.oruto.font.table.GdefTable;
import org.glavo.oruto.font.table.GposTable;
import org.glavo.oruto.font.table.GsubTable;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;

import static org.glavo.oruto.font.COLR.find;
import static org.glavo.oruto.font.TableTag.*;
import static org.glavo.oruto.font.internal.Bytes.*;

/// Immutable face over borrowed storage. Keep the source alive and unchanged.
/// Share only storage accessible to all reader threads and use one scratch per active outline.
@NotNullByDefault
public final class FontFace {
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
    /// Optional vertical metrics and legacy kerning.
    private final @Nullable MemorySegment vertical, kern;
    /// Explicit vertical origin overrides.
    private final @Nullable VerticalOriginTable vorg;
    /// Optional color and bitmap tables.
    final @Nullable MemorySegment colr, cpal, sbix, cbdt, cblc;
    /// Cached palette view populated lazily so parse tolerates stub CPAL tables.
    private volatile @Nullable ColorPalette cachedPalette;
    /// Long metric counts.
    private final int hCount, vCount;
    /// Outline selection and device hinting for this instance.
    private final OutlineEmitter emitter;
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
        @Nullable var origins = tableData(VORG);
        vorg = origins == null ? null : new VerticalOriginTable(origins, glyphCount);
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
        emitter = new OutlineEmitter(this, outlines, outlines == null ? null : tableData(GASP),
                hasTable(CFF2) ? required(CFF2) : tableData(CFF));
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
        definition = source.definition;
        gdef = source.gdef;
        gsub = source.gsub;
        gpos = source.gpos == null ? null : new GposTable(required(GPOS), this);
        metrics = design.global == null ? source.metrics : VariationStore.metrics(design.global,source.metrics,coords);
        outlines = source.outlines == null || design.outlines == null ? source.outlines
                : new TrueType(source.outlines, design.outlines, coords);
        emitter = new OutlineEmitter(this, outlines, source.emitter);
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
    MemorySegment required(TableTag tag) {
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
    public OptionalInt baselineOffset(BaselineTag baseline, String openTypeScriptTag, boolean vertical) {
        return baseData == null ? OptionalInt.empty()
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
        return NameTable.familyName(tableData(NAME));
    }

    /// Distinct typographic and legacy family names in name-table order.
    public @Unmodifiable List<String> localizedFamilies() {
        return NameTable.localizedFamilies(tableData(NAME));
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
        return NameTable.name(tableData(NAME), nameId);
    }

    /// Returns zero for invalid or unmapped Unicode scalars.
    public int glyphId(int codepoint) {
        return index(cmap.glyph(codepoint), glyphCount);
    }

    /// Resolves the first mapped Unicode scalar value for each requested glyph ID using this face's character map.
    public @Unmodifiable Map<Integer, Integer> unicodeMappingsForGlyphs(Collection<Integer> glyphIds) {
        if (glyphIds.isEmpty()) return Map.of();
        var wanted = new HashSet<Integer>();
        for (int gid : glyphIds) {
            if (gid > 0 && gid < glyphCount) wanted.add(gid);
        }
        return Map.copyOf(cmap.unicodeMappingsForGlyphs(wanted, glyphCount));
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
        return KernTable.kerning(kern, leftGlyphId, rightGlyphId);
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
        return colr != null && find(colr, glyphId) != 0;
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
        return emitter.emitOutline(glyphId, fontSize, flipY, sink, scratch);
    }

    /// Identifies the fitting engine used by the light rendering policy.
    public OutlineHinting lightHinting() {
        return emitter.lightHinting();
    }

    /// Whether the face supports embedded TrueType programs or CFF stem hints.
    public boolean hasNativeHints() { return hasTrueTypeInstructions() || hasCFFOutlines(); }

    /// Whether this TrueType face carries global or glyph-specific hinting data.
    public boolean hasTrueTypeInstructions() {
        return emitter.hasTrueTypeInstructions();
    }

    /// Uses legacy grid fitting for gasp v0 and symmetric grid fitting for v1.
    /// Missing or unusable ranges leave grid fitting available.
    public boolean shouldGridFit(float ppem) {
        return emitter.shouldGridFit(ppem);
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
        return emitter.emitOutline(glyphId, ppem, true, hinting, sink, scratch, true);
    }

    /// Fits outlines at physical ppem. Unsupported or failed programs use the design outline.
    public boolean emitOutline(int glyphId, float fontSize, boolean flipY, OutlineHinting hinting,
                               GlyphOutlineSink sink, GlyphOutlineScratch scratch) {
        return emitter.emitOutline(glyphId, fontSize, flipY, hinting, sink, scratch, false);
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
        var head = ByteBuffer.allocate(54).putShort(18, (short)1000);
        var hhea = ByteBuffer.allocate(36).putShort(4, (short)800)
                .putShort(6, (short)-200).putShort(34, (short)1);
        var face = new SFNT.Face(0x10000, Map.of(
                HEAD.value(), head.array(), HHEA.value(), hhea.array(),
                HMTX.value(), new byte[]{2, 0, 0, 0}, MAXP.value(), new byte[]{0, 1, 0, 0, 0, 1}));
        return parse(MemorySegment.ofArray(SFNT.write(0, List.of(face))));
    }

    /// Whether vertical origins are explicit or derivable from vertical metrics.
    public boolean hasVerticalOrigin() { return vorg != null || hasVerticalMetrics(); }

    /// Vertical origin relative to the horizontal baseline, in font units.
    /// Without vertical metrics, centers TrueType ink in the line height or uses ascent for empty glyphs.
    public int verticalOriginY(int glyphId) {
        Objects.checkIndex(glyphId, glyphCount);
        if (vorg != null) return vorg.originY(glyphId, design == null ? null : design.vertical, coords);
        if (vertical == null) {
            return outlines == null ? metrics.ascent()
                    : outlines.centeredOrigin(glyphId, metrics.ascent() - metrics.descent(), metrics.ascent());
        }
        return outlines == null ? metrics.ascent() : outlines.yMax(glyphId, metrics.ascent()) + topSideBearing(glyphId);
    }

}
