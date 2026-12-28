package org.glavo.oruto.conformance;

import java.io.IOException;
import java.io.PrintStream;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.glavo.oruto.font.DecodedFont;
import org.glavo.oruto.font.FontCollection;
import org.glavo.oruto.font.FontException;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.GlyphOutlineScratch;
import org.glavo.oruto.font.GlyphOutlineSink;
import org.glavo.oruto.font.OutlineHinting;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FT_Outline_Funcs;
import org.lwjgl.util.freetype.FT_Vector;
import static org.lwjgl.util.freetype.FreeType.*;

/// Single-threaded command-level glyph outline and advance comparer mirroring upstream fauntlet.
@NotNullByDefault
public final class FauntletComparer implements AutoCloseable {
    /// Result counters and sample diagnostics for one font file.
    @NotNullByDefault
    public record Summary(String path, int faces, int instances, long glyphs, int outlineMismatches,
                          int advanceMismatches, int errors, int skippedNonScalable, int skippedHandjet,
                          @Unmodifiable List<String> samples) {
        /// Returns true when no outline mismatches, advance mismatches, or load errors occurred.
        public boolean passed() {
            return outlineMismatches == 0 && advanceMismatches == 0 && errors == 0;
        }
    }

    /// Buffers raw Oruto commands until post-call origin and advance metadata are available.
    @NotNullByDefault
    private static final class RecordingSink implements GlyphOutlineSink {
        /// Command opcodes: 0 move, 1 line, 2 quad, 3 cubic, 4 close.
        private byte[] ops = new byte[64];
        /// Packed coordinates for each command.
        private float[] coords = new float[256];
        /// Active command and coordinate counts.
        private int opCount, coordCount;

        /// Clears previous commands while retaining peak capacity.
        void reset() {
            opCount = coordCount = 0;
        }

        /// Reserves room for one command and up to six scalar coordinates.
        private void ensure(int extraCoords) {
            if (opCount == ops.length) ops = Arrays.copyOf(ops, ops.length * 2);
            if (coordCount + extraCoords > coords.length) {
                coords = Arrays.copyOf(coords, Math.max(coords.length * 2, coordCount + extraCoords));
            }
        }

        /// Records a contour start.
        @Override public void moveTo(float x, float y) {
            ensure(2);
            ops[opCount++] = 0;
            coords[coordCount++] = x;
            coords[coordCount++] = y;
        }

        /// Records a straight line.
        @Override public void lineTo(float x, float y) {
            ensure(2);
            ops[opCount++] = 1;
            coords[coordCount++] = x;
            coords[coordCount++] = y;
        }

        /// Records a quadratic segment.
        @Override public void quadTo(float cx, float cy, float x, float y) {
            ensure(4);
            ops[opCount++] = 2;
            coords[coordCount++] = cx;
            coords[coordCount++] = cy;
            coords[coordCount++] = x;
            coords[coordCount++] = y;
        }

        /// Records a cubic segment.
        @Override public void cubicTo(float c1x, float c1y, float c2x, float c2y, float x, float y) {
            ensure(6);
            ops[opCount++] = 3;
            coords[coordCount++] = c1x;
            coords[coordCount++] = c1y;
            coords[coordCount++] = c2x;
            coords[coordCount++] = c2y;
            coords[coordCount++] = x;
            coords[coordCount++] = y;
        }

        /// Records contour closure.
        @Override public void closePath() {
            ensure(0);
            ops[opCount++] = 4;
        }

