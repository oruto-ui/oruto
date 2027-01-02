package org.glavo.oruto.scene;

import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.ImageResourceId;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Recording storage shared by the lexical canvases of a single fragment.
@NotNullByDefault
final class Tape {
    /// Encodes the optional boolean operand without boxing.
    static final int FLAG = 1 << 8;
    /// Concatenates a local transform.
    static final int PUSH_TRANSFORM = 0;
    /// Restores the enclosing transform.
    static final int POP_TRANSFORM = 1;
    /// Intersects the current clip with a rectangle.
    static final int PUSH_RECT_CLIP = 2;
    /// Intersects with normalized rounded corners.
    static final int PUSH_ROUNDED_RECT_CLIP = 3;
    /// Intersects with a filled path.
    static final int PUSH_PATH_CLIP = 4;
    /// Restores the enclosing clip.
    static final int POP_CLIP = 5;
    /// Begins isolated composition. Missing bounds have zero coordinates.
    static final int PUSH_LAYER = 6;
    /// Composites the current layer.
    static final int POP_LAYER = 7;
    /// Fills a rectangle.
    static final int FILL_RECT = 8;
    /// Fills a normalized rounded rectangle.
    static final int FILL_ROUNDED_RECT = 9;
    /// Strokes a rounded border centered on the outline.
    static final int STROKE_ROUNDED_RECT = 10;
    /// Draws a box shadow.
    static final int DRAW_SHADOW = 11;
    /// Fills path interiors.
    static final int FILL_PATH = 12;
    /// Strokes the path.
    static final int STROKE_PATH = 13;
    /// Draws an image. Missing source coordinates are zero.
    static final int DRAW_IMAGE = 14;
    /// Draws positioned glyphs at a local origin.
    static final int DRAW_GLYPH_RUN = 15;
    /// References an immutable child fragment.
    static final int DRAW_DISPLAY_LIST = 16;
    /// Indexed triangles.
    static final int MESH = 17;
    /// Backdrop lens.
    static final int GLASS = 18;

    /// Mutable command stream.
    int[] ops = new int[16];
    /// Mutable scalar stream.
    float[] floats = new float[64];
    /// Mutable reference stream.
    Object[] refs = new Object[16];
    /// Used lengths of the respective streams.
    int commands, scalars, references;
    /// Current mapping shared by all enclosing handles.
    Affine transform = Affine.IDENTITY;
    /// Active clip in fragment coordinates.
    @Nullable Rect clip;
    /// Union of visible drawing extents.
    Rect bounds = Rect.EMPTY;
    /// Whether any command can affect the entire enclosing clip.
    boolean unboundedWrites;
    /// Whether this fragment (or any nested fragment) contains an external surface draw.
    boolean hasExternalSurfaces;
    /// Local source area read by backdrop lenses.
    Rect lensArea = Rect.EMPTY;
    /// Maximum local blur radius of an unclipped backdrop blur layer, or zero if none.
    float unboundedLensRadius;
    /// Cumulative number of indexed triangles recorded in this fragment and nested fragments.
    int meshTriangleCount;
    /// Transitive image handles.
    final Set<ImageResourceId> images = new HashSet<>();
    /// Transitive font faces.
    final Set<FontResourceId> fonts = new HashSet<>();
    /// Bitmask of {@link SceneColorFlags} detected across recorded paints.
    int colorFlags;
    /// Maximum conservative luminance multiplier relative to diffuse white (`>= 1.0`).
    float peakLuminance = 1.0f;

    /// Merges color gamut and HDR headroom indicators without allocating.
    void includeColor(org.glavo.oruto.base.color.Color color) {
        int flags = SceneColorFlags.flagsOf(color);
        if (flags == 0) return;
        colorFlags |= flags;
        if ((flags & SceneColorFlags.HDR) != 0) {
            float peak = SceneColorFlags.peakLuminanceOf(color);
            if (peak > peakLuminance) peakLuminance = peak;
        }
    }

    /// Merges brush gamut and HDR headroom indicators without allocating.
    void includeBrush(Brush brush) {
        int flags = SceneColorFlags.flagsOf(brush);
        if (flags == 0) return;
        colorFlags |= flags;
        if ((flags & SceneColorFlags.HDR) != 0) {
            float peak = SceneColorFlags.peakLuminanceOf(brush);
            if (peak > peakLuminance) peakLuminance = peak;
        }
    }

    /// Appends a command and its consecutive numeric operands.
    void emit(int op, float... values) {
        if (commands == ops.length) {
            ops = Arrays.copyOf(ops, commands * 2);
        }
        if (scalars + values.length > floats.length) {
            floats = Arrays.copyOf(floats, floats.length * 2);
        }
        ops[commands++] = op;
        System.arraycopy(values, 0, floats, scalars, values.length);
        scalars += values.length;
    }

    /// Appends an immutable operand.
    void ref(Object value) {
        if (references == refs.length) {
            refs = Arrays.copyOf(refs, references * 2);
        }
        refs[references++] = value;
    }

    /// External content version and fragment-local damage.
    static final int EXTERNAL = 19;
    /// Immutable external draw operand.
    @NotNullByDefault
    record External(ExternalSurfaceId id, long revision, Rect destination, ImageSampling sampling,
                    float opacity, Rect area) {}
}
