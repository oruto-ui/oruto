package org.glavo.oruto.svg;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.Path;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.glavo.oruto.svg.SvgDocument.*;

/// Projects compiled geometry, clips and paints onto a canvas.
@NotNullByDefault
final class SvgCanvasRenderer {
    /// No instances.
    private SvgCanvasRenderer() {}

    /// Computes the viewport transform mapping `viewBox` into `destination`.
    static Affine computeViewportTransform(
            Rect viewBox, Rect dest, AspectRatio docAspect, SvgAspectFit fit) {
        if (fit == SvgAspectFit.NONE) {
            return Affine.translate(dest.x() - viewBox.x(), dest.y() - viewBox.y());
        }
        float sx = dest.width() / viewBox.width();
        float sy = dest.height() / viewBox.height();
        if (fit == SvgAspectFit.FILL || (fit == SvgAspectFit.SVG_DEFAULT && docAspect.mode() == AlignMode.NONE)) {
            return Affine.translate(dest.x(), dest.y())
                    .multiply(Affine.scale(sx, sy))
                    .multiply(Affine.translate(-viewBox.x(), -viewBox.y()));
        }
        boolean slice = fit == SvgAspectFit.COVER || (fit == SvgAspectFit.SVG_DEFAULT && docAspect.slice());
        float alignX = fit == SvgAspectFit.SVG_DEFAULT ? docAspect.alignX() : 0.5f;
        float alignY = fit == SvgAspectFit.SVG_DEFAULT ? docAspect.alignY() : 0.5f;
        float scale = slice ? Math.max(sx, sy) : Math.min(sx, sy);
        float offsetX = dest.x() + (dest.width() - viewBox.width() * scale) * alignX;
        float offsetY = dest.y() + (dest.height() - viewBox.height() * scale) * alignY;
        return Affine.translate(offsetX, offsetY)
                .multiply(Affine.scale(scale, scale))
                .multiply(Affine.translate(-viewBox.x(), -viewBox.y()));
    }

    /// Emits a compiled group node onto `canvas`.
    static void paintGroup(Canvas canvas, SvgGroup group, SvgRenderOptions options) {
        if (group.children().isEmpty()) {
            return;
        }
        if (!group.transform().isIdentity()) {
            canvas.withTransform(group.transform(), c -> paintGroupClip(c, group, options));
        } else {
            paintGroupClip(canvas, group, options);
        }
    }

    /// Applies optional group clip before layer/children emission.
    private static void paintGroupClip(Canvas canvas, SvgGroup group, SvgRenderOptions options) {
        if (group.clip() != null) {
            applyClip(canvas, group.clip(), group.objectBounds(), c -> paintGroupLayer(c, group, options));
        } else {
            paintGroupLayer(canvas, group, options);
        }
    }

    /// Wraps the group in an isolated layer when opacity < 1 or blend mode is non-default.
    private static void paintGroupLayer(Canvas canvas, SvgGroup group, SvgRenderOptions options) {
        if (group.opacity() < 1f || group.blendMode() != BlendMode.SRC_OVER) {
            canvas.withLayer(LayerSpec.of(Math.clamp(group.opacity(), 0f, 1f), group.blendMode()), c -> {
                for (SvgNode child : group.children()) {
                    paintNode(c, child, options);
                }
            });
        } else {
            for (SvgNode child : group.children()) {
                paintNode(canvas, child, options);
            }
        }
    }

    /// Dispatches a compiled SVG node to the appropriate emitter.
    private static void paintNode(Canvas canvas, SvgNode node, SvgRenderOptions options) {
        switch (node) {
            case SvgGroup g -> paintGroup(canvas, g, options);
            case SvgShape s -> paintShape(canvas, s, options);
        }
    }