        /// Replays commands into {@code pen} with optional origin shift, Y reflection, and half-unit midpoint truncation.
        void replay(RegularizingPen pen, float shiftX, boolean flipY, boolean truncateHalfUnits) {
            int p = 0;
            for (int i = 0; i < opCount; i++) {
                switch (ops[i]) {
                    case 0 -> {
                        float x = transformX(coords[p++], shiftX, truncateHalfUnits);
                        float y = transformY(coords[p++], flipY, truncateHalfUnits);
                        pen.moveTo(x, y);
                    }
                    case 1 -> {
                        float x = transformX(coords[p++], shiftX, truncateHalfUnits);
                        float y = transformY(coords[p++], flipY, truncateHalfUnits);
                        pen.lineTo(x, y);
                    }
                    case 2 -> {
                        float cx = transformX(coords[p++], shiftX, truncateHalfUnits);
                        float cy = transformY(coords[p++], flipY, truncateHalfUnits);
                        float x = transformX(coords[p++], shiftX, truncateHalfUnits);
                        float y = transformY(coords[p++], flipY, truncateHalfUnits);
                        pen.quadTo(cx, cy, x, y);
                    }
                    case 3 -> {
                        float c1x = transformX(coords[p++], shiftX, truncateHalfUnits);
                        float c1y = transformY(coords[p++], flipY, truncateHalfUnits);
                        float c2x = transformX(coords[p++], shiftX, truncateHalfUnits);
                        float c2y = transformY(coords[p++], flipY, truncateHalfUnits);
                        float x = transformX(coords[p++], shiftX, truncateHalfUnits);
                        float y = transformY(coords[p++], flipY, truncateHalfUnits);
                        pen.cubicTo(c1x, c1y, c2x, c2y, x, y);
                    }
                    default -> pen.closePath();
                }
            }
        }

        /// Applies midpoint truncation before adding any origin shift.
        private static float transformX(float value, float shiftX, boolean truncateHalfUnits) {
            return (truncateHalfUnits ? truncateHalfUnit(value) : value) + shiftX;
        }

        /// Applies optional Y reflection and midpoint truncation in Y-up coordinates.
        private static float transformY(float value, boolean flipY, boolean truncateHalfUnits) {
            float y = flipY ? -value : value;
            return truncateHalfUnits ? truncateHalfUnit(y) : y;
        }

        /// Truncates only exact half-subpixel values produced by implied quadratic midpoints.
        private static float truncateHalfUnit(float value) {
            double scaled = value * 64.0;
            double truncated = scaled < 0.0 ? Math.ceil(scaled) : Math.floor(scaled);
            return Math.abs(scaled - truncated) == 0.5 ? (float) (truncated / 64.0) : value;
        }
    }

    /// Owned FreeType library handle.
    private final long library;
    /// Reusable FreeType decomposition callbacks.
    private final FT_Outline_Funcs callbacks;
    /// Reusable element buffers for FreeType and Oruto.
    private final List<PathElement> ftElements = new ArrayList<>();
    /// Reusable Oruto element buffer.
    private final List<PathElement> orutoElements = new ArrayList<>();
    /// Regularizing pen fed by FreeType callbacks.
    private final RegularizingPen ftPen = new RegularizingPen(ftElements, false);
    /// Regularizing pen fed by Oruto replay.
    private final RegularizingPen orutoPen = new RegularizingPen(orutoElements, false);
    /// Intermediate sink capturing Oruto outlines before post-call metadata inspection.
    private final RecordingSink recorder = new RecordingSink();
    /// Reusable outline scratch across glyphs.
    private final GlyphOutlineScratch scratch = new GlyphOutlineScratch();
    /// Whether the active FreeType decomposition uses scaled 26.6 coordinates.
    private boolean callbackScaled;

    /// Creates a comparer backed by FreeType's TrueType v40 interpreter.
    public FauntletComparer() {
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
        callbacks = FT_Outline_Funcs.calloc()
                .move_to((p, user) -> {
                    var v = FT_Vector.create(p);
                    ftPen.moveTo(ftCoord(v.x()), ftCoord(v.y()));
                    return 0;
                })
                .line_to((p, user) -> {
                    var v = FT_Vector.create(p);
                    ftPen.lineTo(ftCoord(v.x()), ftCoord(v.y()));
                    return 0;
                })
                .conic_to((c, p, user) -> {
                    var a = FT_Vector.create(c);
                    var v = FT_Vector.create(p);
                    ftPen.quadTo(ftCoord(a.x()), ftCoord(a.y()), ftCoord(v.x()), ftCoord(v.y()));
                    return 0;
                })
                .cubic_to((c1, c2, p, user) -> {
                    var a = FT_Vector.create(c1);
                    var b = FT_Vector.create(c2);
                    var v = FT_Vector.create(p);
                    ftPen.cubicTo(ftCoord(a.x()), ftCoord(a.y()), ftCoord(b.x()), ftCoord(b.y()),
                            ftCoord(v.x()), ftCoord(v.y()));
                    return 0;
                });
    }

