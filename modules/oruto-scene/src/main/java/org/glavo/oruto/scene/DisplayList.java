package org.glavo.oruto.scene;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.scene.Tape.*;

/// Immutable drawing commands with local bounds and transitive resource dependencies.
@NotNullByDefault
public final class DisplayList {
    /// Shared empty recording.
    public static final DisplayList EMPTY = new DisplayList(new Tape());

    /// Opcode stream with one optional boolean bit per command.
    private final int @Unmodifiable [] ops;
    /// Geometry and scalar operands in command order.
    private final float @Unmodifiable [] floats;
    /// Immutable operands in command order.
    private final Object @Unmodifiable [] refs;
    /// Conservative local extent of recorded draws.
    private final Rect bounds;
    /// Whether a layer can modify the background outside the recorded geometry.
    private final boolean unboundedWrites;
    /// Whether this fragment or any nested child draws an external surface.
    private final boolean hasExternalSurfaces;
    /// Source area sampled by optical glass in this fragment.
    private final Rect lensArea;
    /// Maximum blur radius of any unclipped backdrop blur layer inside this fragment.
    private final float unboundedLensRadius;
    /// Cumulative number of indexed mesh triangles in this fragment and nested fragments.
    private final int meshTriangleCount;
    /// Referenced images including child fragments.
    private final @Unmodifiable Set<ImageResourceId> images;
    /// Referenced font faces including child fragments.
    private final @Unmodifiable Set<FontResourceId> fonts;
    /// Bitmask of {@link SceneColorFlags} across recorded paints and child fragments.
    private final int colorFlags;
    /// Maximum conservative luminance multiplier relative to diffuse white (`>= 1.0`).
    private final float peakLuminance;

    /// Freezes only the used portions of the three streams.
    private DisplayList(Tape tape) {
        ops = Arrays.copyOf(tape.ops, tape.commands);
        floats = Arrays.copyOf(tape.floats, tape.scalars);
        refs = Arrays.copyOf(tape.refs, tape.references);
        bounds = tape.bounds;
        unboundedWrites = tape.unboundedWrites;
        hasExternalSurfaces = tape.hasExternalSurfaces;
        lensArea = tape.lensArea;
        unboundedLensRadius = tape.unboundedLensRadius;
        meshTriangleCount = tape.meshTriangleCount;
        images = Set.copyOf(tape.images);
        fonts = Set.copyOf(tape.fonts);
        colorFlags = tape.colorFlags;
        peakLuminance = tape.peakLuminance;
    }

    /// Records synchronously and invalidates the canvas even when the callback throws.
    public static DisplayList record(Consumer<Canvas> recorder) {
        var tape = new Tape();
        new RecordingCanvas(tape).record(recorder);
        return tape.commands == 0 ? EMPTY : new DisplayList(tape);
    }

    /// Whether no commands were recorded.
    public boolean isEmpty() {
        return ops.length == 0;
    }

    /// Top-level commands including scope boundaries.
    public int commandCount() {
        return ops.length;
    }

    /// Bounds of finite draws after transforms and clips. See [#hasUnboundedWrites()].
    public Rect bounds() {
        return bounds;
    }

    /// Whether writes may extend to the enclosing clip regardless of [#bounds()].
    public boolean hasUnboundedWrites() {
        return unboundedWrites;
    }

    /// Whether this fragment or any nested fragment draws an external surface.
    public boolean hasExternalSurfaces() {
        return hasExternalSurfaces;
    }

    /// Conservative backdrop dependencies, including nested fragments.
    public Rect lensArea() { return lensArea; }

    /// Whether an unclipped backdrop blur layer requires propagating any enclosing damage across this fragment.
    public boolean hasUnboundedLens() { return unboundedLensRadius > 0; }

    /// Maximum local blur radius of any unclipped backdrop blur layer in this fragment.
    public float unboundedLensRadius() { return unboundedLensRadius; }

    /// Cumulative number of indexed mesh triangles recorded in this fragment and nested fragments.
    public int meshTriangleCount() { return meshTriangleCount; }

    /// All referenced image handles.
    public @Unmodifiable Set<ImageResourceId> imageDependencies() {
        return images;
    }

