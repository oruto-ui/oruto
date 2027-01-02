package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.widgets.AdaptivePair;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.style.SpringTransition;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.EnvironmentScope;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.RadialGradient;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.TriangleMesh;
import org.glavo.oruto.core.undo.UndoStack;
import org.glavo.oruto.scene3d.AnchorGravity;
import org.glavo.oruto.scene3d.Annotation3D;
import org.glavo.oruto.scene3d.Camera3D;
import org.glavo.oruto.scene3d.CameraControls3D;
import org.glavo.oruto.scene3d.Group3D;
import org.glavo.oruto.scene3d.InfiniteGrid3D;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.Thumbnail3DAtlas;
import org.glavo.oruto.scene3d.Viewport3D;
import org.glavo.oruto.scene3d.Viewport3DShadingMode;
import org.glavo.oruto.scene3d.Viewport3DWidget;
import org.glavo.oruto.scene3d.gizmo.GizmoMode;
import org.glavo.oruto.scene3d.gizmo.TransformGizmo3D;
import org.glavo.oruto.scene3d.gltf.GLTF2Asset;
import org.glavo.oruto.scene3d.math.Transform3D;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.Primitives3D;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.ColorPicker;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.FormField;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControl;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.widgets.editor.TextArea;
import org.glavo.oruto.widgets.svg.SVGIcons;
import org.glavo.oruto.print.PDFDocument;
import org.glavo.oruto.print.PDFExportOptions;
import org.glavo.oruto.print.PDFMetadata;
import org.glavo.oruto.print.PDFResources;
import org.glavo.oruto.svg.SVGAspectFit;
import org.glavo.oruto.svg.SVGDocument;
import org.glavo.oruto.svg.SVGException;
import org.glavo.oruto.svg.SVGRenderOptions;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Studio tabs for the Graphics & 3D room: 3D viewport, pure-Java SVG Studio, Bezier lab, and SDF benchmark.
@NotNullByDefault
final class GraphicsStudioTabs {
    /// Logical height of the vector canvas.
    private static final float VECTOR_HEIGHT = 180f;

    /// Utility container only.
    private GraphicsStudioTabs() {}

