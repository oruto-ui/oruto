package org.glavo.oruto.core.font;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.glavo.oruto.core.scene.ColorGlyphArtwork;
import org.glavo.oruto.font.*;
import org.glavo.oruto.font.color.GlyphBitmap;
import org.glavo.oruto.font.color.GlyphBitmapFormat;
import org.glavo.oruto.image.*;
import org.glavo.oruto.scene.resource.GlyphOutlineResolver;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.GlyphColorResolver;
import org.glavo.oruto.scene.PathSink;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.*;

/// Font resources shared by CPU, GPU and remote render workers.
@NotNullByDefault
final class FontArtwork implements GlyphOutlineResolver, GlyphColorResolver, AutoCloseable {
    /// One scratch area per independent rendering thread.
    @NotNullByDefault
    private static final class State implements GlyphOutlineSink {
        /// Borrowed only while emitting one outline.
        @Nullable PathSink sink;
        /// Forwards overlap metadata to native glyph rasterizers.
        @Override public void overlappingContours() {
            if (sink instanceof org.glavo.oruto.scene.geometry.HintedGlyphPath glyph) glyph.overlappingContours();
        }
        /// Starts a contour.
        public void moveTo(float x, float y) { sink.moveTo(x, y); }
        /// Adds a line.
        public void lineTo(float x, float y) { sink.lineTo(x, y); }
        /// Adds a quadratic.
        public void quadTo(float a, float b, float x, float y) { sink.quadTo(a, b, x, y); }
        /// Adds a cubic.
        public void cubicTo(float a, float b, float c, float d, float x, float y) {
            sink.cubicTo(a, b, c, d, x, y);
        }
        /// Finishes a contour.
        public void closePath() { sink.closePath(); }
        /// Reused path extraction workspace.
        final GlyphOutlineScratch scratch = new GlyphOutlineScratch();
    }

    /// Cache key for a varied face instance released together with its base font.
    @NotNullByDefault
    private record VariationKey(FontResourceId font, VariationCoordinates coords) {}

    /// Vector artwork can depend on the foreground, unlike decoded strikes.
    @NotNullByDefault
    private record Vector(FontResourceId font, int glyph, float size, Color foreground, VariationCoordinates coords) {}

    /// Sharing by native strike avoids re-decoding at every requested point size.
    @NotNullByDefault
    private record Strike(FontResourceId font, int glyph, int ppem) {}

    /// Immutable heap pixels remain usable by outstanding frame views after LRU eviction.
    private static final DecodeOptions OPTIONS = DecodeOptions.builder().preferredPixelFormat(PixelFormat.RGBA8_UNORM)
            .preferredAlphaMode(AlphaMode.STRAIGHT).maxDimension(4096).maxPixelBytes(16L << 20).build();
    /// Opened font resources.
    private final Map<FontResourceId, FontFace> faces = new ConcurrentHashMap<>();
    /// Cached variable face instances cleared on close so worker threads retain no mappings.
    private final Map<VariationKey, FontFace> variationInstances = new ConcurrentHashMap<>();
    /// Set once close starts so concurrent lookups return early.
    private volatile boolean closed;
    /// A renderer can retain this token without keeping the font catalog alive.
    private volatile Object outlineKey = new Object();
    /// Thread-confined path extraction state.
    private final ThreadLocal<State> outlines = ThreadLocal.withInitial(State::new);
    /// Optional OpenType SVG renderer shared by the catalog, auto-enabled when {@code oruto-svg} is present.
    private volatile @Nullable SVGGlyphRenderer svgRenderer = SVGGlyphRenderer.createDefault();
    /// Frequently used vector fragments.
    private final LinkedHashMap<Vector, DisplayList> vectors = new LinkedHashMap<>(64, .75f, true);
    /// Lightweight identities survive pixel eviction and keep cached display lists valid.
    private final Map<Strike, ImageResourceId> ids = new HashMap<>();
    /// Original borrowed PNGs can be decoded again when revisiting an evicted image.
    private final Map<ImageResourceId, GlyphBitmap> sources = new HashMap<>();
    /// Only decoded image storage is retained in the LRU.
    private final LinkedHashMap<ImageResourceId, SceneImageView> images = new LinkedHashMap<>(64, .75f, true);
    /// Resolved via ServiceLoader so core stays decoupled from concrete codec modules.
    private volatile ImageCodecRegistry codecs = ImageCodecRegistry.createDefault();

    /// Replaces the codec registry used to decode bitmap color emoji (for example in zero-ServiceLoader AOT builds).
    public void setImageCodecs(ImageCodecRegistry codecs) {
        this.codecs = java.util.Objects.requireNonNull(codecs);
    }

