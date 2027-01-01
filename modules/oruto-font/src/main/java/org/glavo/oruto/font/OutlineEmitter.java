package org.glavo.oruto.font;

import org.glavo.oruto.font.internal.autohint.AutoHintScript;
import org.glavo.oruto.font.internal.hint.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.foreign.MemorySegment;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReferenceArray;

import static org.glavo.oruto.font.TableTag.*;
import static org.glavo.oruto.font.internal.Bytes.*;

/// Emits design and raster outlines with per-instance hinting caches.
@NotNullByDefault
final class OutlineEmitter {
    /// Current variation instance.
    private final FontFace face;
    /// Owner of shared script classifications and TrueType definitions.
    private final OutlineEmitter origin;
    /// TrueType outline reader for the current coordinates.
    private final @Nullable TrueType outlines;
    /// Borrowed compact outlines, interpreted only on demand.
    private final @Nullable MemorySegment cff;
    /// Script classification shared by all coordinates of this font.
    private volatile int @Nullable @Unmodifiable [] hintScripts;
    /// TrueType alignment metrics indexed by writing system.
    private volatile @Nullable AtomicReferenceArray<@Nullable LightMetrics> lightMetrics;
    /// Shared lazy bytecode definitions.
    private volatile @Nullable TrueTypeFontProgram fontProgram;
    /// Prepared sizes for this variation instance.
    private volatile @Nullable TrueTypeProgramCache hintCache;
    /// Unknown, absent or present instruction status on the origin.
    private volatile int instructionStatus;
    /// Optional grid-fitting ranges.
    private final @Nullable MemorySegment gasp;

    /// Binds the default face to its optional outline and grid-fitting tables.
    OutlineEmitter(FontFace face, @Nullable TrueType outlines, @Nullable MemorySegment gasp, @Nullable MemorySegment cff) {
        this.face = face;
        this.origin = this;
        this.outlines = outlines;
        this.gasp = gasp;
        this.cff = cff;
    }

    /// Keeps calibrated metrics and prepared sizes local to this variation.
    OutlineEmitter(FontFace face, @Nullable TrueType outlines, OutlineEmitter origin) {
        this.face = face;
        this.origin = origin;
        this.outlines = outlines;
        this.gasp = origin.gasp;
        this.cff = origin.cff;
    }

    /// Streams a scaled outline, optionally reflecting Y for screen coordinates.
    /// Reuse scratch across sequential calls to avoid allocations after capacity warmup.
    boolean emitOutline(int glyphId, float fontSize, boolean flipY, GlyphOutlineSink sink,
                        GlyphOutlineScratch scratch) {
        Objects.checkIndex(glyphId, face.glyphCount());
        float scale = face.metrics().factor(fontSize);
        if (outlines == null) {
            if (cff == null) throw new UnsupportedFontException("No supported outlines");
            if (scratch.cff == null) scratch.cff = new CFF();
            return scratch.cff.emit(cff, glyphId, fontSize, flipY, sink, face.variations(), null, OutlineHinting.NONE, 0);
        }
        return outlines.emit(glyphId, scale, flipY, sink, scratch);
    }

    /// Emits an unhinted raster outline in screen pixels relative to the design pen.
    /// Use emitOutline for geometry without device quantization.
    private boolean emitUnhintedRasterOutline(int glyphId, float ppem, GlyphOutlineSink sink, GlyphOutlineScratch scratch) {
        Objects.checkIndex(glyphId, face.glyphCount());
        face.metrics().factor(ppem);
        long size26Dot6 = Math.round((double) ppem * 64);
        int scale = size26Dot6 <= 0 || size26Dot6 > Integer.MAX_VALUE
                ? 0 : FixedMath.divFix((int) size26Dot6, face.unitsPerEm());
        if (scale <= 0) return emitOutline(glyphId, ppem, true, sink, scratch);
        if (outlines == null) {
            if (cff == null) throw new UnsupportedFontException("No supported outlines");
            if (scratch.cff == null) scratch.cff = new CFF();
            return scratch.cff.emit(cff, glyphId, face.unitsPerEm(), true, sink, face.variations(), null, OutlineHinting.NONE, scale);
        }
        return outlines.emitUnhintedRasterOutline(face, glyphId, scale, sink, scratch);
    }

