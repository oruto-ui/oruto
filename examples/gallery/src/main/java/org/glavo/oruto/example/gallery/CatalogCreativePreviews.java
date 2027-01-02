package org.glavo.oruto.example.gallery;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.example.gallery.WidgetCatalogRegistry.CatalogPreviewContext;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.composition.CompositionCurve;
import org.glavo.oruto.widgets.CurveEditor;
import org.glavo.oruto.widgets.CurveKeyframe;
import org.glavo.oruto.widgets.CurveModel;
import org.glavo.oruto.widgets.GradientEditor;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.caption;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.col;

/// Creative-tool editor previews for {@link CurveEditor} (easing & piecewise) and {@link GradientEditor}.
@NotNullByDefault
final class CatalogCreativePreviews {
    /// Static preview factories only.
    private CatalogCreativePreviews() {}

    /// Card preview for {@link CurveEditor} in single-segment cubic Bezier easing mode.
    static WidgetSpec curveEditorCard(CatalogPreviewContext ctx, StudioMessages m) {
        var bezier = Signal.of(CompositionCurve.CubicBezier.EASE_IN_OUT);
        return CurveEditor.easing(bezier, bezier::set)
                .presets(List.of())
                .showPreviewPlayButton(false)
                .allowOvershoot(true)
                .disabled(ctx.disabled());
    }

    /// Detail preview for {@link CurveEditor} showcasing both Easing and Piecewise keyframe modes.
    static WidgetSpec curveEditorDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var bezier = Signal.of(new CompositionCurve.CubicBezier(0.36f, -0.28f, 0.64f, 1.28f));
        var piecewise = Signal.of(new CurveModel(List.of(
                CurveKeyframe.autoSmooth(0f, 0f),
                CurveKeyframe.autoSmooth(0.35f, 0.85f),
                CurveKeyframe.autoSmooth(0.7f, 0.25f),
                CurveKeyframe.autoSmooth(1f, 1f)),
                0f, 1f, 0f, 1f));
        return col(
                caption("Easing Curve (CubicBezier) — Drag P1/P2, Shift axis-lock, Ctrl snap, Esc rollback"),
                CurveEditor.easing(bezier, b -> {
                    bezier.set(b);
                    ctx.onEvent().accept("Bezier updated");
                }).allowOvershoot(true)
                        .showPreviewPlayButton(true)
                        .disabled(ctx.disabled()),
                caption("Piecewise Keyframe Curve — Click curve to add, Delete to remove, toggle tangent mode"),
                CurveEditor.piecewise(piecewise, next -> {
                    piecewise.set(next);
                    ctx.onEvent().accept("Curve keys: " + next.keyframes().size());
                }).presets(List.of())
                        .showPreviewPlayButton(true)
                        .disabled(ctx.disabled()));
    }

    /// Card preview for {@link GradientEditor} showing a compact live OKLab stop bar.
    static WidgetSpec gradientEditorCard(CatalogPreviewContext ctx, StudioMessages m) {
        var stops = Signal.of(List.of(
                new ColorStop(0f, Color.argb8(0xfff97316)),
                new ColorStop(0.5f, Color.argb8(0xffec4899)),
                new ColorStop(1f, Color.argb8(0xff6366f1))));
        return GradientEditor.controlled(stops, stops::set)
                .interpolation(GradientInterpolation.OKLAB)
                .showInspectorRow(false)
                .presets(List.of())
                .disabled(ctx.disabled());
    }

    /// Detail preview for {@link GradientEditor} showcasing live OKLab vs sRGB switching, alpha, and inspector.
    static WidgetSpec gradientEditorDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var stops = Signal.of(List.of(
                new ColorStop(0f, Color.argb8(0xffef4444)),
                new ColorStop(0.5f, Color.argb8(0xcc22c55e)),
                new ColorStop(1f, Color.argb8(0xff3b82f6))));
        var space = Signal.of(GradientInterpolation.OKLAB);
        return col(
                caption("Gradient Stop Editor — Switch sRGB / Linear / OKLab, drag stops, tear off below 36dp"),
                GradientEditor.controlled(stops, next -> {
                    stops.set(next);
                    ctx.onEvent().accept("Gradient stops: " + next.size());
                }).controlledInterpolation(space, next -> {
                    space.set(next);
                    ctx.onEvent().accept("Interpolation: " + next);
                }).showAlpha(true)
                        .showInspectorRow(true)
                        .disabled(ctx.disabled()));
    }
}