    /// All referenced font faces.
    public @Unmodifiable Set<FontResourceId> fontDependencies() {
        return fonts;
    }

    /// Bitmask of {@link SceneColorFlags} present in this display list.
    public int colorFlags() {
        return colorFlags;
    }

    /// Conservative peak luminance multiplier relative to diffuse white (`>= 1.0`).
    public float peakLuminance() {
        return peakLuminance;
    }

    /// Replays primitive operands and passes each child to the sink by reference.
    public void replay(DisplayListSink sink) {
        play(Objects.requireNonNull(sink), -1);
    }

    /// Expands up to 128 nested fragments, rejecting deeper recursion.
    public void replayFlattened(DisplayListSink sink) {
        play(Objects.requireNonNull(sink), 128);
    }

    /// Negative depth preserves child references. All cursors are stack-local.
    private void play(DisplayListSink sink, int depth) {
        int f = 0, r = 0;
        for (int op : ops) {
            switch (op & ~FLAG) {
                case PUSH_TRANSFORM -> sink.pushTransform(floats[f++], floats[f++], floats[f++], floats[f++],
                        floats[f++], floats[f++]);
                case POP_TRANSFORM -> sink.popTransform();
                case PUSH_RECT_CLIP -> sink.pushRectClip(floats[f++], floats[f++], floats[f++], floats[f++]);
                case PUSH_ROUNDED_RECT_CLIP -> sink.pushRoundedRectClip(floats[f++], floats[f++], floats[f++],
                        floats[f++], floats[f++], floats[f++], floats[f++], floats[f++]);
                case PUSH_PATH_CLIP -> sink.pushPathClip((Path) refs[r++], (FillRule) refs[r++]);
                case POP_CLIP -> sink.popClip();
                case PUSH_LAYER -> sink.pushLayer(floats[f++], (BlendMode) refs[r++], (op & FLAG) != 0,
                        floats[f++], floats[f++], floats[f++], floats[f++], floats[f++]);
                case POP_LAYER -> sink.popLayer();
                case FILL_RECT -> sink.fillRect(floats[f++], floats[f++], floats[f++], floats[f++],
                        (Brush) refs[r++]);
                case FILL_ROUNDED_RECT -> sink.fillRoundedRect(floats[f++], floats[f++], floats[f++], floats[f++],
                        floats[f++], floats[f++], floats[f++], floats[f++], (Brush) refs[r++]);
                case STROKE_ROUNDED_RECT -> sink.strokeRoundedRect(floats[f++], floats[f++], floats[f++],
                        floats[f++], floats[f++], floats[f++], floats[f++], floats[f++], floats[f++],
                        (Brush) refs[r++]);
                case EXTERNAL -> {
                    var draw = (Tape.External) refs[r++];
                    sink.drawExternalSurface(draw.id(), draw.revision(), draw.destination(), draw.sampling(), draw.opacity());
                }
                case MESH -> sink.drawTriangleMesh((TriangleMesh) refs[r++]);
                case GLASS -> sink.drawOpticalGlass((org.glavo.oruto.base.geometry.RoundedRect) refs[r++], (OpticalGlassSpec) refs[r++]);
                case DRAW_SHADOW -> sink.drawShadow(floats[f++], floats[f++], floats[f++], floats[f++],
                        floats[f++], floats[f++], floats[f++], floats[f++], floats[f++], floats[f++], floats[f++],
                        floats[f++], (Color) refs[r++], (op & FLAG) != 0);
                case FILL_PATH -> sink.fillPath((Path) refs[r++], (FillRule) refs[r++], (Brush) refs[r++]);
                case STROKE_PATH -> sink.strokePath((Path) refs[r++], (Stroke) refs[r++], (Brush) refs[r++]);
                case DRAW_IMAGE -> sink.drawImage((ImageResourceId) refs[r++], floats[f++], floats[f++],
                        floats[f++], floats[f++], (op & FLAG) != 0, floats[f++], floats[f++], floats[f++],
                        floats[f++], (ImageSampling) refs[r++], floats[f++]);
                case DRAW_GLYPH_RUN -> sink.drawGlyphRun((GlyphRun) refs[r++], floats[f++], floats[f++],
                        (Brush) refs[r++]);
                case DRAW_DISPLAY_LIST -> {
                    var child = (DisplayList) refs[r++];
                    if (depth < 0) {
                        sink.drawDisplayList(child);
                    } else if (depth == 0) {
                        throw new IllegalStateException("Display list nesting exceeds 128");
                    } else if (sink.shouldReplay(child)) {
                        child.play(sink, depth - 1);
                    }
                }
                default -> throw new AssertionError(op);
            }
        }
    }