    /// Releases native callback stubs and the FreeType library.
    @Override public void close() {
        callbacks.move_to().free();
        callbacks.line_to().free();
        callbacks.conic_to().free();
        callbacks.cubic_to().free();
        callbacks.free();
        require(FT_Done_FreeType(library));
    }

    /// Converts a FreeType coordinate to pixels when scaled or design units when unscaled.
    private float ftCoord(long value) {
        return callbackScaled ? value / 64.0f : (float) value;
    }

    /// Throws on nonzero FreeType error codes.
    private static void require(int error) {
        if (error != 0) throw new IllegalArgumentException("FreeType error " + error);
    }

    /// Compares every face, size, normalized variation location, and hinting mode for one font file.
    public Summary compare(String pathLabel, byte[] bytes, FauntletOptions.Config config,
                           @Nullable PrintStream stdout, @Nullable PrintStream stderr) {
        return compare(pathLabel, bytes, config, stdout, stderr, null);
    }

    /// Compares one font file with optional cross-thread early termination on {@code --exit-on-fail}.
    public Summary compare(String pathLabel, byte[] bytes, FauntletOptions.Config config,
                           @Nullable PrintStream stdout, @Nullable PrintStream stderr,
                           @Nullable AtomicBoolean abort) {
        final FontCollection fonts;
        try {
            fonts = FontCollection.parse(MemorySegment.ofArray(bytes));
        } catch (FontException ex) {
            if (stdout != null) stdout.println("warning: skipping non-SFNT or unreadable font " + pathLabel + ": " + ex.getMessage());
            return new Summary(pathLabel, 0, 0, 0, 0, 0, 0, 0, 0, List.of());
        }
        if (config.printPaths() && stdout != null) stdout.println("[" + pathLabel + "]");
        var data = DecodedFont.bytes(fonts);
        int faces = fonts.faceCount();
        int instances = 0, outlineMismatches = 0, advanceMismatches = 0, errors = 0;
        int skippedNonScalable = 0, skippedHandjet = 0;
        long glyphs = 0;
        var samples = new ArrayList<String>();
        try (var arena = Arena.ofConfined(); var stack = MemoryStack.stackPush()) {
            var pinned = arena.allocate(data.byteSize()).copyFrom(data).asByteBuffer();
            var faceOut = stack.mallocPointer(1);
            for (int faceIndex = 0; faceIndex < faces; faceIndex++) {
                var baseFace = fonts.face(faceIndex);
                int axisCount = baseFace.variationAxes().size();
                for (float ppem : config.ppemSizes()) {
                    if (axisCount > 0) {
                        for (short coord : config.varCoordsF2Dot14()) {
                            short[] tuple = new short[axisCount];
                            Arrays.fill(tuple, coord);
                            for (var mode : config.hintingModes()) {
                                if (abort != null && abort.get()) {
                                    return new Summary(pathLabel, faces, instances, glyphs, outlineMismatches,
                                            advanceMismatches, errors, skippedNonScalable, skippedHandjet,
                                            List.copyOf(samples));
                                }
                                var instance = new FauntletOptions.Instance(faceIndex, ppem, tuple, mode);
                                if (config.printInstances() && stdout != null) stdout.println(instance);
                                var outcome = compareInstance(pathLabel, pinned, baseFace, instance, config,
                                        stack, faceOut, stderr, samples);
                                instances++;
                                glyphs += outcome.glyphs;
                                outlineMismatches += outcome.outlineMismatches;
                                advanceMismatches += outcome.advanceMismatches;
                                errors += outcome.errors;
                                skippedNonScalable += outcome.skippedNonScalable;
                                skippedHandjet += outcome.skippedHandjet;
                                if (config.exitOnFail() && (outcome.outlineMismatches > 0
                                        || outcome.advanceMismatches > 0 || outcome.errors > 0)) {
                                    if (abort != null) abort.set(true);
                                    return new Summary(pathLabel, faces, instances, glyphs, outlineMismatches,
                                            advanceMismatches, errors, skippedNonScalable, skippedHandjet,
                                            List.copyOf(samples));
                                }
                            }
                        }
                    } else {
                        for (var mode : config.hintingModes()) {
                            if (abort != null && abort.get()) {
                                return new Summary(pathLabel, faces, instances, glyphs, outlineMismatches,
                                        advanceMismatches, errors, skippedNonScalable, skippedHandjet,
                                        List.copyOf(samples));
                            }
                            var instance = new FauntletOptions.Instance(faceIndex, ppem,
                                    FauntletOptions.EMPTY_COORDS, mode);
                            if (config.printInstances() && stdout != null) stdout.println(instance);
                            var outcome = compareInstance(pathLabel, pinned, baseFace, instance, config,
                                    stack, faceOut, stderr, samples);
                            instances++;
                            glyphs += outcome.glyphs;
                            outlineMismatches += outcome.outlineMismatches;
                            advanceMismatches += outcome.advanceMismatches;
                            errors += outcome.errors;
                            skippedNonScalable += outcome.skippedNonScalable;
                            skippedHandjet += outcome.skippedHandjet;
                            if (config.exitOnFail() && (outcome.outlineMismatches > 0
                                    || outcome.advanceMismatches > 0 || outcome.errors > 0)) {
                                if (abort != null) abort.set(true);
                                return new Summary(pathLabel, faces, instances, glyphs, outlineMismatches,
                                        advanceMismatches, errors, skippedNonScalable, skippedHandjet,
                                        List.copyOf(samples));
                            }
                        }
                    }
                }
            }
        }
        return new Summary(pathLabel, faces, instances, glyphs, outlineMismatches, advanceMismatches, errors,
                skippedNonScalable, skippedHandjet, List.copyOf(samples));
    }