    /// Builds the 3D & Vector studio tab containing Viewport3DWidget, SVG Studio, and Bezier lab.
    static WidgetSpec studioTab(GalleryState state, PDFExportOptions pdfOptions) {
        return Flex.block(viewport3DCard(state), svgStudioCard(state, pdfOptions), vectorLabCard(state))
                .gap(14f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Builds the Codecs & Bench tab pairing image codec controls with the SDF stress benchmark.
    static WidgetSpec codecsTab(GalleryState state, WidgetSpec codecCard) {
        return AdaptivePair.of(720f, codecCard, benchmarkCard(state)).gap(16f);
    }

    /// Delegates slider field construction to {@link GraphicsPage}.
    private static WidgetSpec sliderField(GalleryState state, String label, Signal<Float> value, float min, float max, float step,
                                          java.util.function.Function<Float, String> format) {
        return GraphicsPage.sliderField(state, label, value, min, max, step, format);
    }

    /// Card featuring a turnkey interactive PBR glTF 2.0 model viewer showcasing studio IBL, damped
    /// {@link CameraControls3D}, {@link ViewCube3D}, {@link InfiniteGrid3D}, {@link TransformGizmo3D} with
    /// {@link UndoStack}, 3D-anchored {@link Annotation3D} callouts, shading modes, and a shared
    /// {@link Thumbnail3DAtlas} material preview strip.
    private static WidgetSpec viewport3DCard(GalleryState state) {
        var m = state.messages();
        GLTF2Asset gltfAsset = GalleryGLTFShowcase.loadShowcaseAsset();
        Group3D templateRoot = GalleryGLTFShowcase.extractCenterpiece(gltfAsset);
        LightRig3D studioLights = GalleryGLTFShowcase.studioLights();

        var controls = new CameraControls3D(new Vec3(0f, 1.05f, 0f), 5.4f, 0.65f, 0.36f, 42f);
        var autoRotate = Signal.ofBoolean(false);
        var useGpu3d = Signal.ofBoolean(true);
        var showGrid = Signal.ofBoolean(true);
        var orthographic = Signal.ofBoolean(false);
        var spinAngle = Signal.ofFloat(0f);
        var preset = Signal.of(GalleryGLTFShowcase.MaterialPreset.GOLD);
        var shadingMode = Signal.of(Viewport3DShadingMode.SHADED);
        var gizmoMode = Signal.of(GizmoMode.TRANSLATE);
        var rootTransform = Signal.of(Transform3D.IDENTITY);
        var pickedText = Signal.of(m.gr3dPickNone());

        var undoStack = new UndoStack();
        var gizmo = new TransformGizmo3D()
                .mode(GizmoMode.TRANSLATE)
                .targetTransform(Transform3D.IDENTITY);

        java.util.function.Function<Camera3D, Scene3D> buildScene = cam -> {
            Group3D root = GalleryGLTFShowcase.buildConfiguredCenterpiece(
                    templateRoot, rootTransform.peek(), preset.peek(), spinAngle.peek());
            return Scene3D.ofGraph(cam, studioLights, Color.argb8(0xff0b1220), root);
        };

        var viewport = Viewport3DWidget.controls(controls, buildScene)
                .showViewCube(true)
                .infiniteGrid(InfiniteGrid3D.DEFAULT)
                .shadingMode(Viewport3DShadingMode.SHADED)
                .gizmo(gizmo)
                .preferHardwareGPU(useGpu3d.peek());

        gizmo.onChange(next -> {
            rootTransform.set(next);
            viewport.invalidateScene();
        });
        gizmo.bindUndoStack(undoStack, "Transform Centerpiece", next -> {
            rootTransform.set(next);
            viewport.invalidateScene();
        });

        viewport.onPick(hit -> {
            if (hit == null) {
                pickedText.set(state.messages().gr3dPickNone());
            } else {
                var pt = hit.worldPoint();
                pickedText.set(state.messages().gr3dPickHit(hit.node().id(), pt.x(), pt.y(), pt.z()));
            }
        });

        Runnable cyclePreset = () -> {
            preset.set(preset.peek().next());
            viewport.invalidateScene();
        };
        Runnable fitModel = () -> {
            controls.fitToBounds(GalleryGLTFShowcase.defaultFocusBounds(), 1.25f);
            viewport.invalidateScene();
        };

        // 3D-anchored native Oruto overlay callouts (at least one using BVH depth occlusion).
        var callouts = List.of(
                Annotation3D.builder(
                        "centerpiece-badge",
                        Badge.of(Signal.computed(() -> "glTF PBR · " + preset.get().label()),
                                org.glavo.oruto.widgets.Tone.ACCENT))
                        .anchoredToNode(GalleryGLTFShowcase.CORE_SCULPTURE_NODE_ID, new Vec3(0f, 0.56f, 0f))
                        .gravity(AnchorGravity.BOTTOM_CENTER)
                        .occludeByDepth(false)
                        .build(),
                Annotation3D.builder(
                        "finish-action",
                        ActionButton.of("Cycle Finish", cyclePreset)
                                .size(ControlSize.S)
                                .controlStyle(ControlStyle.FILL)
                                .variant(ControlVariant.PRIMARY)
                                .testTag("gallery.gr3d.callout.finish"))
                        .anchoredToNode(GalleryGLTFShowcase.ACCENT_ORB_NODE_ID, new Vec3(0f, 0.28f, 0f))
                        .gravity(AnchorGravity.BOTTOM_CENTER)
                        .occludeByDepth(true)
                        .build(),
                Annotation3D.builder(
                        "fit-action",
                        ActionButton.of("Focus", fitModel)
                                .size(ControlSize.S)
                                .controlStyle(ControlStyle.OUTLINE)
                                .variant(ControlVariant.SECONDARY)
                                .testTag("gallery.gr3d.callout.focus"))
                        .anchoredToNode(GalleryGLTFShowcase.PEDESTAL_NODE_ID, new Vec3(-1.05f, 0.24f, 0.55f))
                        .gravity(AnchorGravity.CENTER)
                        .occludeByDepth(true)
                        .build()
        );
        viewport.annotations(callouts);

        var spinner = new AutoRotate3DHost(autoRotate, spinAngle, viewport);

        // Header toolbar controls.
        var fitBtn = ActionButton.of("Fit", fitModel)
                .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY)
                .testTag("gallery.gr3d.fit");
        var resetBtn = ActionButton.of(m.gr3dReset(), () -> {
            rootTransform.set(Transform3D.IDENTITY);
            gizmo.targetTransform(Transform3D.IDENTITY);
            viewport.resetView();
            viewport.invalidateScene();
        }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY)
                .testTag("gallery.gr3d.reset");
        var projBtn = ActionButton.of(
                Signal.computed(() -> orthographic.get() ? "Ortho" : "Persp"),
                () -> {
                    boolean nextOrtho = controls.toggleProjection();
                    orthographic.set(nextOrtho);
                    viewport.invalidateScene();
                }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY)
                .testTag("gallery.gr3d.projection");
        var undoBtn = ActionButton.of("Undo", undoStack::undo)
                .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY)
                .disabled(Signal.computedBoolean(() -> !undoStack.canUndoSignal().get()))
                .testTag("gallery.gr3d.undo");
        var redoBtn = ActionButton.of("Redo", undoStack::redo)
                .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY)
                .disabled(Signal.computedBoolean(() -> !undoStack.canRedoSignal().get()))
                .testTag("gallery.gr3d.redo");

        var gridToggle = ToggleSwitch.controlled("Grid", showGrid, on -> {
            showGrid.set(on);
            viewport.infiniteGrid(on ? InfiniteGrid3D.DEFAULT : null);
        }).testTag("gallery.gr3d.grid");
        var rotateToggle = ToggleSwitch.controlled(m.gr3dAutorotate(), autoRotate, on -> {
            autoRotate.set(on);
            spinner.markDirty(DirtyDomain.PAINT);
        });
        var gpuToggle = ToggleSwitch.controlled(m.gr3dHw(), useGpu3d, on -> {
            useGpu3d.set(on);
            viewport.preferHardwareGPU(on);
        });

        var modeBadge = GalleryComponents.badge(
                () -> useGpu3d.get() ? state.messages().gr3dHw() : state.messages().gr3dSw(),
                GalleryComponents.Tone.INFORMATIVE);
        var headerControls = Flex.inline(modeBadge, gpuToggle, gridToggle, rotateToggle, projBtn, fitBtn, resetBtn)
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        // Gizmo & shading inspection toolbar.
        var gizmoSelector = SegmentedControl.controlled(
                List.of(
                        SegmentOption.of(GizmoMode.TRANSLATE, "Translate"),
                        SegmentOption.of(GizmoMode.ROTATE, "Rotate"),
                        SegmentOption.of(GizmoMode.SCALE, "Scale")),
                gizmoMode,
                nextMode -> {
                    gizmoMode.set(nextMode);
                    gizmo.mode(nextMode);
                    viewport.invalidateScene();
                }).size(ControlSize.S).testTag("gallery.gr3d.gizmoMode");

