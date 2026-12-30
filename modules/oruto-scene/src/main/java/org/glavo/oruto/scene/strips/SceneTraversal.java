package org.glavo.oruto.scene.strips;

import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.GlyphOrientation;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.geometry.PathFlattener;
import org.glavo.oruto.scene.tree.*;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Synchronous scene playback shared by both renderers. Translation stays double until projection.
@NotNullByDefault
public abstract class SceneTraversal implements DisplayListSink {
    /// Borrowed for one synchronous traversal.
    protected @Nullable EvaluatedPose pose;

    /// Installs or releases the current composition sample.
    protected final void setPose(@Nullable EvaluatedPose pose) {
        this.pose = pose;
    }

    /// Resolves layer alpha for this traversal.
    protected final float effectiveOpacity(LayerNode node) {
        return node.effectiveOpacity(pose);
    }

    /// Creates a traversal with reusable matrix storage.
    protected SceneTraversal() {}

    /// Current transform stack, six doubles per level.
    protected double[] matrix = new double[96];
    /// Stack pointer.
    protected int m;
    /// Resets the root transform after any previous playback, including an aborted one.
    protected final void resetTransform(float scale) {
        m = 0;
        matrix[0] = matrix[4] = scale;
        matrix[1] = matrix[2] = matrix[3] = matrix[5] = 0;
    }

    /// Pushes in double precision, including large scrolling and glyph offsets.
    protected final void push(double u, double v, double tx, double p, double q, double ty) {
        if (m + 12 > matrix.length) matrix = Arrays.copyOf(matrix, matrix.length * 2);
        for (int i = m; i <= m + 3; i += 3) {
            matrix[i+6] = matrix[i]*u + matrix[i+1]*p;
            matrix[i+7] = matrix[i]*v + matrix[i+1]*q;
            matrix[i+8] = matrix[i]*tx + matrix[i+1]*ty + matrix[i+2];
        }
        m += 6;
    }

    /// Allows a backend to reject bounded subtrees using the current transform.
    protected boolean visible(Rect bounds) {
        return visible(bounds.x(), bounds.y(), bounds.width(), bounds.height());
    }

    /// Tests sampled bounds without constructing a rectangle.
    protected boolean visible(float x, float y, float width, float height) {
        return true;
    }

    /// Uses the same conservative visibility test for scene leaves and nested recordings.
    @Override
    public boolean shouldReplay(DisplayList child) {
        return child.hasUnboundedWrites() || visible(child.bounds());
    }

    /// Traverses paint order without iterators.
    public final void visit(SceneNode node) {
        switch (node) {
            case GroupNode group -> {
                var children = group.children();
                for (int i = 0; i < children.size(); i++) visit(children.get(i));
            }
            case TransformNode n -> {
                int index = pose == null || n.compositionSlot() == 0 ? -1 : pose.indexOf(n.compositionSlot());
                if (index >= 0 && pose.isTransform(index)) {
                    pushTransform(pose.m00(index), pose.m01(index), pose.m02(index),
                            pose.m10(index), pose.m11(index), pose.m12(index));
                } else {
                    var t = n.transform();
                    pushTransform(t.m00(), t.m01(), t.m02(), t.m10(), t.m11(), t.m12());
                }
                visit(n.child());
                popTransform();
            }
            case ClipNode n -> {
                int i = pose == null || n.compositionSlot() == 0 ? -1 : pose.indexOf(n.compositionSlot());
                if (i >= 0 && pose.isClip(i)) {
                    float x = pose.clipX(i), y = pose.clipY(i), w = pose.clipWidth(i), h = pose.clipHeight(i);
                    if (w == 0 || h == 0 || !visible(x, y, w, h)) return;
                    float r = Math.min(pose.clipRadius(i), Math.min(w, h) * .5f);
                    if (r <= 0) pushRectClip(x, y, w, h);
                    else pushRoundedRectClip(x, y, w, h, r, r, r, r);
                } else if (!visible(n.clip().bounds())) {
                    return;
                } else switch (n.clip()) {
                    case RectClip rect -> clip(rect.rect());
                    case RoundedRectClip round -> {
                        var box = round.roundedRect();
                        var rect = box.bounds();
                        var r = box.radii();
                        double maxX = Math.max((double) r.topLeft()+r.topRight(), (double) r.bottomLeft()+r.bottomRight());
                        double maxY = Math.max((double) r.topLeft()+r.bottomLeft(), (double) r.topRight()+r.bottomRight());
                        double ratio = r.isZero() ? 1 : Math.min(1, Math.min(rect.width()/maxX, rect.height()/maxY));
                        pushRoundedRectClip(rect.x(), rect.y(), rect.width(), rect.height(),
                                (float)(r.topLeft()*ratio), (float)(r.topRight()*ratio),
                                (float)(r.bottomRight()*ratio), (float)(r.bottomLeft()*ratio));
                    }
                    case PathClip path -> pushPathClip(path.path(), path.fillRule());
                }
                visit(n.child());
                popClip();
            }
            case LayerNode n -> {
                if (tryReplayCachedLayer(n)) break;
                beginLayer(n);
                visit(n.child());
                popLayer();
            }
            case ScrollNode n -> {
                var rect = n.viewport();
                if (!visible(rect)) return;
                clip(rect);
                push(1, 0, rect.x() - n.scrollX(), 0, 1, rect.y() - n.scrollY());
                visit(n.child());
                popTransform();
                popClip();
            }
            case DisplayListNode n -> {
                push(1, 0, n.offset().x(), 0, 1, n.offset().y());
                var list = n.displayList();
                if (shouldReplay(list)) list.replayFlattened(this);
                popTransform();
            }
        }
    }