    /// Mutable counters returned for one instance comparison.
    @NotNullByDefault
    private static final class Outcome {
        /// Number of loaded glyphs compared.
        long glyphs;
        /// Failure and skip counts for this instance.
        int outlineMismatches, advanceMismatches, errors, skippedNonScalable, skippedHandjet;
    }

    /// Compares all glyphs for one fresh {@code FT_Face} instance to avoid sticky variation state.
    private Outcome compareInstance(String pathLabel, java.nio.ByteBuffer pinned, FontFace baseFace,
                                    FauntletOptions.Instance instance, FauntletOptions.Config config,
                                    MemoryStack stack, org.lwjgl.PointerBuffer faceOut,
                                    @Nullable PrintStream stderr, List<String> samples) {
        var outcome = new Outcome();
        if (FT_New_Memory_Face(library, pinned, instance.faceIndex(), faceOut) != 0) {
            return outcome;
        }
        var face = FT_Face.create(faceOut.get(0));
        try {
            if (!FT_IS_SCALABLE(face)) {
                outcome.skippedNonScalable++;
                return outcome;
            }
            var mode = instance.hinting();
            if (mode.engine() == FauntletHinting.Engine.AUTO) {
                if (org.lwjgl.system.MemoryUtil.memGetAddress(face.address() + FT_Face.FAMILY_NAME) != 0L) {
                    @Nullable String family = face.family_nameString();
                    if (family != null && family.contains("Handjet")) {
                        outcome.skippedHandjet++;
                        return outcome;
                    }
                }
            }
            float ppem = instance.ppem();
            boolean isScaled = ppem != 0.0f;
            boolean tricky = FT_IS_TRICKY(face);
            int loadFlags = FT_LOAD_NO_BITMAP;
            if (!tricky) loadFlags |= mode.freetypeLoadFlags();
            if (isScaled) {
                long charSize = (long) (ppem * 64.0);
                if (FT_Set_Char_Size(face, charSize, charSize, 72, 72) != 0) {
                    return outcome;
                }
            } else {
                loadFlags |= FT_LOAD_NO_SCALE | FT_LOAD_NO_HINTING | FT_LOAD_NO_AUTOHINT;
            }
            short[] coords = instance.coordsF2Dot14();
            if (coords.length > 0 && !allZero(coords)) {
                var blend = stack.mallocCLong(coords.length);
                for (short coord : coords) blend.put(((long) coord) << 2);
                FT_Set_Var_Blend_Coordinates(face, blend.flip());
            }
            var faceInstance = coords.length == 0
                    ? baseFace : baseFace.withVariations(VariationCoordinates.ofF2Dot14(coords));
            OutlineHinting orutoMode = selectOrutoMode(faceInstance, isScaled, tricky, mode);
            int scale16Dot16 = isScaled ? (int) face.size().metrics().x_scale() : 0;
            int glyphCount = (int) Math.min(face.num_glyphs(), faceInstance.glyphCount());
            boolean checkScaledAdvance = isScaled && (mode.engine() == FauntletHinting.Engine.NONE
                    || (mode.engine() == FauntletHinting.Engine.INTERPRETER && faceInstance.hasTrueTypeOutlines()));
            for (int gid = 0; gid < glyphCount; gid++) {
                if (FT_Load_Glyph(face, gid, loadFlags) != 0) continue;
                outcome.glyphs++;
                callbackScaled = isScaled;
                ftPen.reset(isScaled);
                require(FT_Outline_Decompose(face.glyph().outline(), callbacks, 0));
                float ftAdvance = face.glyph().metrics().horiAdvance() / (isScaled ? 64.0f : 1.0f);
                recorder.reset();
                try {
                    if (isScaled) {
                        faceInstance.emitRasterOutline(gid, ppem, orutoMode, recorder, scratch);
                    } else {
                        faceInstance.emitOutline(gid, faceInstance.unitsPerEm(), false, recorder, scratch);
                    }
                } catch (RuntimeException ex) {
                    outcome.errors++;
                    String msg = prefix(pathLabel, instance, gid) + " error: " + ex;
                    if (stderr != null) stderr.println(msg);
                    if (samples.size() < 10) samples.add(msg);
                    if (config.exitOnFail()) return outcome;
                    continue;
                }
                orutoPen.reset(isScaled);
                float shiftX = 0.0f;
                if (faceInstance.hasTrueTypeOutlines()) {
                    if (!isScaled) {
                        shiftX = DecodedFont.unscaledOriginShift(faceInstance, gid);
                    } else if (!DecodedFont.originApplied(scratch)) {
                        shiftX = DecodedFont.scaleFUnit(DecodedFont.unscaledOriginShift(faceInstance, gid),
                                scale16Dot16) / 64.0f;
                    }
                }
                boolean truncateHalf = isScaled && faceInstance.hasTrueTypeOutlines();
                recorder.replay(orutoPen, shiftX, isScaled, truncateHalf);
                if (!isScaled) {
                    float orutoAdvance = faceInstance.horizontalAdvance(gid);
                    if (!advanceMatches(faceInstance, gid, ftAdvance, orutoAdvance)) {
                        outcome.advanceMismatches++;
                        String msg = prefix(pathLabel, instance, gid)
                                + " advance doesn't match:\nFreeType: " + ftAdvance + "\nOruto:    " + orutoAdvance;
                        if (stderr != null) stderr.println(msg);
                        if (samples.size() < 10) samples.add(msg);
                        if (config.exitOnFail()) return outcome;
                    }
                    if (mode.equals(FauntletHinting.Mode.NONE)
                            && FT_Load_Glyph(face, gid, loadFlags | FT_LOAD_LINEAR_DESIGN) == 0) {
                        float linearAdvance = face.glyph().linearHoriAdvance();
                        if (!advanceMatches(faceInstance, gid, linearAdvance, orutoAdvance)) {
                            outcome.advanceMismatches++;
                            String msg = prefix(pathLabel, instance, gid)
                                    + " linear advance doesn't match:\nFreeType: " + linearAdvance
                                    + "\nOruto:    " + orutoAdvance;
                            if (stderr != null) stderr.println(msg);
                            if (samples.size() < 10) samples.add(msg);
                            if (config.exitOnFail()) return outcome;
                        }
                    }
                } else if (checkScaledAdvance) {
                    int rawAdvance = DecodedFont.hintedHorizontalAdvance26Dot6(scratch);
                    if (mode.engine() == FauntletHinting.Engine.INTERPRETER && !DecodedFont.fitted(scratch)) {
                        rawAdvance = (rawAdvance + 32) & ~63;
                    }
                    float orutoAdvance = faceInstance.hasTrueTypeOutlines()
                            ? rawAdvance / 64.0f
                            : DecodedFont.scaleFUnit(faceInstance.horizontalAdvance(gid), scale16Dot16) / 64.0f;
                    if (!advanceMatches(faceInstance, gid, ftAdvance, orutoAdvance)) {
                        outcome.advanceMismatches++;
                        String msg = prefix(pathLabel, instance, gid)
                                + " advance doesn't match:\nFreeType: " + ftAdvance + "\nOruto:    " + orutoAdvance;
                        if (stderr != null) stderr.println(msg);
                        if (samples.size() < 10) samples.add(msg);
                        if (config.exitOnFail()) return outcome;
                    }
                }
                if (!ftElements.equals(orutoElements)) {
                    outcome.outlineMismatches++;
                    String diff = PathDiff.unified(ftElements, orutoElements);
                    String msg = prefix(pathLabel, instance, gid) + " outline doesn't match:\n" + diff;
                    if (stderr != null) stderr.print(msg);
                    if (samples.size() < 10) samples.add(msg);
                    break;
                }
            }
            return outcome;
        } finally {
            require(FT_Done_Face(face));
        }
    }

