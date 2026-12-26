package cloud.oruto.render.cpu.internal.tile;

import cloud.oruto.render.cpu.ImageView;
import cloud.oruto.render.cpu.internal.sdf.BrushEvaluator;
import cloud.oruto.render.cpu.internal.sdf.GradientCache;
import cloud.oruto.scene.BlendMode;
import cloud.oruto.scene.ImageSampling;
import cloud.oruto.scene.SolidBrush;
import cloud.oruto.scene.strips.SceneTraversal;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Columnar draw operands with stable storage across frames.
@NotNullByDefault
abstract class CommandTable extends SceneTraversal {
    /// Operation tags. Clip commands include their geometry.
    static final int BOX = 1, VECTOR = 2, SHADOW = 3, IMAGE = 4, MESH = 5, GLASS = 6, GLYPHS = 7,
            CLIP = 8, UNCLIP = 9, LAYER = 10, END = 11;
    /// Live commands.
    int count;
    /// High bits hold LCD text, rounded corners, an inset shadow or bounded layer, and cached strips.
    static final int LCD = 16, ROUNDED = 32, INSET = 64, RETAINED = 128;
    /// Low four bits identify the operation. Allocating a slot always clears all flags.
    private byte[] header = new byte[64];
    /// Minimum device column.
    int[] left = new int[64];
    /// Minimum device row.
    int[] top = new int[64];
    /// Exclusive maximum column.
    int[] right = new int[64];
    /// Exclusive maximum row.
    int[] bottom = new int[64];
    /// First coverage descriptor or glyph instance, or -1 for analytic boxes.
    int[] first = new int[64];
    /// End of coverage descriptors or index of the matching layer end.
    int[] last = new int[64];
    /// Physical radius for one backdrop box pass or total lens reach.
    int[] radius = new int[64];
    /// Inverse transform first horizontal coefficient.
    double[] a = new double[64];
    /// Inverse horizontal shear.
    double[] b = new double[64];
    /// Inverse horizontal translation.
    double[] c = new double[64];
    /// Inverse vertical shear.
    double[] d = new double[64];
    /// Inverse vertical scale.
    double[] e = new double[64];
    /// Inverse vertical translation.
    double[] f = new double[64];
    /// Local left edge.
    float[] x = new float[64];
    /// Local top edge.
    float[] y = new float[64];
    /// Local width.
    float[] w = new float[64];
    /// Local height.
    float[] h = new float[64];
    /// Top-left radius.
    float[] tl = new float[64];
    /// Top-right radius.
    float[] tr = new float[64];
    /// Bottom-right radius.
    float[] br = new float[64];
    /// Bottom-left radius.
    float[] bl = new float[64];
    /// Border operands.
    float[] border = new float[64];
    /// Shadow offsets or optical bend and dispersion, followed by blur and spread.
    float[] effects = new float[8 * 4];
    /// End of the frame's active effect operands.
    int effectSize;
    /// Opacity operands.
    float[] opacity = new float[64];
    /// Local distance to physical distance.
    float[] scale = new float[64];
    /// Device ppem, zero for non-glyph commands.
    float[] glyphSize = new float[64];
    /// Index into the operation-specific data, or -1 for an untextured mesh.
    int[] payload = new int[64];
    /// Layer compositing operators.
    @Nullable BlendMode[] mode = new BlendMode[64];
    /// Number of borrowed images and mesh textures in this frame.
    int imageCount;
    /// Resolved views, densely stored for alias checks and release.
    @Nullable ImageView[] image = new ImageView[8];
    /// Filter per borrowed view.
    @Nullable ImageSampling[] sampling = new ImageSampling[8];
    /// Source rectangle per borrowed view, in x, y, width, height order.
    float[] crop = new float[8 * 4];
    /// Paint references for commands sharing a frame.
    @Nullable BrushEvaluator[] paint = new BrushEvaluator[64];
    /// A short list covers consecutive text and common interleaved card paints.
    private final @Nullable Object[] recent = new Object[4];
    /// Corresponding indices into the active evaluator pool.
    private final int[] slots = new int[4];
    /// Number of paint slots in use until the end of this frame.
    private int paintCount;
    /// Reusable slots independent of command indices and aliases from earlier frames.
    private @Nullable BrushEvaluator[] evaluators = new BrushEvaluator[16];
    /// Linear ramps shared between all commands in a frame.
    final GradientCache gradients = new GradientCache();