        var shadingSelector = SegmentedControl.controlled(
                List.of(
                        SegmentOption.of(Viewport3DShadingMode.SHADED, "Shaded"),
                        SegmentOption.of(Viewport3DShadingMode.WIREFRAME, "Wire"),
                        SegmentOption.of(Viewport3DShadingMode.SHADED_WIREFRAME, "Both"),
                        SegmentOption.of(Viewport3DShadingMode.NORMALS, "Normals")),
                shadingMode,
                nextShading -> {
                    shadingMode.set(nextShading);
                    viewport.shadingMode(nextShading);
                }).size(ControlSize.S).testTag("gallery.gr3d.shadingMode");

        var toolBar = Flex.inline(
                        GalleryComponents.fieldLabel(state.theme, "Gizmo"),
                        gizmoSelector,
                        undoBtn,
                        redoBtn,
                        Flex.grow(1f, Box.of(GalleryComponents.fieldLabel(state.theme, ""))),
                        GalleryComponents.fieldLabel(state.theme, "Shading"),
                        shadingSelector)
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        // Shared Thumbnail3DAtlas PiP material preview strip (4 tiles inside one 512x512 atlas).
        var sharedAtlas = new Thumbnail3DAtlas(512, 512, 128);
        Mesh3D swatchMesh = Primitives3D.torus(0.72f, 0.28f, 24, 14);
        var thumbCam = new CameraControls3D(Vec3.ZERO, 3.1f, 0.6f, 0.42f, 40f).camera();
        var presetValues = GalleryGLTFShowcase.MaterialPreset.values();
        var thumbCards = new java.util.ArrayList<WidgetSpec>(presetValues.length);
        for (GalleryGLTFShowcase.MaterialPreset p : presetValues) {
            Scene3D thumbScene = Scene3D.ofGraph(
                    thumbCam,
                    studioLights,
                    Color.argb8(0xff111827),
                    GalleryGLTFShowcase.buildSwatchRoot(swatchMesh, p));
            WidgetSpec miniViewport = Viewport3D.of(thumbScene)
                    .sharedAtlas(sharedAtlas)
                    .orbitEnabled(false)
                    .panEnabled(false)
                    .zoomEnabled(false)
                    .gamepadOrbitEnabled(false)
                    .preferHardwareGPU(useGpu3d.peek());
            var label = GalleryComponents.text(state.theme, p.label(), 11.5f, 600, false).maxLines(1);
            var activeDot = GalleryComponents.badge(
                    () -> preset.get() == p ? "Active" : "Apply",
                    GalleryComponents.Tone.ACCENT);
            var cardContent = Flex.block(
                            Box.of(miniViewport).height(84f).clipContent(true).cornerRadius(8f),
                            Flex.inline(label, activeDot).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER))
                    .gap(6f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);
            thumbCards.add(Flex.grow(1f, ActionButton.of(
                            "Apply " + p.label() + " material preset",
                            cardContent,
                            () -> {
                                preset.set(p);
                                viewport.invalidateScene();
                            })
                    .controlStyle(ControlStyle.OUTLINE)
                    .variant(ControlVariant.SECONDARY)
                    .testTag("gallery.gr3d.preset." + p.name().toLowerCase(java.util.Locale.ROOT))));
        }
        var atlasRow = Flex.inline(thumbCards.toArray(WidgetSpec[]::new))
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);

        var pickCaption = GalleryComponents.boundText(state.theme, pickedText::get, 12, 500, true);
        var frame = EnvironmentScope.with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB,
                Box.of(() -> spinner).height(340f).clipContent(true).cornerRadius(12f));

        return GalleryComponents.surfaceCard(
                Flex.block(
                                GalleryComponents.sectionHeader(state.theme, m.gr3dTitle(), null, headerControls),
                                toolBar,
                                frame,
                                atlasRow,
                                pickCaption)
                        .gap(10f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Zero-idle-wakeup wrapper advancing the 3D scene rotation only while auto-rotate is enabled.
    @NotNullByDefault
    private static final class AutoRotate3DHost extends ContainerWidget implements FrameTicker {
        /// Toggle enabling continuous spin.
        private final BooleanSignal active;
        /// Rotation angle in radians.
        private final org.glavo.oruto.base.reactive.FloatSignal angle;
        /// Wrapped 3D viewport invalidated when {@link #angle} updates.
        private final Viewport3DWidget viewport;
        /// Previous frame timestamp for delta clamping.
        private long lastNanos = -1L;

        /// Wraps {@code viewport} with optional ticker-driven rotation.
        AutoRotate3DHost(BooleanSignal active, org.glavo.oruto.base.reactive.FloatSignal angle, Viewport3DWidget viewport) {
            this.active = active;
            this.angle = angle;
            this.viewport = viewport;
            children(viewport);
        }

        /// Registers the ticker for the mount lifetime (dormant while {@link #active} is false).
        @Override
        protected void onMount() {
            super.onMount();
            runtime().addTicker(mountScope(), this);
            watchPaint(() -> {
                if (!active.get()) lastNanos = -1L;
            });
        }

        /// Only wakes the frame loop when auto-rotate is explicitly toggled on.
        @Override
        public boolean isActive() {
            return active.peek();
        }

        /// Advances Y-axis spin smoothly.
        @Override
        public void tick(long nanos) {
            if (!active.peek()) {
                lastNanos = -1L;
                return;
            }
            float step = 0f;
            if (lastNanos >= 0L) {
                long dt = nanos - lastNanos;
                if (dt > 0L && dt < 250_000_000L) {
                    step = (float) (dt * 0.65e-9);
                }
            }
            lastNanos = nanos;
            float delta = step;
            runtime().scheduleAfterCommit(() -> {
                if (isMounted() && active.peek()) {
                    if (delta != 0f) angle.set(angle.peek() + delta);
                    viewport.invalidateScene();
                }
            });
        }

        /// Passes full container size straight through to the inner {@link Viewport3DWidget}.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 480f;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 300f;
            var size = limits.constrain(new Size(w, h));
            cx.layout(viewport, BoxConstraints.tightFor(size.width(), size.height()), false);
            cx.place(viewport, 0f, 0f);
            return LayoutMetrics.of(size.width(), size.height());
        }
    }

    /// Card featuring a fluid triangle mesh and a pointer-draggable OpticalGlassSpec lens.

    private static WidgetSpec vectorLabCard(GalleryState state) {
        var m = state.messages();
        var dashed = Signal.ofBoolean(false);
        var blend = Signal.of(BlendMode.SRC_OVER);
        var canvas = new InteractiveVectorCanvas(dashed, blend);

        var controls = Flex.inline(
                ToggleSwitch.controlled(m.grDashed(), dashed, dashed::set),
                Flex.grow(1f, ComboBox.controlled(
                        List.of(BlendMode.SRC_OVER, BlendMode.MULTIPLY, BlendMode.SCREEN, BlendMode.OVERLAY),
                        BlendMode::name, blend, blend::set)),
                ActionButton.of(m.grResetCurve(), canvas::resetCurve)
                        .size(ControlSize.S).controlStyle(ControlStyle.QUIET))
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        return GalleryComponents.surfaceCard(
                Flex.block(
                        GalleryComponents.sectionHeader(state.theme, m.grVectorTitle(), null, null),
                        EnvironmentScope.with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB, () -> canvas),
                        controls)
                        .gap(12f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Card hosting the real-time SDF primitive stress benchmark.
    private static WidgetSpec benchmarkCard(GalleryState state) {
        var m = state.messages();
        var fpsText = Signal.of(m.grBenchStats(0, 0f));
        var canvas = new StressBenchmarkCanvas(state, fpsText);

        var runBtn = ActionButton.of(
                Signal.computed(() -> state.benchRunning.get() ? state.messages().grBenchPause() : state.messages().grBenchRun()),
                () -> {
                    boolean next = !state.benchRunning.peek();
                    state.benchRunning.set(next);
                    canvas.markDirty(DirtyDomain.PAINT);
                })
                .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL);

        var counts = Flex.inline(
                benchChip(state, 100),
                benchChip(state, 500),
                benchChip(state, 1500),
                benchChip(state, 3000))
                .gap(6f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        return GalleryComponents.surfaceCard(
                Flex.block(
                        GalleryComponents.sectionHeader(state.theme, m.grBenchTitle(), null,
                                GalleryComponents.badge(fpsText::get, GalleryComponents.Tone.POSITIVE)),
                        EnvironmentScope.with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB,
                                Box.of(() -> canvas).clipContent(true).cornerRadius(10f)),
                        Flex.inline(runBtn, counts).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER))
                        .gap(12f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Creates a primitive-count selector chip for the stress benchmark.
    private static WidgetSpec benchChip(GalleryState state, int count) {
        return new GalleryComponents.FilterChip(
                Signal.computed(() -> state.benchCount.get() == count),
                String.valueOf(count),
                () -> state.benchCount.set(count));
    }

    /// Interactive vector canvas with OKLab/sRGB comparison, blend-mode orbs, and 4 draggable Bezier handles.
    @NotNullByDefault
    private static final class InteractiveVectorCanvas extends Widget implements OverlayPainter {
        /// Default grab cursor feedback.
        private static final StyleSheet DEFAULT_STYLE = new StyleBuilder().cursor(CursorShape.GRAB).build();
        /// Reactive dashed-stroke toggle.
        private final BooleanSignal dashed;
        /// Reactive compositing blend mode.
        private final Signal<BlendMode> blendMode;
        /// Normalized (x, y) pairs for p0, cp1, cp2, p3 inside the lower graph box.
        private final float[] pts = new float[8];
        /// Index of actively dragged handle (0..3), or -1 when idle.
        private int activeHandle = -1;
        /// Captured pointer identifier.
        private int dragPointer = -1;

        /// Creates the interactive vector canvas with default curve handles.
        InteractiveVectorCanvas(BooleanSignal dashed, Signal<BlendMode> blendMode) {
            this.dashed = dashed;
            this.blendMode = blendMode;
            focusable(false);
            resetCurve();
            onPointer(EventPhase.AT_TARGET, this::handlePointer);
        }

        /// Supplies grab cursor feedback.
        @Override
        protected StyleSheet defaultStyle() {
            return DEFAULT_STYLE;
        }

        /// Restores the four Bezier control points to a balanced S-curve.
        void resetCurve() {
            pts[0] = 0.08f; pts[1] = 0.72f;
            pts[2] = 0.30f; pts[3] = 0.14f;
            pts[4] = 0.66f; pts[5] = 0.88f;
            pts[6] = 0.92f; pts[7] = 0.28f;
            if (isMounted()) markDirty(DirtyDomain.PAINT);
        }

        /// Subscribes to theme, dash, and blend mode updates.
        @Override
        protected void onMount() {
            super.onMount();
            watchPaint(() -> {
                Theme.from(environment());
                dashed.get();
                blendMode.get();
            });
        }

        /// Clears active handle drag state on unmount.
        @Override
        protected void onUnmount() {
            dragPointer = -1;
            activeHandle = -1;
            super.onUnmount();
        }

        /// Hit-tests and drags the closest Bezier control handle.
        private void handlePointer(RoutedEventContext<PointerEvent> cx) {
            var ev = cx.event();
            var hits = runtime().lastHitTestSnapshot();
            var entry = hits == null ? null : hits.entry(this, null);
            if (entry == null) return;
            var b = entry.worldBounds();
            float top = 54f;
            float gh = Math.max(40f, b.height() - top);
            float lx = ev.x() - b.x();
            float ly = ev.y() - b.y();
            var dispatcher = runtime().inputDispatcher();
            if (ev.action() == PointerAction.DOWN && ev.button() <= 1 && dragPointer < 0) {
                int best = -1;
                float bestDist = 18f;
                for (int i = 0; i < 4; i++) {
                    float px = pts[i * 2] * b.width();
                    float py = top + pts[i * 2 + 1] * gh;
                    float dist = (float) Math.hypot(lx - px, ly - py);
                    if (dist < bestDist) {
                        bestDist = dist;
                        best = i;
                    }
                }
                if (best >= 0) {
                    activeHandle = best;
                    dragPointer = ev.pointerId();
                    dispatcher.setPointerCapture(dragPointer, this, null);
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            } else if (ev.pointerId() == dragPointer && activeHandle >= 0) {
                if (ev.action() == PointerAction.MOVE) {
                    pts[activeHandle * 2] = Math.clamp(lx / Math.max(1f, b.width()), 0.03f, 0.97f);
                    pts[activeHandle * 2 + 1] = Math.clamp((ly - top) / gh, 0.06f, 0.94f);
                    markDirty(DirtyDomain.PAINT);
                } else if (ev.action() == PointerAction.UP || ev.action() == PointerAction.CANCEL) {
                    dispatcher.releasePointerCapture(dragPointer);
                    dragPointer = -1;
                    activeHandle = -1;
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        /// Reserves full card width at a crisp interactive height.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 360f;
            var size = limits.constrain(new Size(w, VECTOR_HEIGHT));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws gradient comparison bars, blend-mode orbs, tangent guides, and draggable Bezier curve.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            float w = area.width();
            float h = area.height();
            if (w < 60f || h < 80f) return;
            var p = Theme.from(environment()).palette();

            // OKLab vs sRGB comparison strips.
            canvas.fillRoundedRect(RoundedRect.of(0f, 0f, w, 20f, 6f),
                    Gradient.linearOklab(0f, 0f, w, 0f, Color.argb8(0xff2357e8), Color.argb8(0xfff0c419)));
            canvas.fillRoundedRect(RoundedRect.of(0f, 25f, w, 20f, 6f),
                    Gradient.linear(0f, 0f, w, 0f, Color.argb8(0xff2357e8), Color.argb8(0xfff0c419)));

            float top = 54f;
            float gh = h - top;
            var frame = RoundedRect.of(0f, top, w, gh, 10f);
            canvas.fillRoundedRect(frame, Brush.solid(p.surfaceSubtle()));
            canvas.strokeRoundedRect(frame, 1f, Brush.solid(p.borderSubtle()));

            // Overlapping translucent orbs showcasing LayerSpec BlendMode.
            var mode = blendMode.peek();
            canvas.withClip(frame, clip -> {
                clip.withLayer(LayerSpec.of(0.82f, mode), l -> {
                    l.fillCircle(w * 0.24f, top + gh * 0.48f, gh * 0.30f, Brush.solid(Color.argb8(0xaa3b82f6)));
                    l.fillCircle(w * 0.36f, top + gh * 0.48f, gh * 0.30f, Brush.solid(Color.argb8(0xaaec4899)));
                });

                var grid = Path.builder();
                for (int i = 1; i <= 3; i++) {
                    float gy = top + gh * i / 4f;
                    grid.moveTo(10f, gy);
                    grid.lineTo(w - 10f, gy);
                }
                clip.strokePath(grid.build(), Stroke.width(1f).dashed(4f, 4f), Brush.solid(p.border()));

                float x0 = pts[0] * w, y0 = top + pts[1] * gh;
                float x1 = pts[2] * w, y1 = top + pts[3] * gh;
                float x2 = pts[4] * w, y2 = top + pts[5] * gh;
                float x3 = pts[6] * w, y3 = top + pts[7] * gh;

                var handles = Path.builder();
                handles.moveTo(x0, y0); handles.lineTo(x1, y1);
                handles.moveTo(x3, y3); handles.lineTo(x2, y2);
                clip.strokePath(handles.build(), Stroke.width(1f).dashed(3f, 3f), Brush.solid(p.textSecondary()));

                var curve = Path.builder();
                curve.moveTo(x0, y0);
                curve.cubicTo(x1, y1, x2, y2, x3, y3);
                var stroke = dashed.peek()
                        ? Stroke.width(2.5f).capRound().dashed(8f, 6f)
                        : Stroke.width(2.5f).capRound();
                clip.strokePath(curve.build(), stroke, Brush.solid(p.accent()));

                clip.fillCircle(x0, y0, 5.5f, Brush.solid(p.positive()));
                clip.fillCircle(x3, y3, 5.5f, Brush.solid(p.informative()));
                clip.fillCircle(x1, y1, 5f, Brush.solid(p.surface()));
                clip.strokeCircle(x1, y1, 5f, 2f, Brush.solid(p.notice()));
                clip.fillCircle(x2, y2, 5f, Brush.solid(p.surface()));
                clip.strokeCircle(x2, y2, 5f, 2f, Brush.solid(p.notice()));
            });
        }
    }

    /// Preallocated zero-GC SDF stress benchmark canvas comparing CPU vs GPU backends live.
    @NotNullByDefault
    private static final class StressBenchmarkCanvas extends Widget implements OverlayPainter, FrameTicker {
        /// Maximum supported primitive count.
        private static final int MAX_PRIMS = 3000;
        /// Precomputed static brushes cycled across primitives.
        private static final Brush[] PALETTE = {
                Brush.solid(Color.argb8(0xb03b82f6)),
                Brush.solid(Color.argb8(0xb010b981)),
                Brush.solid(Color.argb8(0xb08b5cf6)),
                Brush.solid(Color.argb8(0xb0f59e0b)),
                Brush.solid(Color.argb8(0xb0ec4899)),
                Brush.solid(Color.argb8(0xb006b6d4))
        };
        /// Shared benchmark state.
        private final GalleryState state;
        /// Formatted FPS and frame-time signal updated roughly every 250 ms.
        private final Signal<String> statsOutput;
        /// Preallocated primitive normalized positions and velocities.
        private final float[] px = new float[MAX_PRIMS];
        private final float[] py = new float[MAX_PRIMS];
        private final float[] vx = new float[MAX_PRIMS];
        private final float[] vy = new float[MAX_PRIMS];
        /// Animation phase timestamp tracking.
        private long lastNanos;
        /// Accumulated frame count in the active FPS sampling window.
        private int frames;
        /// Elapsed sampling window nanoseconds.
        private long windowNanos;

        /// Initializes deterministic primitive positions and velocities once.
        StressBenchmarkCanvas(GalleryState state, Signal<String> statsOutput) {
            this.state = state;
            this.statsOutput = statsOutput;
            focusable(false);
            long seed = 42L;
            for (int i = 0; i < MAX_PRIMS; i++) {
                seed = seed * 6364136223846793005L + 1442695040888963407L;
                px[i] = ((seed >>> 40) & 0xffff) / 65535f;
                seed = seed * 6364136223846793005L + 1442695040888963407L;
                py[i] = ((seed >>> 40) & 0xffff) / 65535f;
                seed = seed * 6364136223846793005L + 1442695040888963407L;
                vx[i] = ((((seed >>> 40) & 0xffff) / 65535f) - 0.5f) * 0.45f;
                seed = seed * 6364136223846793005L + 1442695040888963407L;
                vy[i] = ((((seed >>> 40) & 0xffff) / 65535f) - 0.5f) * 0.45f;
            }
        }

        /// Registers the benchmark ticker while mounted.
        @Override
        protected void onMount() {
            super.onMount();
            runtime().addTicker(mountScope(), this);
            watchPaint(() -> {
                Theme.from(environment());
                state.benchCount.get();
                if (!state.benchRunning.get()) lastNanos = 0L;
            });
        }

        /// Active only while the benchmark toggle is on.
        @Override
        public boolean isActive() {
            return state.benchRunning.peek();
        }

        /// Steps primitive kinematics and samples rolling FPS without steady-state allocation.
        @Override
        public void tick(long nanos) {
            if (!state.benchRunning.peek()) return;
            if (lastNanos == 0L) {
                lastNanos = nanos;
                return;
            }
            long delta = nanos - lastNanos;
            lastNanos = nanos;
            float dt = (float) Math.clamp(delta * 1e-9, 0d, 0.05d);
            int count = Math.min(MAX_PRIMS, state.benchCount.peek());
            for (int i = 0; i < count; i++) {
                float nx = px[i] + vx[i] * dt;
                float ny = py[i] + vy[i] * dt;
                if (nx < 0.02f || nx > 0.98f) vx[i] = -vx[i];
                if (ny < 0.04f || ny > 0.96f) vy[i] = -vy[i];
                px[i] = Math.clamp(nx, 0.02f, 0.98f);
                py[i] = Math.clamp(ny, 0.04f, 0.96f);
            }
            frames++;
            windowNanos += delta;
            if (windowNanos >= 250_000_000L && frames > 0) {
                int fps = (int) Math.round(frames * 1e9 / windowNanos);
                float ms = (float) (windowNanos * 1e-6 / frames);
                frames = 0;
                windowNanos = 0L;
                runtime().scheduleAfterCommit(() -> {
                    if (isMounted()) {
                        statsOutput.set(state.messages().grBenchStats(fps, ms));
                    }
                });
            }
            runtime().scheduleAfterCommit(() -> {
                if (isMounted() && state.benchRunning.peek()) markDirty(DirtyDomain.PAINT);
            });
        }

        /// Reserves full card width at 180px height matching the vector canvas.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 360f;
            var size = limits.constrain(new Size(w, 180f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Renders N SDF rounded rects and circles directly into the scene canvas.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            float w = area.width();
            float h = area.height();
            if (w <= 0f || h <= 0f) return;
            var p = Theme.from(environment()).palette();
            canvas.fillRect(new Rect(0f, 0f, w, h), Brush.solid(p.surfaceSubtle()));
            int count = Math.min(MAX_PRIMS, state.benchCount.peek());
            for (int i = 0; i < count; i++) {
                float x = px[i] * w;
                float y = py[i] * h;
                var brush = PALETTE[i % PALETTE.length];
                if ((i & 1) == 0) {
                    canvas.fillRoundedRect(RoundedRect.of(x - 4f, y - 4f, 8f, 8f, 2.5f), brush);
                } else {
                    canvas.fillCircle(x, y, 3.8f, brush);
                }
            }
        }
    }

    /// Curated pure-SVG emblem demonstrating CSS `<style>`, linear/radial gradients, `<clipPath>`, and `<use>`.
    private static final String SVG_PRESET_EMBLEM = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 160 160">
              <style>
                .ring { fill: none; stroke: url(#edgeGrad); stroke-width: 6; }
                .petal { fill: url(#coreGrad); opacity: 0.88; }
              </style>
              <defs>
                <linearGradient id="edgeGrad" x1="0" y1="0" x2="1" y2="1">
                  <stop offset="0%" stop-color="#38bdf8"/>
                  <stop offset="50%" stop-color="#6366f1"/>
                  <stop offset="100%" stop-color="#ec4899"/>
                </linearGradient>
                <radialGradient id="coreGrad" cx="0.5" cy="0.35" r="0.65">
                  <stop offset="0%" stop-color="#fde047"/>
                  <stop offset="100%" stop-color="#f97316"/>
                </radialGradient>
                <clipPath id="badgeClip">
                  <circle cx="80" cy="80" r="64"/>
                </clipPath>
                <path id="blade" d="M80 28C96 50 96 68 80 80C64 68 64 50 80 28Z"/>
              </defs>
              <circle cx="80" cy="80" r="66" fill="#0f172a"/>
              <g clip-path="url(#badgeClip)">
                <use href="#blade" class="petal"/>
                <use href="#blade" class="petal" transform="rotate(60 80 80)"/>
                <use href="#blade" class="petal" transform="rotate(120 80 80)"/>
                <use href="#blade" class="petal" transform="rotate(180 80 80)"/>
                <use href="#blade" class="petal" transform="rotate(240 80 80)"/>
                <use href="#blade" class="petal" transform="rotate(300 80 80)"/>
              </g>
              <circle cx="80" cy="80" r="66" class="ring"/>
              <circle cx="80" cy="80" r="14" fill="#f8fafc"/>
            </svg>
            """;

    /// Curated pure-SVG geometric arcs demonstrating exact W3C F.6.5/F.6.6 elliptical arcs and dash arrays.
    private static final String SVG_PRESET_ARCS = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 160 160">
              <rect x="0" y="0" width="160" height="160" rx="16" fill="#111827"/>
              <g transform="translate(80 80)">
                <path d="M-52 0a52 52 0 01104 0a52 52 0 01-104 0Z" fill="none" stroke="#334155" stroke-width="2" stroke-dasharray="6 4"/>
                <path d="M-44 0A44 44 0 0 1 44 0" fill="none" stroke="#38bdf8" stroke-width="6" stroke-linecap="round"/>
                <path d="M0 -44A44 44 0 0 1 44 0" fill="none" stroke="#a855f7" stroke-width="4" stroke-linecap="round" transform="rotate(45)"/>
                <path d="M-28 0a28 18 25 0156 0a28 18 25 01-56 0Z" fill="none" stroke="#34d399" stroke-width="3"/>
                <path d="M-28 0a28 18 -25 0156 0a28 18 -25 01-56 0Z" fill="none" stroke="#fbbf24" stroke-width="3"/>
                <circle cx="0" cy="0" r="7" fill="#f8fafc"/>
              </g>
            </svg>
            """;

    /// Lucide-style SVGO-minified `currentColor` icon specimens.
    private static final String SVG_ICON_SPARK = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
              <path d="M12 2l2.4 7.2L22 12l-7.6 2.8L12 22l-2.4-7.2L2 12l7.6-2.8Z"/>
            </svg>
            """;

    private static final String SVG_ICON_LAYERS = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
              <path d="M12 2L2 7l10 5 10-5-10-5zM2 17l10 5 10-5M2 12l10 5 10-5"/>
            </svg>
            """;

    private static final String SVG_ICON_COMPASS = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
              <circle cx="12" cy="12" r="9"/>
              <path d="M16 8l-2 6-6 2 2-6z"/>
            </svg>
            """;

    private static final String SVG_ICON_PEN = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
              <path d="M12 19l7-7 3 3-7 7-3-3zM18 13l-1.5-7.5L2 2l3.5 14.5L13 18l5-5z"/>
            </svg>
            """;

    /// Builds the interactive Pure-Java SVG Vector Studio card.
    private static WidgetSpec svgStudioCard(GalleryState state, PDFExportOptions pdfOptions) {
        var m = state.messages();
        var preset = Signal.of("emblem");
        var zoom = Signal.of(1.0f);
        var tint = Signal.of(Color.argb8(0xff38bdf8));
        var source = Signal.of(SVG_PRESET_EMBLEM);
        var docSignal = Signal.of(SVGDocument.parse(SVG_PRESET_EMBLEM));
        var statusText = Signal.of(m.grSvgParseOk(Integer.toString(docSignal.peek().nodeCount())));

        var sparkDoc = SVGDocument.parse(SVG_ICON_SPARK);
        var layersDoc = SVGDocument.parse(SVG_ICON_LAYERS);
        var compassDoc = SVGDocument.parse(SVG_ICON_COMPASS);
        var penDoc = SVGDocument.parse(SVG_ICON_PEN);

        java.util.function.Consumer<String> applySource = xml -> {
            source.set(xml);
            try {
                var parsed = SVGDocument.parse(xml);
                docSignal.set(parsed);
                statusText.set(m.grSvgParseOk(Integer.toString(parsed.nodeCount())));
            } catch (SVGException ex) {
                statusText.set(m.grSvgParseError(ex.getMessage() == null ? "error" : ex.getMessage()));
            }
        };

        var presetSelector = SegmentedControl.controlled(List.of(
                SegmentOption.of("emblem", m.grSvgPresetEmblem()),
                SegmentOption.of("arcs", m.grSvgPresetArcs()),
                SegmentOption.of("icons", m.grSvgPresetIcons())),
                preset,
                next -> {
                    preset.set(next);
                    switch (next) {
                        case "arcs" -> applySource.accept(SVG_PRESET_ARCS);
                        case "icons" -> applySource.accept(SVG_ICON_SPARK);
                        default -> applySource.accept(SVG_PRESET_EMBLEM);
                    }
                });

        var zoomSlider = sliderField(state, m.grSvgZoom(), zoom, 0.5f, 8.0f, 0.25f,
                v -> String.format("%.2fx", v));
        var tintPicker = FormField.of(m.grSvgTint(), ColorPicker.controlled(tint, tint::set));

        WidgetSpec preview = () -> new SVGStudioPreview(docSignal, zoom, tint);

        var iconRow = Flex.inline(
                () -> IconButtonWidget.custom(SVGIcons.painter(sparkDoc), "Spark",
                        () -> applySource.accept(SVG_ICON_SPARK)),
                () -> IconButtonWidget.custom(SVGIcons.painter(layersDoc), "Layers",
                        () -> applySource.accept(SVG_ICON_LAYERS)),
                () -> IconButtonWidget.custom(SVGIcons.painter(compassDoc), "Compass",
                        () -> applySource.accept(SVG_ICON_COMPASS)),
                () -> IconButtonWidget.custom(SVGIcons.painter(penDoc), "Pen",
                        () -> applySource.accept(SVG_ICON_PEN)))
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        var editor = TextArea.controlled(source, applySource::accept).rows(8);

        var exportButton = ActionButton.of(m.grSvgExportPdf(), () -> {
            var doc = docSignal.peek();
            var scene = doc.toScene(doc.intrinsicSize(), Color.WHITE,
                    SVGRenderOptions.DEFAULT.withCurrentColor(tint.peek()).withFit(SVGAspectFit.CONTAIN));
            byte[] pdfBytes = PDFDocument.create(PDFMetadata.EMPTY, pdfOptions).addPage(scene)
                    .toByteArray(PDFResources.EMPTY);
            statusText.set(m.grSvgExportDone(Integer.toString(pdfBytes.length)));
        }).variant(ControlVariant.ACCENT).size(ControlSize.S);

        var controls = Flex.inline(presetSelector, iconRow, exportButton)
                .gap(14f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        var bodyRow = AdaptivePair.of(680f,
                Flex.block(preview, zoomSlider, tintPicker)
                        .gap(10f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH),
                Flex.block(
                        FormField.of(m.grSvgSource(), editor),
                        GalleryComponents.boundText(state.theme, statusText::get, 11, 500, false))
                        .gap(8f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH)).gap(16f);

        return GalleryComponents.surfaceCard(
                Flex.block(GalleryComponents.text(state.theme, m.grSvgTitle(), 15f, 600, false), controls, bodyRow)
                        .gap(12f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Zoomable vector preview surface for the SVG Vector Studio card.
    @NotNullByDefault
    private static final class SVGStudioPreview extends Widget implements OverlayPainter {
        /// Active parsed SVG document.
        private final Signal<SVGDocument> docSignal;
        /// Live zoom factor (`0.5` .. `8.0`).
        private final Signal<Float> zoom;
        /// Live `currentColor` tint swatch.
        private final Signal<Color> tint;

        /// Creates a preview bound to reactive SVG document, zoom, and tint signals.
        SVGStudioPreview(Signal<SVGDocument> docSignal, Signal<Float> zoom, Signal<Color> tint) {
            this.docSignal = docSignal;
            this.zoom = zoom;
            this.tint = tint;
        }

        /// Subscribes to preview inputs and active theme palette.
        @Override
        protected void onMount() {
            watchPaint(() -> {
                docSignal.get();
                zoom.get();
                tint.get();
                Theme.from(environment());
            });
        }

        /// Reserves a balanced vector viewport inside the card.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 280f;
            var size = limits.constrain(new Size(w, 220f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Renders the vector SVG clipped to the preview area at the selected zoom level.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            var palette = Theme.from(environment()).palette();
            canvas.fillRect(area, Brush.solid(palette.surfaceSubtle()));
            var doc = docSignal.peek();
            float z = zoom.peek();
            float drawW = 160f * z;
            float drawH = 160f * z;
            var dest = new Rect(area.centerX() - drawW * 0.5f, area.centerY() - drawH * 0.5f, drawW, drawH);
            var opts = SVGRenderOptions.DEFAULT
                    .withCurrentColor(doc.usesCurrentColor() ? tint.peek() : palette.textPrimary())
                    .withFit(SVGAspectFit.CONTAIN);
            canvas.withClip(area, clipped -> doc.paint(clipped, dest, opts));
        }
    }
}