    /// Selects the Oruto outline hinting policy corresponding to a fauntlet mode.
    private static OutlineHinting selectOrutoMode(FontFace face, boolean isScaled, boolean tricky,
                                                  FauntletHinting.Mode mode) {
        if (!isScaled || mode.engine() == FauntletHinting.Engine.NONE) return OutlineHinting.NONE;
        if (tricky && face.hasTrueTypeOutlines()) return OutlineHinting.STRONG;
        return switch (mode.engine()) {
            case NONE -> OutlineHinting.NONE;
            case AUTO -> OutlineHinting.AUTO_LIGHT;
            case INTERPRETER -> {
                if (mode.target() == FauntletHinting.Target.MONO && face.hasTrueTypeOutlines()) {
                    yield OutlineHinting.STRONG;
                }
                if (mode.target() == FauntletHinting.Target.LIGHT && face.hasCffOutlines()) {
                    yield OutlineHinting.AUTO_LIGHT;
                }
                yield OutlineHinting.SMOOTH;
            }
            case ALL -> throw new IllegalStateException("Unexpected Engine.ALL");
        };
    }

    /// Applies upstream fauntlet's tolerance when HVAR and gvar report differing advance deltas.
    private static boolean advanceMatches(FontFace face, int gid, float ftAdvance, float orutoAdvance) {
        if (ftAdvance == orutoAdvance) return true;
        int @Nullable [] deltas = DecodedFont.hvarAndGvarAdvanceDeltas(face, gid);
        return deltas != null && deltas[0] != deltas[1] && Math.abs(ftAdvance - orutoAdvance) <= 1.0f;
    }