    /// Attempts to emit a pre-rasterized representation of {@code node}, returning true to skip visiting its child.
    protected boolean tryReplayCachedLayer(LayerNode node) {
        return false;
    }

    /// Allows backends to tighten unbounded attachments using retained child geometry.
    protected void beginLayer(LayerNode node) {
        var spec = node.spec();
        var rect = Objects.requireNonNullElse(spec.bounds(), Rect.EMPTY);
        pushLayer(effectiveOpacity(node), spec.blendMode(), spec.bounds() != null, rect.x(), rect.y(),
                rect.width(), rect.height(), spec.backdropBlurRadius());
    }

    /// Uses a local rectangular clip.
    private void clip(Rect box) {
        pushRectClip(box.x(), box.y(), box.width(), box.height());
    }

    /// Upper bound on the largest singular value.
    protected final double stretch() {
        return Math.sqrt(matrix[m]*matrix[m] + matrix[m+1]*matrix[m+1]
                + matrix[m+3]*matrix[m+3] + matrix[m+4]*matrix[m+4]);
    }

    /// Sends a rounded contour directly to the curve flattener.
    protected static void contour(PathFlattener flat, float x, float y, float w, float h,
                                  float tl, float tr, float br, float bl, float pad) {
        float l = x-pad, t = y-pad, r = x+w+pad, bottomEdge = y+h+pad;
        if (r <= l || bottomEdge <= t) return;
        float k = 0.55228475f;
        float u = Math.max(0, tl+pad), v = Math.max(0, tr+pad);
        float s = Math.max(0, br+pad), z = Math.max(0, bl+pad);
        if (pad < 0 && u+v+s+z > 0) {
            float factor = Math.min(1, Math.min((r-l)/Math.max(u+v, s+z), (bottomEdge-t)/Math.max(u+z, v+s)));
            u *= factor;
            v *= factor;
            s *= factor;
            z *= factor;
        }
        flat.moveTo(l+u, t);
        if (pad < 0) {
            // Opposite winding lets the interior subtract coverage within the same pixel.
            if (u > 0) flat.cubicTo(l+u-k*u, t, l, t+u-k*u, l, t+u);
            flat.lineTo(l, bottomEdge-z);
            if (z > 0) flat.cubicTo(l, bottomEdge-z+k*z, l+z-k*z, bottomEdge, l+z, bottomEdge);
            flat.lineTo(r-s, bottomEdge);
            if (s > 0) flat.cubicTo(r-s+k*s, bottomEdge, r, bottomEdge-s+k*s, r, bottomEdge-s);
            flat.lineTo(r, t+v);
            if (v > 0) flat.cubicTo(r, t+v-k*v, r-v+k*v, t, r-v, t);
            flat.closePath();
            return;
        }
        flat.lineTo(r-v, t);
        if (v > 0) flat.cubicTo(r-v+k*v, t, r, t+v-k*v, r, t+v);
        flat.lineTo(r, bottomEdge-s);
        if (s > 0) flat.cubicTo(r, bottomEdge-s+k*s, r-s+k*s, bottomEdge, r-s, bottomEdge);
        flat.lineTo(l+z, bottomEdge);
        if (z > 0) flat.cubicTo(l+z-k*z, bottomEdge, l, bottomEdge-z+k*z, l, bottomEdge-z);
        flat.lineTo(l, t+u);
        if (u > 0) flat.cubicTo(l, t+u-k*u, l+u-k*u, t, l+u, t);
        flat.closePath();
    }

    /// Concatenates a local transform.
    @Override
    public void pushTransform(float m00, float m01, float m02, float m10, float m11, float m12) {
        push(m00, m01, m02, m10, m11, m12);
    }

    /// Restores the enclosing transform.
    @Override
    public void popTransform() {
        m -= 6;
    }

    /// Physical em size based on area scale, invariant under rotation.
    protected final float glyphSize(GlyphRun run) {
        return run.fontSize() * (float) Math.sqrt(Math.abs(matrix[m]*matrix[m+4] - matrix[m+1]*matrix[m+3]));
    }

    /// Nested artwork depth, reset even when a child fails.
    private int artworkDepth;

    /// Preserves run-local brush coordinates for monochrome outlines.
    protected final void pushGlyph(GlyphRun run, double px, double py) {
        if (run.orientation() == GlyphOrientation.HORIZONTAL_0) push(1, 0, px, 0, 1, py);
        else push(0, -1, px, 1, 0, py);
    }

    /// Replays local colored artwork before falling back to a single outline.
    protected final boolean paintGlyph(GlyphColorResolver resolver,
            GlyphRun run, int index, Brush brush, double px, double py) {
        if (resolver == GlyphColorResolver.EMPTY) return false;
        var color = brush instanceof SolidBrush solid ? solid.color() : Color.BLACK;
        @Nullable DisplayList list =
                resolver.resolve(run.fontId(), run.glyphId(index), run.fontSize(), color, run.variations());
        if (list == null) return false;
        if (artworkDepth >= 32) throw new IllegalStateException("Recursive glyph artwork");
        pushGlyph(run, px, py);
        artworkDepth++;
        try {
            list.replayFlattened(this);
            return true;
        } finally {
            artworkDepth--;
            popTransform();
        }
    }

    /// References an immutable child fragment.
    @Override
    public void drawDisplayList(DisplayList child) {
        child.replayFlattened(this);
    }
}