    /// Emits a compiled shape node with its transform, clip, opacity layer, fill, and stroke.
    private static void paintShape(Canvas canvas, SvgShape shape, SvgRenderOptions options) {
        if (shape.fill() == null && (shape.stroke() == null || shape.strokeStyle() == null)) {
            return;
        }
        if (!shape.transform().isIdentity()) {
            canvas.withTransform(shape.transform(), c -> paintShapeClip(c, shape, options));
        } else {
            paintShapeClip(canvas, shape, options);
        }
    }

    /// Applies optional shape clip before layer/paint emission.
    private static void paintShapeClip(Canvas canvas, SvgShape shape, SvgRenderOptions options) {
        if (shape.clip() != null) {
            applyClip(canvas, shape.clip(), shape.objectBounds(), c -> paintShapeLayer(c, shape, options));
        } else {
            paintShapeLayer(canvas, shape, options);
        }
    }

    /// Wraps a shape in an isolated layer when needed, then paints fill and stroke.
    private static void paintShapeLayer(Canvas canvas, SvgShape shape, SvgRenderOptions options) {
        if (shape.opacity() < 1f || shape.blendMode() != BlendMode.SRC_OVER) {
            canvas.withLayer(LayerSpec.of(Math.clamp(shape.opacity(), 0f, 1f), shape.blendMode()),
                    c -> drawShapePaints(c, shape, options));
        } else {
            drawShapePaints(canvas, shape, options);
        }
    }

    /// Resolves and emits fill and stroke brushes for a shape.
    private static void drawShapePaints(Canvas canvas, SvgShape shape, SvgRenderOptions options) {
        if (shape.fill() != null) {
            @Nullable Brush fillBrush = resolveBrush(shape.fill(), shape.fillOpacity(), shape.objectBounds(), options);
            if (fillBrush != null) {
                canvas.fillPath(shape.path(), shape.fillRule(), fillBrush);
            }
        }
        if (shape.stroke() != null && shape.strokeStyle() != null) {
            @Nullable Brush strokeBrush = resolveBrush(shape.stroke(), shape.strokeOpacity(), shape.objectBounds(), options);
            if (strokeBrush != null) {
                canvas.strokePath(shape.path(), shape.strokeStyle(), strokeBrush);
            }
        }
    }

    /// Applies a `<clipPath>` definition onto `canvas`, clipping all content for empty clip paths.
    private static void applyClip(Canvas canvas, ClipDef clip, Rect objectBounds,
                                  java.util.function.Consumer<Canvas> body) {
        if (clip.paths().isEmpty()) {
            return;
        }
        Path combined;
        if (!clip.objectBoundingBox()) {
            combined = clip.staticPath() != null ? clip.staticPath() : combinePaths(clip.paths(), clip.transform());
        } else {
            if (objectBounds.isEmpty()) {
                return;
            }
            Affine tx = Affine.translate(objectBounds.x(), objectBounds.y())
                    .multiply(Affine.scale(objectBounds.width(), objectBounds.height()))
                    .multiply(clip.transform());
            combined = combinePaths(clip.paths(), tx);
        }
        if (combined.isEmpty()) {
            return;
        }
        canvas.withClip(combined, clip.fillRule(), body);
    }

    /// Combines one or more clip paths under `tx`.
    static Path combinePaths(List<Path> paths, Affine tx) {
        if (paths.size() == 1) {
            return tx.isIdentity() ? paths.get(0) : paths.get(0).transformed(tx);
        }
        var builder = Path.builder();
        for (Path p : paths) {
            (tx.isIdentity() ? p : p.transformed(tx)).forEach(builder);
        }
        return builder.build();
    }