    /// Checks whether every normalized coordinate in the tuple is zero.
    private static boolean allZero(short[] coords) {
        for (short coord : coords) if (coord != 0) return false;
        return true;
    }

    /// Formats the diagnostic header matching upstream fauntlet.
    private static String prefix(String pathLabel, FauntletOptions.Instance instance, int gid) {
        return "[" + pathLabel + "#" + instance.faceIndex() + " ppem: " + instance.ppem()
                + " coords: " + Arrays.toString(instance.coordsF2Dot14())
                + " hinting: " + instance.hinting() + "] glyph id " + gid;
    }

    /// Expands literal paths, directories, and glob patterns ({@code *}, {@code ?}, {@code **}, {@code [...]}).
    public static @Unmodifiable List<Path> expandGlobs(List<String> patterns, Path baseDir) throws IOException {
        var normalizedBase = baseDir.toAbsolutePath().normalize();
        var results = new TreeSet<Path>();
        for (String raw : patterns) {
            String normalized = raw.replace('\\', '/');
            if (!hasGlob(normalized)) {
                var candidate = normalizedBase.resolve(raw).normalize();
                if (Files.isDirectory(candidate)) {
                    try (var stream = Files.walk(candidate)) {
                        stream.filter(Files::isRegularFile)
                                .filter(FauntletComparer::isFontExtension)
                                .map(p -> p.toAbsolutePath().normalize())
                                .forEach(results::add);
                    }
                } else {
                    results.add(candidate.toAbsolutePath().normalize());
                }
                continue;
            }
            var absPattern = isAbsolutePattern(normalized) ? normalized
                    : normalizedBase.toString().replace('\\', '/') + "/" + normalized;
            var root = globRoot(normalizedBase, raw);
            var matcher = FileSystems.getDefault().getPathMatcher("glob:" + absPattern);
            var collapsed = absPattern.contains("**/")
                    ? FileSystems.getDefault().getPathMatcher("glob:" + absPattern.replace("**/", "")) : null;
            if (!Files.exists(root)) continue;
            try (var stream = Files.walk(root)) {
                stream.filter(Files::isRegularFile)
                        .map(p -> p.toAbsolutePath().normalize())
                        .filter(p -> matcher.matches(p) || (collapsed != null && collapsed.matches(p)))
                        .forEach(results::add);
            }
        }
        return List.copyOf(results);
    }