    /// Returns the operation without its flags.
    final int kind(int i) {
        return header[i] & 15;
    }

    /// Records a property of the current operation.
    final void mark(int i, int flag) {
        header[i] |= (byte) flag;
    }

    /// Tests an operation property.
    final boolean has(int i, int flag) {
        return (header[i] & flag) != 0;
    }

    /// Allocates a slot, growing all columns together.
    int add(int tag) {
        if (count == header.length) {
            int capacity = count * 2;
            header = Arrays.copyOf(header, capacity);
            left = Arrays.copyOf(left, capacity);
            top = Arrays.copyOf(top, capacity);
            right = Arrays.copyOf(right, capacity);
            bottom = Arrays.copyOf(bottom, capacity);
            first = Arrays.copyOf(first, capacity);
            last = Arrays.copyOf(last, capacity);
            radius = Arrays.copyOf(radius, capacity);
            a = Arrays.copyOf(a, capacity);
            b = Arrays.copyOf(b, capacity);
            c = Arrays.copyOf(c, capacity);
            d = Arrays.copyOf(d, capacity);
            e = Arrays.copyOf(e, capacity);
            f = Arrays.copyOf(f, capacity);
            x = Arrays.copyOf(x, capacity);
            y = Arrays.copyOf(y, capacity);
            w = Arrays.copyOf(w, capacity);
            h = Arrays.copyOf(h, capacity);
            tl = Arrays.copyOf(tl, capacity);
            tr = Arrays.copyOf(tr, capacity);
            br = Arrays.copyOf(br, capacity);
            bl = Arrays.copyOf(bl, capacity);
            border = Arrays.copyOf(border, capacity);
            opacity = Arrays.copyOf(opacity, capacity);
            scale = Arrays.copyOf(scale, capacity);
            glyphSize = Arrays.copyOf(glyphSize, capacity);
            payload = Arrays.copyOf(payload, capacity);
            mode = Arrays.copyOf(mode, capacity);
            paint = Arrays.copyOf(paint, capacity);
        }
        header[count] = (byte) tag;
        first[count] = -1;
        border[count] = 0;
        return count++;
    }

    /// Appends a shadow or lens to the frame's effect data.
    final void effect(int i, float x, float y, float blur, float spread) {
        if (effectSize == effects.length) effects = Arrays.copyOf(effects, effectSize * 2);
        payload[i] = effectSize;
        effects[effectSize++] = x;
        effects[effectSize++] = y;
        effects[effectSize++] = blur;
        effects[effectSize++] = spread;
    }

    /// Associates one resolved image and its sampling window with a draw.
    final void texture(int i, ImageView view, ImageSampling filter, float x, float y, float w, float h) {
        if (imageCount == image.length) {
            int capacity = imageCount * 2;
            image = Arrays.copyOf(image, capacity);
            sampling = Arrays.copyOf(sampling, capacity);
            crop = Arrays.copyOf(crop, capacity * 4);
        }
        int slot = payload[i] = imageCount++;
        image[slot] = view;
        sampling[slot] = filter;
        int k = slot * 4;
        crop[k] = x;
        crop[k + 1] = y;
        crop[k + 2] = w;
        crop[k + 3] = h;
    }

    /// Reuses recently prepared paints without reassigning any active evaluator.
    void color(int i, Object value) {
        if (value instanceof SolidBrush brush) value = brush.color();
        for (int j = 0; j < recent.length; j++) {
            if (value == recent[j]) {
                paint[i] = evaluators[slots[j]];
                return;
            }
        }
        int slot = paintCount++;
        if (slot == evaluators.length) evaluators = Arrays.copyOf(evaluators, 2 * slot);
        @Nullable var evaluator = evaluators[slot];
        if (evaluator == null) evaluators[slot] = evaluator = new BrushEvaluator();
        evaluator.prepare(value, gradients);
        paint[i] = evaluator;
        int j = slot % recent.length;
        recent[j] = value;
        slots[j] = slot;
    }

    /// Makes all paint slots available for the next frame.
    final void releasePaints() {
        paintCount = 0;
        Arrays.fill(recent, null);
    }
}