    /// Compares independently recorded fragments by command content.
    @Override
    public boolean equals(@Nullable Object other) {
        return this == other || other instanceof DisplayList list && Arrays.equals(ops, list.ops)
                && Arrays.equals(floats, list.floats) && Arrays.equals(refs, list.refs);
    }

    /// Hashes the three operand streams.
    @Override
    public int hashCode() {
        return 31 * (31 * Arrays.hashCode(ops) + Arrays.hashCode(floats)) + Arrays.hashCode(refs);
    }

    /// Maximum number of individual rectangles emitted by {@link #diffDamage} before falling back to full bounds.
    private static final int MAX_DIFF_RECTS = 16;
    /// Maximum recursive descent depth across nested {@code DRAW_DISPLAY_LIST} fragments during diffing.
    private static final int MAX_DIFF_DEPTH = 8;

    /// Narrows damage when only external commands changed. Null requests conservative comparison.
    public @Nullable Rect externalDamage(DisplayList next) {
        if (refs.length != next.refs.length || !Arrays.equals(ops, next.ops)
                || !Arrays.equals(floats, next.floats)) return null;
        Rect area = Rect.EMPTY;
        for (int i = 0; i < refs.length; i++) {
            if (Objects.equals(refs[i], next.refs[i])) continue;
            if (!(refs[i] instanceof Tape.External a && next.refs[i] instanceof Tape.External b)) return null;
            area = area.union(a.area()).union(b.area());
        }
        return area;
    }

    /// Computes a conservative set of changed fragment-local rectangles between {@code this} and {@code next}.
    /// Returns {@code true} if all differences were soundly emitted into {@code damageEmitter}, or {@code false}
    /// when the caller must fall back to the full union of both fragment bounds.
    public boolean diffDamage(DisplayList next, Consumer<Rect> damageEmitter) {
        Objects.requireNonNull(next, "next");
        Objects.requireNonNull(damageEmitter, "damageEmitter");
        if (this == next) return true;
        var collected = new ArrayList<Rect>(8);
        if (!diffInto(next, collected, Affine.IDENTITY, null, 0)) {
            return false;
        }
        for (int i = 0; i < collected.size(); i++) {
            damageEmitter.accept(collected.get(i));
        }
        return true;
    }

    /// Recursive implementation carrying enclosing transform, optional clip, depth, and deduplicated rect list.
    private boolean diffInto(DisplayList next, ArrayList<Rect> collected, Affine outerTransform,
                             @Nullable Rect outerClip, int depth) {
        if (this == next) return true;
        if (unboundedWrites || next.unboundedWrites || hasUnboundedLens() || next.hasUnboundedLens()) {
            return false;
        }
        if (depth > MAX_DIFF_DEPTH) {
            return emitMapped(bounds, outerTransform, outerClip, collected)
                    && emitMapped(next.bounds, outerTransform, outerClip, collected);
        }
        if (Arrays.equals(ops, next.ops)) {
            return diffMatchingOps(next, collected, outerTransform, outerClip, depth);
        }
        if (isPureChildList(ops) && isPureChildList(next.ops)) {
            return diffChildLists(next, collected, outerTransform, outerClip);
        }
        return false;
    }

    /// Fast predicate for flat composition lists containing only {@code DRAW_DISPLAY_LIST} opcodes.
    private static boolean isPureChildList(int[] stream) {
        for (int op : stream) {
            if ((op & ~FLAG) != DRAW_DISPLAY_LIST) return false;
        }
        return true;
    }