    /// Associates each glyph with the closest available calibration profile.
    private int hintScript(int glyph) {
        int @Nullable @Unmodifiable [] scripts = origin.hintScripts;
        if (scripts == null) synchronized (origin) {
            scripts = origin.hintScripts;
            if (scripts == null) {
                scripts = AutoHintScript.classify(origin.face, cp -> AccentFitter.adjustment(cp) != 0);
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
                    case CJK -> CjkMetrics.measure(data, face, true);
                    case INDIC -> CjkMetrics.measure(data, face, false);
                    default -> LatinMetrics.measure(data, face, script);
                };
                cache.set(script, profile);
            }
        }
        return profile;
    }

    /// Identifies the fitting engine used by the light rendering policy.
    OutlineHinting lightHinting() {
        return outlines == null && cff != null ? OutlineHinting.SMOOTH : OutlineHinting.AUTO_LIGHT;
    }

    /// Whether this TrueType face carries global or glyph-specific hinting data.
    boolean hasTrueTypeInstructions() {
        if (outlines == null) return false;
        if (origin.instructionStatus == 0)
            origin.instructionStatus = face.hasTable(FPGM) || face.hasTable(PREP) || face.hasTable(CVT)
                    || outlines.hasInstructions() ? 1 : -1;
        return origin.instructionStatus > 0;
    }

    /// Uses legacy grid fitting for gasp v0 and symmetric grid fitting for v1.
    /// Missing or unusable ranges leave grid fitting available.
    boolean shouldGridFit(float ppem) {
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
        if (fontProgram == null) fontProgram = new TrueTypeFontProgram(face,
                TrueTypeLimits.read(face.required(MAXP), face.unitsPerEm(), u16(face.required(HEAD), 16)));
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

    /// Selects the fallback geometry before exposing any points to the sink.
    boolean emitOutline(int glyphId, float fontSize, boolean flipY, OutlineHinting hinting,
                        GlyphOutlineSink sink, GlyphOutlineScratch scratch, boolean raster) {
        Objects.requireNonNull(hinting);
        if (hinting != OutlineHinting.NONE && outlines == null && cff != null) {
            Objects.checkIndex(glyphId, face.glyphCount());
            face.metrics().factor(fontSize);
            if (scratch.cff == null) scratch.cff = new CFF();
            if (scratch.cffHints == null) scratch.cffHints = new CFFHintMap();
            // Native smooth masks and LIGHT share the device grid even without declared stems.
            var mode = raster && hinting == OutlineHinting.SMOOTH ? OutlineHinting.AUTO_LIGHT : hinting;
            return scratch.cff.emit(cff, glyphId, fontSize, flipY, sink, face.variations(), scratch.cffHints, mode, 0);
        }
        if (hinting == OutlineHinting.AUTO_LIGHT) {
            Objects.checkIndex(glyphId, face.glyphCount());
            face.metrics().factor(fontSize);
            if (outlines == null) return false;
            int mapping = hintScript(glyphId);
            var profile = lightMetrics(outlines, mapping & AutoHintScript.PROFILE_MASK);
            int cp = mapping >>> 11;
            if ((mapping & AutoHintScript.INFERRED) != 0) cp = -cp;
            return outlines.emitLight(origin.face, glyphId, cp, fontSize, profile, flipY, sink, scratch);
        }
        if (hinting != OutlineHinting.NONE && outlines != null && (raster || hasTrueTypeInstructions())) {
            Objects.checkIndex(glyphId, face.glyphCount());
            face.metrics().factor(fontSize);
            if (scratch.hintState == null) scratch.hintState = new TrueTypeHintState(GlyphOutlineScratch.MAX_DEPTH);
            scratch.hintState.fitted = false;
            if (cache().begin(face, Math.round(fontSize * 64), hinting, scratch.hintState)) {
                int status = outlines.tryEmitHinted(face, glyphId, flipY, raster, sink, scratch);
                if (status >= 0) return status > 0;
            }
        }
        if (raster) {
            float fallbackSize = hinting != OutlineHinting.NONE && outlines != null
                    && (u16(face.required(HEAD), 16) & 8) != 0 ? Math.max(1f, Math.round(fontSize)) : fontSize;
            return emitUnhintedRasterOutline(glyphId, fallbackSize, sink, scratch);
        }
        return emitOutline(glyphId, fontSize, flipY, sink, scratch);
    }
}
