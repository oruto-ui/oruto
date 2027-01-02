package org.glavo.oruto.scene;

import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.scene.Tape.*;

/// A single lexical scope sharing append-only storage with its parent.
@NotNullByDefault
final class RecordingCanvas implements Canvas {
    /// Destination streams.
    private final Tape tape;
    /// Whether this handle's callback is still executing.
    private boolean active;

    /// Shares the active tape with enclosing callbacks.
    RecordingCanvas(Tape tape) {
        this.tape = tape;
    }

    /// Invalidates the handle on every exit path.
    void record(Consumer<Canvas> body) {
        active = true;
        try {
            body.accept(this);
        } finally {
            active = false;
        }
    }

    /// Rejects expired handles.
    private void check() {
        if (!active) {
            throw new IllegalStateException("Canvas outside its recording scope");
        }
    }

    /// Pairs every recorded push with its pop, including exceptional exits.
    private void nested(Affine next, @Nullable Rect limit, int pop, Consumer<Canvas> body) {
        var previous = tape.transform;
        @Nullable Rect previousClip = tape.clip;
        tape.transform = next;
        tape.clip = limit;
        try {
            new RecordingCanvas(tape).record(body);
        } finally {
            tape.transform = previous;
            tape.clip = previousClip;
            if (pop >= 0) {
                tape.emit(pop);
            }
        }
    }

    /// Transforms a local box and applies all enclosing clip bounds.
    private Rect visible(Rect rect) {
        if (rect.isEmpty()) {
            return Rect.EMPTY;
        }
        Rect mapped = tape.transform.isIdentity() ? rect : tape.transform.transformBounds(rect);
        return tape.clip == null ? mapped : mapped.intersect(tape.clip);
    }

    /// Accumulates clipped extents in fragment coordinates.
    private void include(Rect rect) {
        var area = visible(rect);
        if (!area.isEmpty()) {
            tape.bounds = tape.bounds.union(area);
        }
    }

    /// Concatenates a local transform after the current transform.
    @Override
    public void withTransform(Affine value, Consumer<Canvas> body) {
        check();
        if (value.isIdentity()) {
            nested(tape.transform, tape.clip, -1, body);
            return;
        }
        var next = tape.transform.multiply(value);
        tape.emit(PUSH_TRANSFORM, value.m00(), value.m01(), value.m02(), value.m10(), value.m11(), value.m12());
        nested(next, tape.clip, POP_TRANSFORM, body);
    }

    /// Clips to a local rectangle.
    @Override
    public void withClip(Rect rect, Consumer<Canvas> body) {
        check();
        Rect limit = visible(rect);
        tape.emit(PUSH_RECT_CLIP, rect.x(), rect.y(), rect.width(), rect.height());
        nested(tape.transform, limit, POP_CLIP, body);
    }

    /// Clips to normalized rounded corners.
    @Override
    public void withClip(RoundedRect rect, Consumer<Canvas> body) {
        check();
        Rect limit = visible(rect.bounds());
        rounded(PUSH_ROUNDED_RECT_CLIP, rect);
        nested(tape.transform, limit, POP_CLIP, body);
    }

    /// Clips to a path while retaining its control bounds for culling.
    @Override
    public void withClip(Path path, FillRule rule, Consumer<Canvas> body) {
        check();
        Objects.requireNonNull(rule);
        Rect limit = visible(path.controlBounds());
        tape.emit(PUSH_PATH_CLIP);
        tape.ref(path);
        tape.ref(rule);
        nested(tape.transform, limit, POP_CLIP, body);
    }

    /// Whether a blend mode modifies backdrop pixels even where source alpha is zero.
    private static boolean altersBackdropWhenTransparent(BlendMode mode) {
        return switch (mode) {
            case CLEAR, SRC, SRC_IN, DST_IN, SRC_OUT -> true;
            default -> false;
        };
    }

    /// Records a write covering the enclosing clip, which may only be known during replay.
    private void includeClip() {
        if (tape.clip == null) tape.unboundedWrites = true;
        else if (!tape.clip.isEmpty()) tape.bounds = tape.bounds.union(tape.clip);
    }

    /// Limits an unbounded blur to the current clip, retaining its sampling margin.
    private void includeBlur(float blur) {
        float hx = (Math.abs(tape.transform.m00()) + Math.abs(tape.transform.m01())) * blur;
        float hy = (Math.abs(tape.transform.m10()) + Math.abs(tape.transform.m11())) * blur;
        if (tape.clip == null) {
            tape.unboundedLensRadius = Math.max(tape.unboundedLensRadius, Math.max(hx, hy));
        } else if (!tape.clip.isEmpty()) {
            tape.lensArea = tape.lensArea.union(tape.clip.outset(hx, hy));
        }
    }