    /// Returns true if the pattern contains glob syntax characters.
    private static boolean hasGlob(String pattern) {
        for (int i = 0; i < pattern.length(); i++) {
            char ch = pattern.charAt(i);
            if (ch == '*' || ch == '?' || ch == '[' || ch == '{') return true;
        }
        return false;
    }

    /// Checks whether a slash-normalized pattern is absolute without parsing glob metacharacters as a path.
    private static boolean isAbsolutePattern(String normalized) {
        return normalized.startsWith("/")
                || (normalized.length() >= 3 && Character.isLetter(normalized.charAt(0))
                && normalized.charAt(1) == ':' && normalized.charAt(2) == '/');
    }

    /// Computes the longest non-glob directory prefix to bound filesystem traversal.
    private static Path globRoot(Path baseDir, String raw) {
        String normalized = raw.replace('\\', '/');
        int firstGlob = -1;
        for (int i = 0; i < normalized.length(); i++) {
            char ch = normalized.charAt(i);
            if (ch == '*' || ch == '?' || ch == '[' || ch == '{') {
                firstGlob = i;
                break;
            }
        }
        int slash = firstGlob < 0 ? normalized.length() : normalized.lastIndexOf('/', firstGlob);
        if (slash < 0) return baseDir;
        String prefix = normalized.substring(0, slash == 0 ? 1 : slash);
        var path = Path.of(prefix);
        return path.isAbsolute() ? path.normalize() : baseDir.resolve(path).normalize();
    }

    /// Recognizes SFNT, TTC, WOFF, and WOFF2 file extensions during directory walks.
    private static boolean isFontExtension(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".ttf") || name.endsWith(".otf") || name.endsWith(".ttc")
                || name.endsWith(".otc") || name.endsWith(".woff") || name.endsWith(".woff2");
    }
}