    /// Matches common prefix and suffix by reference identity for pure child-list compositions.
    private boolean diffChildLists(DisplayList next, ArrayList<Rect> collected, Affine transform,
                                   @Nullable Rect clip) {
        int oldLen = refs.length;
        int newLen = next.refs.length;
        int prefix = 0;
        int minLen = Math.min(oldLen, newLen);
        while (prefix < minLen && refs[prefix] == next.refs[prefix]) prefix++;
        int suffix = 0;
        while (suffix < minLen - prefix
                && refs[oldLen - 1 - suffix] == next.refs[newLen - 1 - suffix]) {
            suffix++;
        }
        for (int i = prefix; i < oldLen - suffix; i++) {
            if (!emitMapped(((DisplayList) refs[i]).bounds(), transform, clip, collected)) return false;
        }
        for (int i = prefix; i < newLen - suffix; i++) {
            if (!emitMapped(((DisplayList) next.refs[i]).bounds(), transform, clip, collected)) return false;
        }
        return true;
    }

    /// Walks two lists sharing identical opcodes, skipping unchanged commands and recursing into nested lists.
    private boolean diffMatchingOps(DisplayList next, ArrayList<Rect> collected, Affine outerTransform,
                                    @Nullable Rect outerClip, int depth) {
        Affine transform = outerTransform;
        @Nullable Rect clip = outerClip;
        @Nullable ArrayDeque<Affine> transformStack = null;
        @Nullable ArrayDeque<@Nullable Rect> clipStack = null;
        int f = 0;
        int r = 0;
        for (int op : ops) {
            int code = op & ~FLAG;
            int fStart = f;
            int rStart = r;
            switch (code) {
                case PUSH_TRANSFORM -> {
                    if (!floatsEqual(floats, next.floats, f, 6)) return false;
                    if (transformStack == null) transformStack = new ArrayDeque<>();
                    transformStack.push(transform);
                    transform = transform.multiply(new Affine(
                            floats[f], floats[f + 1], floats[f + 2],
                            floats[f + 3], floats[f + 4], floats[f + 5]));
                    f += 6;
                }
                case POP_TRANSFORM -> {
                    if (transformStack == null || transformStack.isEmpty()) return false;
                    transform = transformStack.pop();
                }
                case PUSH_RECT_CLIP -> {
                    if (!floatsEqual(floats, next.floats, f, 4)) return false;
                    if (clipStack == null) clipStack = new ArrayDeque<>();
                    clipStack.push(clip == null ? NO_CLIP_SENTINEL : clip);
                    var mapped = mapBounds(new Rect(floats[f], floats[f + 1], floats[f + 2], floats[f + 3]), transform, clip);
                    clip = mapped;
                    f += 4;
                }
                case PUSH_ROUNDED_RECT_CLIP -> {
                    if (!floatsEqual(floats, next.floats, f, 8)) return false;
                    if (clipStack == null) clipStack = new ArrayDeque<>();
                    clipStack.push(clip == null ? NO_CLIP_SENTINEL : clip);
                    var mapped = mapBounds(new Rect(floats[f], floats[f + 1], floats[f + 2], floats[f + 3]), transform, clip);
                    clip = mapped;
                    f += 8;
                }
                case PUSH_PATH_CLIP -> {
                    if (!refsEqual(refs, next.refs, r, 2)) return false;
                    if (clipStack == null) clipStack = new ArrayDeque<>();
                    clipStack.push(clip == null ? NO_CLIP_SENTINEL : clip);
                    var path = (Path) refs[r];
                    clip = mapBounds(path.controlBounds(), transform, clip);
                    r += 2;
                }
                case POP_CLIP -> {
                    if (clipStack == null || clipStack.isEmpty()) return false;
                    var popped = clipStack.pop();
                    clip = popped == NO_CLIP_SENTINEL ? null : popped;
                }
                case PUSH_LAYER, POP_LAYER -> {
                    return false;
                }
                case FILL_RECT -> {
                    f += 4; r += 1;
                    if (!sliceEqual(floats, next.floats, fStart, 4, refs, next.refs, rStart, 1)) {
                        if (!emitMapped(rectAt(floats, fStart), transform, clip, collected)
                                || !emitMapped(rectAt(next.floats, fStart), transform, clip, collected)) {
                            return false;
                        }
                    }
                }
                case FILL_ROUNDED_RECT -> {
                    f += 8; r += 1;
                    if (!sliceEqual(floats, next.floats, fStart, 8, refs, next.refs, rStart, 1)) {
                        if (!emitMapped(rectAt(floats, fStart), transform, clip, collected)
                                || !emitMapped(rectAt(next.floats, fStart), transform, clip, collected)) {
                            return false;
                        }
                    }
                }
                case STROKE_ROUNDED_RECT -> {
                    f += 9; r += 1;
                    if (!sliceEqual(floats, next.floats, fStart, 9, refs, next.refs, rStart, 1)) {
                        float padA = floats[fStart + 8] * 0.5f;
                        float padB = next.floats[fStart + 8] * 0.5f;
                        if (!emitMapped(rectAt(floats, fStart).outset(padA, padA), transform, clip, collected)
                                || !emitMapped(rectAt(next.floats, fStart).outset(padB, padB), transform, clip, collected)) {
                            return false;
                        }
                    }
                }
                case DRAW_SHADOW -> {
                    f += 12; r += 1;
                    if (!sliceEqual(floats, next.floats, fStart, 12, refs, next.refs, rStart, 1)) {
                        boolean inset = (op & FLAG) != 0;
                        var shA = new Shadow(floats[fStart + 8], floats[fStart + 9],
                                floats[fStart + 10], floats[fStart + 11], (Color) refs[rStart], inset);
                        var shB = new Shadow(next.floats[fStart + 8], next.floats[fStart + 9],
                                next.floats[fStart + 10], next.floats[fStart + 11], (Color) next.refs[rStart], inset);
                        if (!emitMapped(shA.expandBounds(rectAt(floats, fStart)), transform, clip, collected)
                                || !emitMapped(shB.expandBounds(rectAt(next.floats, fStart)), transform, clip, collected)) {
                            return false;
                        }
                    }
                }
                case FILL_PATH -> {
                    r += 3;
                    if (!refsEqual(refs, next.refs, rStart, 3)) {
                        if (!emitMapped(((Path) refs[rStart]).controlBounds(), transform, clip, collected)
                                || !emitMapped(((Path) next.refs[rStart]).controlBounds(), transform, clip, collected)) {
                            return false;
                        }
                    }
                }
                case STROKE_PATH -> {
                    r += 3;
                    if (!refsEqual(refs, next.refs, rStart, 3)) {
                        var pA = (Path) refs[rStart];
                        var sA = (Stroke) refs[rStart + 1];
                        var pB = (Path) next.refs[rStart];
                        var sB = (Stroke) next.refs[rStart + 1];
                        var bA = pA.isEmpty() ? Rect.EMPTY : pA.controlBounds().outset(sA.conservativeOutset(), sA.conservativeOutset());
                        var bB = pB.isEmpty() ? Rect.EMPTY : pB.controlBounds().outset(sB.conservativeOutset(), sB.conservativeOutset());
                        if (!emitMapped(bA, transform, clip, collected)
                                || !emitMapped(bB, transform, clip, collected)) {
                            return false;
                        }
                    }
                }
                case DRAW_IMAGE -> {
                    f += 9; r += 2;
                    if (!sliceEqual(floats, next.floats, fStart, 9, refs, next.refs, rStart, 2)) {
                        if (!emitMapped(rectAt(floats, fStart), transform, clip, collected)
                                || !emitMapped(rectAt(next.floats, fStart), transform, clip, collected)) {
                            return false;
                        }
                    }
                }
                case DRAW_GLYPH_RUN -> {
                    f += 2; r += 2;
                    if (!sliceEqual(floats, next.floats, fStart, 2, refs, next.refs, rStart, 2)) {
                        var gA = ((GlyphRun) refs[rStart]).bounds();
                        var gB = ((GlyphRun) next.refs[rStart]).bounds();
                        var rA = new Rect(gA.x() + floats[fStart], gA.y() + floats[fStart + 1], gA.width(), gA.height());
                        var rB = new Rect(gB.x() + next.floats[fStart], gB.y() + next.floats[fStart + 1], gB.width(), gB.height());
                        if (!emitMapped(rA, transform, clip, collected)
                                || !emitMapped(rB, transform, clip, collected)) {
                            return false;
                        }
                    }
                }
                case DRAW_DISPLAY_LIST -> {
                    r += 1;
                    var childA = (DisplayList) refs[rStart];
                    var childB = (DisplayList) next.refs[rStart];
                    if (childA != childB && !childA.equals(childB)) {
                        if (!childA.diffInto(childB, collected, transform, clip, depth + 1)) {
                            if (!emitMapped(childA.bounds(), transform, clip, collected)
                                    || !emitMapped(childB.bounds(), transform, clip, collected)) {
                                return false;
                            }
                        }
                    }
                }
                case MESH -> {
                    r += 1;
                    if (!Objects.equals(refs[rStart], next.refs[rStart])) {
                        if (!emitMapped(((TriangleMesh) refs[rStart]).bounds(), transform, clip, collected)
                                || !emitMapped(((TriangleMesh) next.refs[rStart]).bounds(), transform, clip, collected)) {
                            return false;
                        }
                    }
                }
                case GLASS -> {
                    r += 2;
                    if (!refsEqual(refs, next.refs, rStart, 2)) return false;
                }
                case EXTERNAL -> {
                    r += 1;
                    if (!Objects.equals(refs[rStart], next.refs[rStart])) {
                        var extA = (Tape.External) refs[rStart];
                        var extB = (Tape.External) next.refs[rStart];
                        // External areas are already recorded in fragment coordinates.
                        if (!emitMapped(extA.area(), outerTransform, outerClip, collected)
                                || !emitMapped(extB.area(), outerTransform, outerClip, collected)) {
                            return false;
                        }
                    }
                }
                default -> {
                    return false;
                }
            }
        }
        return true;
    }