    /// Constrains child extents to explicit layer bounds.
    @Override
    public void withLayer(LayerSpec spec, Consumer<Canvas> body) {
        check();
        boolean bounded = spec.bounds() != null;
        Rect box = Objects.requireNonNullElse(spec.bounds(), Rect.EMPTY);
        @Nullable Rect limit = bounded ? visible(box) : tape.clip;
        if (spec.backdropBlurRadius() > 0 || altersBackdropWhenTransparent(spec.blendMode())) {
            if (bounded) include(box);
            else includeClip();
        }
        if (spec.backdropBlurRadius() > 0) {
            float blur = spec.backdropBlurRadius();
            if (bounded) {
                if (!box.isEmpty()) {
                    tape.lensArea = tape.lensArea.union(tape.transform.transformBounds(box.outset(blur, blur)));
                }
            } else {
                includeBlur(blur);
            }
        }
        tape.emit(PUSH_LAYER | (bounded ? FLAG : 0), spec.opacity(), box.x(), box.y(),
                box.width(), box.height(), spec.backdropBlurRadius());
        tape.ref(spec.blendMode());
        nested(tape.transform, limit, POP_LAYER, body);
    }

    /// Fills a local box.
    @Override
    public void fillRect(Rect rect, Brush brush) {
        check();
        Objects.requireNonNull(brush);
        include(rect);
        tape.includeBrush(brush);
        tape.emit(FILL_RECT, rect.x(), rect.y(), rect.width(), rect.height());
        tape.ref(brush);
    }

    /// Records a normalized rounded rectangle.
    private void rounded(int op, RoundedRect box) {
        var r = box.bounds();
        var c = box.normalizedRadii();
        tape.emit(op, r.x(), r.y(), r.width(), r.height(), c.topLeft(), c.topRight(), c.bottomRight(), c.bottomLeft());
    }

    /// Fills a rounded box.
    @Override
    public void fillRoundedRect(RoundedRect rect, Brush brush) {
        check();
        Objects.requireNonNull(brush);
        include(rect.bounds());
        tape.includeBrush(brush);
        rounded(FILL_ROUNDED_RECT, rect);
        tape.ref(brush);
    }

    /// Records a centered rounded border.
    @Override
    public void strokeRoundedRect(RoundedRect rect, float width, Brush brush) {
        check();
        Objects.requireNonNull(brush);
        if (!(width > 0) || !Float.isFinite(width)) {
            throw new IllegalArgumentException("Invalid border width");
        }
        var r = rect.bounds();
        var c = rect.normalizedRadii();
        include(r.outset(width / 2, width / 2));
        tape.includeBrush(brush);
        tape.emit(STROKE_ROUNDED_RECT, r.x(), r.y(), r.width(), r.height(), c.topLeft(), c.topRight(),
                c.bottomRight(), c.bottomLeft(), width);
        tape.ref(brush);
    }

    /// Draws indexed triangles in index order.
    @Override public void drawTriangleMesh(TriangleMesh mesh) {
        check();
        include(mesh.bounds());
        if (mesh.textureId() != null) tape.images.add(mesh.textureId());
        tape.meshTriangleCount = Math.addExact(tape.meshTriangleCount, mesh.triangleCount());
        tape.emit(MESH);
        tape.ref(mesh);
    }

    /// Refracts previously painted content inside a rounded box.
    @Override public void drawOpticalGlass(org.glavo.oruto.base.geometry.RoundedRect bounds, OpticalGlassSpec spec) {
        check();
        var footprint = bounds.bounds().outset(spec.halo(), spec.halo());
        include(footprint);
        tape.includeColor(spec.tint());
        tape.lensArea = tape.lensArea.union(tape.transform.transformBounds(footprint));
        tape.emit(GLASS);
        tape.ref(RoundedRect.of(bounds.bounds(), bounds.normalizedRadii()));
        tape.ref(spec);
    }

    /// Accounts for offset, spread and blur before transformation.
    @Override
    public void drawShadow(RoundedRect box, Shadow shadow) {
        check();
        var r = box.bounds();
        var c = box.normalizedRadii();
        include(shadow.expandBounds(r));
        tape.includeColor(shadow.color());
        tape.emit(DRAW_SHADOW | (shadow.inset() ? FLAG : 0), r.x(), r.y(), r.width(), r.height(),
                c.topLeft(), c.topRight(), c.bottomRight(), c.bottomLeft(),
                shadow.offsetX(), shadow.offsetY(), shadow.blurRadius(), shadow.spreadRadius());
        tape.ref(shadow.color());
    }

