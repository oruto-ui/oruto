package cloud.oruto.demo;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Affine;
import cloud.oruto.base.geometry.CornerRadii;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.RoundedRect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.FrameTicker;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.layout.BoxConstraints;
import cloud.oruto.core.layout.LayoutContext;
import cloud.oruto.core.layout.LayoutMetrics;
import cloud.oruto.core.scene.OverlayPainter;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.widgets.Alignment;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.MeshWidget;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.core.widgets.Stack;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.scene.BlendMode;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import cloud.oruto.scene.Gradient;
import cloud.oruto.scene.ImageSampling;
import cloud.oruto.scene.OpticalGlassSpec;
import cloud.oruto.scene.Path;
import cloud.oruto.scene.Stroke;
import cloud.oruto.scene.TriangleMesh;
import cloud.oruto.spi.surface.WindowBackdrop;
import cloud.oruto.spi.surface.WindowBackdropCapability;
import cloud.oruto.spi.surface.WindowSurface;
import cloud.oruto.webview.WebViewConfig;
import cloud.oruto.webview.WebViewWidget;
import cloud.oruto.webview.spi.MockOsrWebViewEngine;
import cloud.oruto.widgets.ActionButton;
import cloud.oruto.widgets.ComboBox;
import cloud.oruto.widgets.ToggleSwitch;
import cloud.oruto.widgets.theme.ControlSize;
import cloud.oruto.widgets.theme.ControlStyle;
import cloud.oruto.widgets.theme.ControlVariant;
import cloud.oruto.widgets.theme.Theme;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Graphics laboratory demonstrating fluid triangle meshes, optical glass, OKLab vectors, and offscreen WebView.
@NotNullByDefault
final class GraphicsLabPage {
    /// Utility container only.
    private GraphicsLabPage() {}

    /// Builds the Graphics & Glass laboratory page.
    static Widget build(StudioState state, WindowSurface window) {
        var mesh = new FluidMeshCanvas(state);
        var glassReadout = TextWidget.bind(() -> String.format(Locale.ROOT,
                "Blur %.1f  ·  Refraction %.1f  ·  Dispersion %.1f",
                state.glassBlur.get(), state.glassRefraction.get(), state.glassDispersion.get())).maxLines(1);
        glassReadout.style(s -> s.fontSize(11.5f).foreground(Color.argb8(0xd8ffffff)));

        var glassPill = Box.create().size(396, 86).style(s -> s
                .set(StyleKey.CORNER_RADII, CornerRadii.all(43f))
                .bind(StyleKey.OPTICAL_GLASS, () -> Optional.of(OpticalGlassSpec.liquid(
                        state.glassBlur.get(), state.glassRefraction.get(), state.glassDispersion.get(),
                        0.72f, Color.argb8(0x38ffffff))))
                .borderWidth(1).borderColor(Color.argb8(0x48ffffff)))
                .child(Stack.create().alignment(Alignment.CENTER).children(
                        Column.create().gap(2).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                TextWidget.of("Optical Glass").style(s -> s.fontSize(22f).fontWeight(600).foreground(Color.WHITE)),
                                glassReadout)));

        var stage = Box.create().height(196).clipContent(true).style(s -> s.rounded(14))
                .child(Stack.create().alignment(Alignment.CENTER).children(
                        mesh,
                        TextWidget.of("ORUTO   /   FLUID").maxLines(1)
                                .style(s -> s.fontSize(54f).fontWeight(700).foreground(Color.argb8(0x88ffffff))),
                        glassPill));

        var animate = ToggleSwitch.of("Animate Mesh", state.meshAnimated.peek()).onChange(enabled -> {
            state.meshAnimated.set(enabled);
            mesh.markDirty(DirtyDomain.PAINT);
            state.statusMessage.set(enabled ? "Fluid mesh animation running" : "Fluid mesh paused");
        });

