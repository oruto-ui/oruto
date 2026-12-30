package org.glavo.oruto.scene;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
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
}