    /// Retains the path and its fill rule.
    @Override
    public void fillPath(Path path, FillRule rule, Brush brush) {
        check();
        Objects.requireNonNull(rule);
        Objects.requireNonNull(brush);
        include(path.controlBounds());
        tape.includeBrush(brush);
        tape.emit(FILL_PATH);
        tape.ref(path);
        tape.ref(rule);
        tape.ref(brush);
    }

    /// Expands even a zero-height or zero-width centerline before clipping.
    @Override
    public void strokePath(Path path, Stroke stroke, Brush brush) {
        check();
        Objects.requireNonNull(brush);
        float pad = stroke.conservativeOutset();
        if (!path.isEmpty()) {
            include(path.controlBounds().outset(pad, pad));
        }
        tape.includeBrush(brush);
        tape.emit(STROKE_PATH);
        tape.ref(path);
        tape.ref(stroke);
        tape.ref(brush);
    }

    /// References an image and records explicit or implicit source bounds.
    @Override
    public void drawImage(ImageResourceId imageId, Rect destination, @Nullable Rect sourceRect,
                          ImageSampling sampling, float opacity) {
        check();
        Objects.requireNonNull(imageId);
        Objects.requireNonNull(sampling);
        if (!(opacity >= 0 && opacity <= 1)) {
            throw new IllegalArgumentException("Invalid image opacity");
        }
        include(destination);
        var src = Objects.requireNonNullElse(sourceRect, Rect.EMPTY);
        tape.emit(DRAW_IMAGE | (sourceRect == null ? 0 : FLAG), destination.x(), destination.y(),
                destination.width(), destination.height(), src.x(), src.y(), src.width(), src.height(), opacity);
        tape.ref(imageId);
        tape.ref(sampling);
        tape.images.add(imageId);
    }

    /// Retains a positioned run and its face dependency.
    @Override
    public void drawGlyphRun(GlyphRun run, float x, float y, Brush brush) {
        check();
        Objects.requireNonNull(brush);
        var r = run.bounds();
        include(new Rect(r.x() + x, r.y() + y, r.width(), r.height()));
        tape.includeBrush(brush);
        tape.emit(DRAW_GLYPH_RUN, x, y);
        tape.ref(run);
        tape.ref(brush);
        tape.fonts.add(run.fontId());
    }

    /// Records one child reference and merges its resource sets.
    @Override
    public void drawDisplayList(DisplayList child) {
        check();
        if (!child.isEmpty()) {
            if (child.hasUnboundedWrites()) includeClip();
            include(child.bounds());
            if (!child.lensArea().isEmpty())
                tape.lensArea = tape.lensArea.union(tape.transform.transformBounds(child.lensArea()));
            if (child.hasUnboundedLens()) includeBlur(child.unboundedLensRadius());
            if (child.hasExternalSurfaces()) tape.hasExternalSurfaces = true;
            tape.meshTriangleCount = Math.addExact(tape.meshTriangleCount, child.meshTriangleCount());
            tape.emit(DRAW_DISPLAY_LIST);
            tape.ref(child);
            tape.images.addAll(child.imageDependencies());
            tape.fonts.addAll(child.fontDependencies());
            tape.colorFlags |= child.colorFlags();
            if (child.peakLuminance() > tape.peakLuminance) tape.peakLuminance = child.peakLuminance();
        }
    }

    /// Checks the handle before applying the canvas convenience operation.
    @Override
    public void withOpacity(float opacity, Consumer<Canvas> body) {
        check();
        Canvas.super.withOpacity(opacity, body);
    }

    /// Checks the handle before applying the canvas convenience operation.
    @Override
    public void fillCircle(float cx, float cy, float radius, Brush brush) {
        check();
        Canvas.super.fillCircle(cx, cy, radius, brush);
    }

    /// Checks the handle before applying the canvas convenience operation.
    @Override
    public void strokeCircle(float cx, float cy, float radius, float width, Brush brush) {
        check();
        Canvas.super.strokeCircle(cx, cy, radius, width, brush);
    }

    /// Checks the handle before applying the canvas convenience operation.
    @Override
    public void drawGlyphRuns(List<GlyphRun> runs, float x, float y, Brush brush) {
        check();
        Canvas.super.drawGlyphRuns(runs, x, y, brush);
    }

    /// Records the version without retaining producer memory.
    @Override public void drawExternalSurface(ExternalSurfaceId id, long revision, org.glavo.oruto.base.geometry.Rect destination,
                             ImageSampling sampling, float opacity) {
        check();
        if (!(opacity >= 0 && opacity <= 1)) throw new IllegalArgumentException("Invalid opacity");
        include(destination);
        tape.hasExternalSurfaces = true;
        tape.emit(EXTERNAL);
        tape.ref(new Tape.External(Objects.requireNonNull(id), revision, destination,
                Objects.requireNonNull(sampling), opacity, visible(destination)));
    }
}