    /// Publishes a design before exposing its id to layout.
    void add(FontResourceId id, FontFace face) {
        if (faces.put(id, face) != null) outlineKey = new Object();
    }

    /// A closed catalog no longer supplies reusable outlines.
    @Override public @Nullable Object glyphCacheKey() {
        return closed ? null : outlineKey;
    }

    /// Looks up a loaded font face by its resource identifier.
    @Nullable FontFace resolve(FontResourceId id) { return faces.get(id); }

    /// Number of loaded base designs.
    int count() { return faces.size(); }

    /// Live identities owned by the catalog.
    @UnmodifiableView Set<FontResourceId> ids() { return Collections.unmodifiableSet(faces.keySet()); }

    /// Uses the default design.
    @Override public boolean emitOutline(FontResourceId id, int gid, float size, PathSink sink) {
        return emitOutline(id, gid, size, VariationCoordinates.DEFAULT, sink);
    }

    /// Emits the same variation instance used for layout.
    @Override public boolean emitOutline(FontResourceId id, int gid, float size,
                                         VariationCoordinates coords, PathSink sink) {
        return emit(id, gid, size, coords, sink, OutlineHinting.NONE, false);
    }

    /// Unhinted masks scale the explicit points before forming quadratic midpoints.
    @Override public boolean supportsUnhintedRasterOutlines() { return true; }

    /// Supplies device coordinates without running a glyph program.
    @Override public boolean emitUnhintedRasterOutline(FontResourceId id, int gid, float ppem,
                                                       VariationCoordinates coords, PathSink sink) {
        return emit(id, gid, ppem, coords, sink, OutlineHinting.NONE, true);
    }

    /// Compact fonts provide their own light fitting.
    @Override public boolean supportsNativeLightHinting(FontResourceId id) {
        @Nullable var face = faces.get(id);
        return !closed && face != null && face.lightHinting() == OutlineHinting.SMOOTH;
    }

    /// Reports support for pre-flattening light hinting.
    @Override public boolean supportsAutoLightHinting(FontResourceId id) {
        @Nullable var face = faces.get(id);
        return !closed && face != null && (face.hasTrueTypeOutlines() || face.hasCFFOutlines());
    }

    /// Emits a fitted outline at the requested physical size.
    @Override public boolean emitAutoLightOutline(FontResourceId id, int gid, float ppem,
                                                  VariationCoordinates coords, PathSink sink) {
        return emit(id, gid, ppem, coords, sink, OutlineHinting.AUTO_LIGHT, true);
    }

    /// Consults the face's grid-fitting policy at physical ppem.
    @Override public boolean supportsNativeHinting(FontResourceId id, float ppem) {
        @Nullable var face = faces.get(id);
        return !closed && face != null && face.hasNativeHints() && face.shouldGridFit(ppem);
    }

    /// Requests smooth grid fitting on the same variation instance as layout.
    @Override public boolean emitHintedOutline(FontResourceId id, int gid, float ppem,
                                               VariationCoordinates coords, PathSink sink) {
        return emit(id, gid, ppem, coords, sink, OutlineHinting.SMOOTH, true);
    }

    /// Shares the design lookup and thread-local outline scratch.
    private boolean emit(FontResourceId id, int gid, float size, VariationCoordinates coords,
                         PathSink sink, OutlineHinting hinting, boolean raster) {
        if (closed) return false;
        @Nullable var base = faces.get(id);
        if (base == null || !base.hasTrueTypeOutlines() && !base.hasCFFOutlines()) return false;
        FontFace instance;
        if (coords.equals(base.variations())) {
            instance = base;
        } else {
            var key = new VariationKey(id, coords);
            @Nullable var cached = variationInstances.get(key);
            if (cached != null) {
                instance = cached;
            } else {
                instance = base.withVariations(coords);
                if (!closed) {
                    if (variationInstances.size() >= 64) variationInstances.clear();
                    variationInstances.put(key, instance);
                }
            }
        }
        var state = outlines.get();
        state.sink = sink;
        try {
            if (raster) return instance.emitRasterOutline(gid, size, hinting, state, state.scratch);
            return instance.emitOutline(gid, size, true, hinting, state, state.scratch);
        } finally {
            state.sink = null;
        }
    }

    /// Discards fragments compiled by the previous renderer.
    synchronized void setSVGGlyphRenderer(@Nullable SVGGlyphRenderer renderer) {
        svgRenderer = renderer;
        vectors.clear();
    }