        var presets = Row.create().gap(6).children(
                presetBtn("Frost", () -> setGlass(state, 18f, 8f, 1.0f)),
                presetBtn("Liquid", () -> setGlass(state, 10f, 16f, 2.5f)),
                presetBtn("Prism", () -> setGlass(state, 6f, 26f, 6.5f)),
                presetBtn("Clear", () -> setGlass(state, 2f, 4f, 0.5f)));

        var sliders = Row.create().gap(16).children(
                FlexItem.grow(1).applyTo(StudioComponents.sliderRow("Blur", state.glassBlur, 0f, 32f, 0.5f,
                        v -> String.format(Locale.ROOT, "%.1f px", v))),
                FlexItem.grow(1).applyTo(StudioComponents.sliderRow("Refraction", state.glassRefraction, 0f, 40f, 0.5f,
                        v -> String.format(Locale.ROOT, "%.1f", v))),
                FlexItem.grow(1).applyTo(StudioComponents.sliderRow("Dispersion", state.glassDispersion, 0f, 10f, 0.5f,
                        v -> String.format(Locale.ROOT, "%.1f", v))));

        var heroCard = StudioComponents.card(Column.create().gap(14).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.sectionHeader("Fluid Mesh & Optical Glass",
                        "Vertex-displaced triangle mesh refracted live through a liquid-glass backdrop lens",
                        presets),
                stage,
                Row.create().gap(12).crossAxisAlignment(CrossAxisAlignment.CENTER).children(animate),
                sliders));

        var vectorCard = FlexItem.grow(1).applyTo(vectorAndBackdropCard(window));
        var webViewCard = FlexItem.grow(1).applyTo(offscreenWebViewCard(mesh.preview, state));
        var bottomRow = Row.create().gap(16).crossAxisAlignment(CrossAxisAlignment.START).children(vectorCard, webViewCard);

        return Column.create().gap(16).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(heroCard, bottomRow);
    }

    /// Updates all three optical glass parameters atomically.
    private static void setGlass(StudioState state, float blur, float refraction, float dispersion) {
        state.glassBlur.set(blur);
        state.glassRefraction.set(refraction);
        state.glassDispersion.set(dispersion);
    }

    /// Creates a compact optical glass preset button.
    private static ActionButton presetBtn(String label, Runnable action) {
        return ActionButton.of(label, action)
                .size(ControlSize.S)
                .variant(ControlVariant.SECONDARY)
                .controlStyle(ControlStyle.OUTLINE);
    }

    /// Card displaying vector gradients, dashed Bezier curve, and native window backdrop selection.
    private static Widget vectorAndBackdropCard(WindowSurface window) {
        @Nullable var backdrop = window.queryCapability(WindowBackdropCapability.class);
        boolean supported = false;
        if (backdrop != null) {
            for (var material : WindowBackdrop.values()) {
                if (material != WindowBackdrop.NONE && backdrop.isBackdropSupported(material)) {
                    supported = true;
                    break;
                }
            }
        }
        var status = Signal.of(supported ? "Supported" : "Unavailable");
        var currentBackdrop = Signal.of(backdrop == null ? WindowBackdrop.NONE : backdrop.backdrop());
        var selector = ComboBox.controlled(List.of(WindowBackdrop.values()), value -> switch (value) {
            case NONE -> "None";
            case MICA -> "Mica";
            case MICA_ALT -> "Mica Alt";
            case ACRYLIC -> "Acrylic";
            case LIQUID_GLASS -> "Liquid Glass";
        }, currentBackdrop, value -> {
            if (backdrop != null && backdrop.setBackdrop(value)) {
                currentBackdrop.set(value);
                status.set("Active: " + value);
            } else {
                status.set("Material unavailable");
            }
        });
        selector.disabled(!supported);

        return StudioComponents.card(Column.create().gap(12).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.sectionHeader("Vector Canvas & Backdrop",
                        "OKLab vs sRGB gradients, dashed cubic Bezier stroke, and native OS material",
                        StudioComponents.badge(status::get, supported
                                ? StudioComponents.BadgeTone.POSITIVE : StudioComponents.BadgeTone.NEUTRAL)),
                new VectorShowcaseCanvas(),
                Row.create().gap(10).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        FlexItem.grow(1).applyTo(TextWidget.of("Native window backdrop").maxLines(1)
                                .style(s -> s.fontSize(12.5f).fontWeight(600))),
                        selector)));
    }

    /// Card hosting a cleanly framed offscreen WebView preview surface.
    private static Widget offscreenWebViewCard(MockOsrWebViewEngine.Provider provider, StudioState state) {
        int[] frame = {1};
        var frameBox = Box.create().height(132).clipContent(true)
                .child(new WebViewWidget(WebViewConfig.builder()
                        .initialHtml("<title>Offscreen WebView Preview</title>").build(), provider));
        frameBox.style(s -> s.rounded(12).borderWidth(1)
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(frameBox.environment()).palette().border()));
        var stepBtn = ActionButton.of("Step Frame", () -> {
            provider.engine().paint(frame[0]++ * 16);
            state.statusMessage.set("Rendered offscreen WebView frame #" + frame[0]);
        }).size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE);

        return StudioComponents.card(Column.create().gap(12).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.sectionHeader("Offscreen WebView Surface",
                        "Isolated OSR WebViewWidget composited inside a rounded clip",
                        stepBtn),
                frameBox,
                TextWidget.of("Frame updates follow mesh animation or manual stepping.").maxLines(1)
                        .style(s -> s.fontSize(12f))));
    }

    /// Builds a pinned 9x5 lattice mesh displaced smoothly by the animation phase.
    private static TriangleMesh fluidMesh(double phase) {
        int cols = 9;
        int rows = 5;
        float[] xy = new float[cols * rows * 2];
        int[] rgba = new int[cols * rows];
        int[] indices = new int[(cols - 1) * (rows - 1) * 6];
        int next = 0;
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                int p = y * cols + x;
                double angle = x * 1.2 + y * 1.7;
                xy[p * 2] = x * 80f + (x == 0 || x == cols - 1 ? 0f : (float) Math.sin(phase + angle) * 26f);
                xy[p * 2 + 1] = y * 60f + (y == 0 || y == rows - 1 ? 0f : (float) Math.cos(phase - angle) * 18f);
                rgba[p] = switch ((x + 2 * y) % 6) {
                    case 0 -> 0xff193578;
                    case 1 -> 0xffdf4a22;
                    case 2 -> 0xffe8c630;
                    case 3 -> 0xffdb49a8;
                    case 4 -> 0xff5a46eb;
                    default -> 0xff2899f5;
                };
                if (x == 0 || y == 0) continue;
                indices[next++] = p - cols - 1;
                indices[next++] = p - cols;
                indices[next++] = p;
                indices[next++] = p - cols - 1;
                indices[next++] = p;
                indices[next++] = p - 1;
            }
        }
        return TriangleMesh.of(xy, null, rgba, indices, null, ImageSampling.LINEAR, BlendMode.SRC_OVER, 1f);
    }

    /// Responsive fluid mesh widget scaled cleanly to fill its allocated area.
    @NotNullByDefault
    private static final class FluidMeshCanvas extends MeshWidget implements FrameTicker {
        /// Shared graphics lab state.
        private final StudioState state;
        /// Offscreen WebView provider stepped alongside mesh playback.
        final MockOsrWebViewEngine.Provider preview = new MockOsrWebViewEngine.Provider();
        /// Latest vertex-displaced snapshot.
        private TriangleMesh current = fluidMesh(0);

        /// Creates a paused fluid mesh canvas.
        FluidMeshCanvas(StudioState state) {
            super(fluidMesh(0));
            this.state = state;
        }

        /// Registers the animation ticker and reactive redraw hook.
        @Override protected void onMount() {
            runtime().addTicker(mountScope(), this);
            watchPaint(state.meshAnimated::get);
        }

        /// Runs only when mesh animation is toggled on.
        @Override public boolean isActive() {
            return state.meshAnimated.peek();
        }

        /// Updates mesh vertices and WebView preview frame.
        @Override public void tick(long nanos) {
            if (!state.meshAnimated.peek()) return;
            current = fluidMesh(nanos * 1.4e-9);
            preview.engine().paint((int) (nanos / 12_000_000L));
            runtime().scheduleAfterCommit(() -> markDirty(DirtyDomain.PAINT));
        }

        /// Fills the entire available container rectangle.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 640f;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 236f;
            var size = limits.constrain(new Size(w, h));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Scales the 640x240 logical mesh smoothly across the actual container bounds.
        @Override public void paintOverlay(Canvas canvas, Rect area) {
            if (area.width() <= 0 || area.height() <= 0) return;
            canvas.withTransform(Affine.scale(area.width() / 640f, area.height() / 240f),
                    scaled -> scaled.drawTriangleMesh(current));
        }
    }

    /// Vector illustration comparing OKLab vs sRGB gradients and stroking a dashed Bezier filter curve.
    @NotNullByDefault
    private static final class VectorShowcaseCanvas extends Widget implements OverlayPainter {
        /// Decorative non-focusable canvas.
        VectorShowcaseCanvas() {
            focusable(false);
        }

        /// Tracks theme changes for background grid and control points.
        @Override protected void onMount() {
            super.onMount();
            watchPaint(() -> Theme.from(environment()));
        }

        /// Reserves full card width at a compact showcase height.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 320f;
            var size = limits.constrain(new Size(w, 132f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws gradient comparison bars and a cubic Bezier EQ response curve.
        @Override public void paintOverlay(Canvas canvas, Rect area) {
            float w = area.width();
            float h = area.height();
            if (w < 40f || h < 40f) return;
            var theme = Theme.from(environment());
            var p = theme.palette();

            canvas.fillRoundedRect(RoundedRect.of(0, 0, w, 24f, 6f),
                    Gradient.linearOklab(0, 0, w, 0, Color.argb8(0xff2357e8), Color.argb8(0xfff0c419)));
            canvas.fillRoundedRect(RoundedRect.of(0, 30f, w, 24f, 6f),
                    Gradient.linear(0, 0, w, 0, Color.argb8(0xff2357e8), Color.argb8(0xfff0c419)));

            float top = 66f;
            float gh = h - top;
            var graph = RoundedRect.of(0, top, w, gh, 10f);
            canvas.fillRoundedRect(graph, Brush.solid(p.surfaceSubtle()));
            canvas.strokeRoundedRect(graph, 1f, Brush.solid(p.borderSubtle()));

            var dashed = Stroke.width(1f).dashed(4f, 4f);
            var grid = Path.builder();
            for (int i = 1; i <= 3; i++) {
                float gy = top + gh * i / 4f;
                grid.moveTo(10f, gy);
                grid.lineTo(w - 10f, gy);
            }
            canvas.strokePath(grid.build(), dashed, Brush.solid(p.border()));

            var curve = Path.builder();
            curve.moveTo(12f, top + gh * 0.72f);
            curve.cubicTo(w * 0.28f, top + gh * 0.14f, w * 0.62f, top + gh * 0.88f, w - 12f, top + gh * 0.26f);
            canvas.strokePath(curve.build(), Stroke.width(2.5f).capRound(), Brush.solid(p.accent()));

            canvas.fillCircle(12f, top + gh * 0.72f, 4f, Brush.solid(p.positive()));
            canvas.fillCircle(w - 12f, top + gh * 0.26f, 4f, Brush.solid(p.informative()));
            canvas.strokeCircle(w * 0.28f, top + gh * 0.14f, 3.5f, 1.5f, Brush.solid(p.notice()));
            canvas.strokeCircle(w * 0.62f, top + gh * 0.88f, 3.5f, 1.5f, Brush.solid(p.notice()));
        }
    }
}