    /// Sentinel marking an absent clip entry inside {@link ArrayDeque} (which forbids null elements).
    private static final Rect NO_CLIP_SENTINEL = new Rect(0f, 0f, 0f, 0f);

    private static Rect rectAt(float[] data, int offset) {
        return new Rect(data[offset], data[offset + 1], data[offset + 2], data[offset + 3]);
    }

    private static Rect mapBounds(Rect local, Affine transform, @Nullable Rect clip) {
        if (local.isEmpty()) return Rect.EMPTY;
        Rect mapped = transform.isIdentity() ? local : transform.transformBounds(local);
        return clip == null ? mapped : mapped.intersect(clip);
    }

    /// Appends a mapped rectangle unless already covered by an earlier rect, dropping dominated ones.
    /// Returns {@code false} when more than {@link #MAX_DIFF_RECTS} distinct rects accumulate.
    private static boolean emitMapped(Rect local, Affine transform, @Nullable Rect clip,
                                      ArrayList<Rect> collected) {
        Rect mapped = mapBounds(local, transform, clip);
        if (mapped.isEmpty()) return true;
        for (int i = 0; i < collected.size();) {
            Rect existing = collected.get(i);
            if (existing.x() <= mapped.x() && existing.y() <= mapped.y()
                    && existing.maxX() >= mapped.maxX() && existing.maxY() >= mapped.maxY()) {
                return true;
            }
            if (mapped.x() <= existing.x() && mapped.y() <= existing.y()
                    && mapped.maxX() >= existing.maxX() && mapped.maxY() >= existing.maxY()) {
                collected.remove(i);
                continue;
            }
            i++;
        }
        if (collected.size() >= MAX_DIFF_RECTS) return false;
        collected.add(mapped);
        return true;
    }

    private static boolean floatsEqual(float[] a, float[] b, int start, int count) {
        for (int i = 0; i < count; i++) {
            if (Float.floatToRawIntBits(a[start + i]) != Float.floatToRawIntBits(b[start + i])) {
                return false;
            }
        }
        return true;
    }

    private static boolean refsEqual(Object[] a, Object[] b, int start, int count) {
        for (int i = 0; i < count; i++) {
            if (!Objects.equals(a[start + i], b[start + i])) return false;
        }
        return true;
    }

    private static boolean sliceEqual(float[] fa, float[] fb, int fStart, int fCount,
                                      Object[] ra, Object[] rb, int rStart, int rCount) {
        return floatsEqual(fa, fb, fStart, fCount) && refsEqual(ra, rb, rStart, rCount);
    }
}