    /// SVG filters may extend beyond the glyph bounds.
    @Override public boolean mayDrawOutsideRun() {
        return svgRenderer != null;
    }

    /// Prefers COLR when a specific glyph has both kinds of artwork.
    @Override public @Nullable DisplayList resolve(FontResourceId id, int gid, float size, Color foreground) {
        return resolve(id, gid, size, foreground, VariationCoordinates.DEFAULT);
    }

    /// Resolves colored artwork at the same design coordinates as the outline.
    @Override public synchronized @Nullable DisplayList resolve(FontResourceId id, int gid, float size,
                                                               Color foreground, VariationCoordinates coords) {
        @Nullable var face = faces.get(id);
        if (face == null) return null;
        if (face.hasColorOutlines() && face.hasColorGlyph(gid)) {
            var key = new Vector(id, gid, size, foreground, coords);
            @Nullable var vector = vectors.computeIfAbsent(key,
                    ignored -> ColorGlyphArtwork.vector(face.withVariations(coords), gid, size, face.selectColorPalette(
                            .2126f * foreground.c0() + .7152f * foreground.c1() + .0722f * foreground.c2() > .5f), foreground));
            if (vectors.size() > 256) vectors.pollFirstEntry();
            if (vector != null) return vector;
        }
        @Nullable var renderer = svgRenderer;
        if (renderer != null && face.hasSVGGlyph(gid)) {
            var key = new Vector(id, gid, size, foreground, VariationCoordinates.DEFAULT);
            @Nullable var vector = vectors.computeIfAbsent(key, ignored -> {
                @Nullable var palette = face.colorPalette();
                var colors = new ArrayList<Color>();
                if (palette != null && palette.paletteCount() > 0) {
                    int index = face.selectColorPalette(
                            .2126f * foreground.c0() + .7152f * foreground.c1() + .0722f * foreground.c2() > .5f);
                    for (int i = 0; i < palette.colorCount(); i++) colors.add(palette.color(index, i));
                }
                return renderer.render(id, Objects.requireNonNull(face.findSVGGlyph(gid)), gid,
                        face.unitsPerEm(), size, foreground, List.copyOf(colors));
            });
            if (vectors.size() > 256) vectors.pollFirstEntry();
            if (vector != null) return vector;
        }
        if (!face.hasBitmapStrikes()) return null;
        @Nullable var bitmap = face.findBitmapGlyph(gid, size);
        if (bitmap == null || bitmap.format() != GlyphBitmapFormat.PNG) return null;
        var strike = new Strike(id, gid, bitmap.ppem());
        var imageId = ids.computeIfAbsent(strike, ignored -> new ImageResourceId(FontManager.NEXT_ID.getAndIncrement()));
        sources.putIfAbsent(imageId, bitmap);
        if (image(imageId) == null) return null;
        @Nullable var sbix = face.tableData(TableTag.SBIX);
        boolean apple = sbix != null && sbix.asOverlappingSlice(bitmap.data()).isPresent();
        return ColorGlyphArtwork.bitmap(bitmap, imageId, size, apple);
    }

    /// Decodes on first access and bounds retained image storage.
    synchronized @Nullable SceneImageView image(ImageResourceId id) {
        @Nullable var cached = images.get(id);
        if (cached != null) return cached;
        @Nullable var source = sources.get(id);
        if (source == null) return null;
        try (var pixels = codecs.decode(source.data(), OPTIONS)) {
            var view = new SceneImageView(pixels.segment(), pixels.width(), pixels.height(), pixels.strideBytes(),
                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, pixels.colorSpace());
            if (images.size() >= 512) images.pollFirstEntry();
            images.put(id, view);
            return view;
        } catch (ImageException damaged) {
            return null;
        }
    }

    /// Drops all borrowed data before the file mapping lifetime ends.
    @Override public synchronized void close() {
        closed = true;
        svgRenderer = null;
        outlines.remove();
        variationInstances.clear();
        faces.clear();
        vectors.clear();
        ids.clear();
        sources.clear();
        images.clear();
    }

    /// Supplies the selected face's vertical alignment targets in device pixels.
    @Override public void beginHinting(FontResourceId id, float ppem, float baseline,
                                       org.glavo.oruto.scene.GlyphBlueZones lines) {
        @Nullable var face = faces.get(id);
        if (face == null) return;
        var metrics = face.metrics();
        float k = ppem / metrics.unitsPerEm();
        lines.beginHinting(baseline, metrics.xHeight() * k, metrics.capHeight() * k);
    }
}