    /// Resolves a {@link PaintSpec} into an Oruto {@link Brush} using dynamic render options.
    private static @Nullable Brush resolveBrush(
            PaintSpec spec, float paintOpacity, Rect objectBounds, SvgRenderOptions options) {
        if (paintOpacity <= 0f) {
            return null;
        }
        return switch (spec) {
            case PaintSpec.Palette p -> resolveBrush(new PaintSpec.Solid(p.value().resolve(options)),
                    paintOpacity, objectBounds, options);
            case PaintSpec.Solid solid -> {
                Color base = solid.color();
                if (options.tintOverride() != null && base.alpha() > 0f) {
                    base = applyTint(base, options.tintOverride());
                }
                yield Brush.solid(multiplyAlpha(base, paintOpacity));
            }
            case PaintSpec.Current ignored -> {
                Color base = options.tintOverride() != null ? options.tintOverride() : options.currentColor();
                yield Brush.solid(multiplyAlpha(base, paintOpacity));
            }
            case PaintSpec.Grad grad -> buildGradientBrush(grad.gradient(), paintOpacity, objectBounds, options);
        };
    }

    /// Builds an Oruto {@link Brush} for a linear or radial gradient definition.
    private static @Nullable Brush buildGradientBrush(
            GradientDef def, float paintOpacity, Rect bounds, SvgRenderOptions options) {
        if (def.stops().isEmpty()) {
            return null;
        }
        var resolvedStops = new ArrayList<ColorStop>(Math.max(2, def.stops().size()));
        float lastOffset = 0f;
        for (StopDef s : def.stops()) {
            float off = Math.max(lastOffset, Math.clamp(s.offset(), 0f, 1f));
            lastOffset = off;
            Color c = s.palette() != null ? s.palette().resolve(options) : s.usesCurrentColor() ? options.currentColor()
                    : (s.color() != null ? s.color() : Color.BLACK);
            if (options.tintOverride() != null && c.alpha() > 0f) {
                c = applyTint(c, options.tintOverride());
            }
            resolvedStops.add(new ColorStop(off, multiplyAlpha(c, s.opacity() * paintOpacity)));
        }
        if (resolvedStops.size() == 1) {
            return Brush.solid(resolvedStops.get(0).color());
        }
        Affine tx = def.transform();
        if (def.objectBoundingBox()) {
            float bx = bounds.isEmpty() ? 0f : bounds.x();
            float by = bounds.isEmpty() ? 0f : bounds.y();
            float bw = bounds.isEmpty() ? 1f : bounds.width();
            float bh = bounds.isEmpty() ? 1f : bounds.height();
            Affine bboxTx = Affine.translate(bx, by).multiply(Affine.scale(bw, bh));
            tx = bboxTx.multiply(tx);
        }
        if (def.radial()) {
            Point center = tx.transform(new Point(def.cx(), def.cy()));
            float rx = (float) Math.hypot(tx.m00() * def.r(), tx.m10() * def.r());
            float ry = (float) Math.hypot(tx.m01() * def.r(), tx.m11() * def.r());
            float radius = Math.max(0f, (rx + ry) * 0.5f);
            if (radius <= 0f) {
                return Brush.solid(resolvedStops.get(resolvedStops.size() - 1).color());
            }
            return Gradient.radial(center, radius, resolvedStops, def.spread(), GradientInterpolation.SRGB);
        } else {
            Point start = tx.transform(new Point(def.x1(), def.y1()));
            Point end = tx.transform(new Point(def.x2(), def.y2()));
            return Gradient.linear(start, end, resolvedStops, def.spread(), GradientInterpolation.SRGB);
        }
    }

    /// Applies a tint color while preserving its color space and modulating by both alphas.
    private static Color applyTint(Color base, Color tint) {
        return Color.of(tint.space(), tint.c0(), tint.c1(), tint.c2(), Math.clamp(base.alpha() * tint.alpha(), 0f, 1f));
    }

    /// Multiplies a color's alpha channel by a unit-range opacity factor without losing its color space.
    private static Color multiplyAlpha(Color c, float factor) {
        if (factor >= 1f) {
            return c;
        }
        return Color.of(c.space(), c.c0(), c.c1(), c.c2(), Math.clamp(c.alpha() * factor, 0f, 1f));
    }
}
