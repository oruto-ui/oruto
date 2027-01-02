package org.glavo.oruto.scene3d.tests;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.scene3d.AnchorGravity;
import org.glavo.oruto.scene3d.Annotation3D;
import org.glavo.oruto.scene3d.CameraControls3D;
import org.glavo.oruto.scene3d.CameraPreset;
import org.glavo.oruto.scene3d.Group3D;
import org.glavo.oruto.scene3d.InfiniteGrid3D;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.Material3D;
import org.glavo.oruto.scene3d.MeshNode3D;
import org.glavo.oruto.scene3d.Node3D;
import org.glavo.oruto.scene3d.PerspectiveCamera;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.ViewCube3DWidget;
import org.glavo.oruto.scene3d.Viewport3DWidget;
import org.glavo.oruto.scene3d.gizmo.GizmoMode;
import org.glavo.oruto.scene3d.gizmo.TransformGizmo3D;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Transform3D;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Primitives3D;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit and integration tests covering {@link Annotation3D} projection, behind-camera hiding,
/// BVH depth occlusion, interactive pointer clicks on anchored 2D widgets, and zero child relayout on orbit.
@NotNullByDefault
final class Viewport3DAnnotationTest {
    /// Fixed-size interactive button widget counting final layout measurements and pointer clicks.
    @NotNullByDefault
    private static final class ProbeButton extends Widget {
        /// Fixed logical width.
        private final float width;
        /// Fixed logical height.
        private final float height;
        /// Number of times {@link #measure(LayoutContext, BoxConstraints)} executed.
        final AtomicInteger measureCalls = new AtomicInteger();
        /// Number of times a primary pointer press hit this button.
        final AtomicInteger clicks = new AtomicInteger();

        /// Creates a fixed-size probe button.
        ProbeButton(float width, float height) {
            this.width = width;
            this.height = height;
            onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.DOWN) {
                    clicks.incrementAndGet();
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            });
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            measureCalls.incrementAndGet();
            Size s = constraints.constrain(new Size(width, height));
            return LayoutMetrics.of(s.width(), s.height());
        }

        @Override
        public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
            return switch (kind) {
                case MIN_INLINE, MAX_INLINE -> width;
                case MIN_BLOCK, MAX_BLOCK -> height;
            };
        }

        /// Wraps this button instance as a {@link org.glavo.oruto.core.component.WidgetSpec}.
        ProbeButtonSpec spec() {
            return new ProbeButtonSpec(WidgetModifiers.EMPTY, this);
        }
    }

    /// Minimal {@link org.glavo.oruto.core.component.WidgetSpec} returning a specific {@link ProbeButton} instance.
    @NotNullByDefault
    private static final class ProbeButtonSpec extends AbstractWidgetSpec<ProbeButtonSpec> {
        /// Target button widget.
        private final ProbeButton button;

        /// Creates a spec returning {@code button}.
        ProbeButtonSpec(WidgetModifiers modifiers, ProbeButton button) {
            super(modifiers);
            this.button = button;
        }

        @Override
        protected ProbeButtonSpec withModifiers(WidgetModifiers next) {
            return new ProbeButtonSpec(next, button);
        }

        @Override
        protected Widget createWidget() {
            return button;
        }
    }

    /// Creates a standard test scene with a box at {@code (0, 0, 0)} and camera at {@code (0, 0, 6)}.
    private static Scene3D boxScene() {
        PerspectiveCamera cam = new PerspectiveCamera(
                new Vec3(0f, 0f, 6f), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(45.0), 0.1f, 50f);
        Node3D box = Node3D.of(
                "center-box",
                Primitives3D.box(2f, 2f, 2f, Color.srgb(0.8f, 0.3f, 0.2f)),
                Material3D.DEFAULT_LIT,
                Mat4.translation(0f, 0f, 0f));
        return new Scene3D(cam, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of(box));
    }

    /// Verifies 3D-to-2D projection accuracy for center, offset world coordinates, and node-anchored offsets.
    @Test
    void projectionAccuracyAndNodeAnchoring() {
        PerspectiveCamera cam = new PerspectiveCamera(
                new Vec3(0f, 0f, 6f), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(45.0), 0.1f, 50f);
        Node3D box = Node3D.of(
                "target-node",
                Primitives3D.box(1f, 1f, 1f, Color.WHITE),
                Material3D.DEFAULT_LIT,
                Mat4.translation(1.0f, 0.5f, 0f));
        Scene3D scene = new Scene3D(cam, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of(box));

        Annotation3D center = Annotation3D.of("origin", Vec3.ZERO, new ProbeButton(40f, 20f).spec());
        var pCenter = Annotation3D.project(center, scene, 400f, 200f);
        assertTrue(pCenter.visible());
        assertFalse(pCenter.occluded());
        assertEquals(200f, pCenter.x(), 1e-2f);
        assertEquals(100f, pCenter.y(), 1e-2f);

        Annotation3D right = Annotation3D.of("right", new Vec3(1f, 0.5f, 0f), new ProbeButton(40f, 20f).spec());
        var pRight = Annotation3D.project(right, scene, 400f, 200f);
        assertTrue(pRight.visible());
        assertTrue(pRight.x() > 200f, "Positive X should project right of center");
        assertTrue(pRight.y() < 100f, "Positive Y should project above center in Y-down screen space");

        // Node-anchored annotation with local offset (0, 0, 0) must match world point (1, 0.5, 0).
        Annotation3D nodeAnchored = Annotation3D.anchoredToNode(
                "node-pin", "target-node", Vec3.ZERO, new ProbeButton(40f, 20f).spec());
        var pNode = Annotation3D.project(nodeAnchored, scene, 400f, 200f);
        assertTrue(pNode.visible());
        assertEquals(pRight.x(), pNode.x(), 1e-3f);
        assertEquals(pRight.y(), pNode.y(), 1e-3f);
    }

    /// Verifies behind-camera and out-of-range annotations hide cleanly.
    @Test
    void behindCameraAndMaxDistanceHideAnnotation() {
        Scene3D scene = boxScene();
        Annotation3D behind = Annotation3D.of("behind", new Vec3(0f, 0f, 10f), new ProbeButton(40f, 20f).spec());
        var pBehind = Annotation3D.project(behind, scene, 400f, 200f);
        assertFalse(pBehind.visible());

        Annotation3D tooFar = Annotation3D.builder("far", new ProbeButton(40f, 20f).spec())
                .worldPosition(Vec3.ZERO)
                .maxVisibleDistance(4f)
                .build();
        var pFar = Annotation3D.project(tooFar, scene, 400f, 200f);
        assertFalse(pFar.visible());
    }

    /// Verifies BVH depth occlusion hides an annotation behind an opaque box while keeping an unoccluded one visible.
    @Test
    void depthOcclusionHidesBehindOpaqueBox() {
        Scene3D scene = boxScene();

        Annotation3D occluded = Annotation3D.builder("behind-box", new ProbeButton(40f, 20f).spec())
                .worldPosition(new Vec3(0f, 0f, -3f))
                .occludeByDepth(true)
                .build();
        var pOcc = Annotation3D.project(occluded, scene, 400f, 200f);
        assertFalse(pOcc.visible(), "Annotation behind opaque box must be hidden");
        assertTrue(pOcc.occluded(), "Annotation behind opaque box must report occluded=true");

        Annotation3D front = Annotation3D.builder("front-of-box", new ProbeButton(40f, 20f).spec())
                .worldPosition(new Vec3(0f, 0f, 2.5f))
                .occludeByDepth(true)
                .build();
        var pFront = Annotation3D.project(front, scene, 400f, 200f);
        assertTrue(pFront.visible(), "Annotation in front of opaque box must stay visible");
        assertFalse(pFront.occluded());
    }

    /// Verifies an anchored 2D button receives real pointer clicks at its projected 2D position
    /// and orbiting the camera moves it via placement-only updates with ZERO child relayouts.
    @Test
    void anchoredButtonReceivesClickAndOrbitsWithZeroChildRelayout() {
        var controls = new CameraControls3D(Vec3.ZERO, 6f, 0f, 0f, 45f).damping(false);
        var button = new ProbeButton(60f, 28f);
        var annotation = Annotation3D.builder("callout", button.spec())
                .worldPosition(new Vec3(0f, 0f, 0f))
                .gravity(AnchorGravity.CENTER)
                .build();
        var viewport = Viewport3DWidget.controls(controls, cam -> new Scene3D(
                        cam, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of()))
                .preferHardwareGPU(false)
                .annotations(List.of(annotation));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(400f, 300f), 1f, Color.WHITE);
            ui.mount(viewport);
            ui.commitFrame(0);
            // Commit once more if placement updated after initial natural measurement.
            ui.commitFrame(16_666_667L);

            int layoutCountAfterMount = button.measureCalls.get();
            assertTrue(layoutCountAfterMount >= 1, "Anchored widget must be laid out once initially");

            // Origin projects directly to (200, 150) at azimuth=0, elevation=0.
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    200f, 150f, 1, ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.UP,
                    200f, 150f, 1, ui.surfaceGeneration(), ui.commitVersion()));
            assertEquals(1, button.clicks.get(), "Click at projected 2D coordinates must fire anchored button");

            // Orbit camera so origin remains centered? Better: pan target right so world (0,0,0) shifts on screen!
            controls.target(new Vec3(1.0f, 0f, 0f));
            viewport.invalidateScene();
            ui.commitFrame(33_333_334L);

            assertEquals(layoutCountAfterMount, button.measureCalls.get(),
                    "Camera movement must NOT trigger relayout on anchored annotation widgets");

            // Verify the button moved to the new projected coordinates and still receives clicks there.
            var movedProj = Annotation3D.project(annotation, viewport.currentScene(), 400f, 300f);
            assertTrue(movedProj.visible());
            assertTrue(movedProj.x() < 170f, "Expected projected X to shift left after panning target right: " + movedProj.x());

            ui.inputDispatcher().dispatch(new PointerEvent(2, PointerKind.MOUSE, PointerAction.DOWN,
                    movedProj.x(), movedProj.y(), 1, ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(2, PointerKind.MOUSE, PointerAction.UP,
                    movedProj.x(), movedProj.y(), 1, ui.surfaceGeneration(), ui.commitVersion()));
            assertEquals(2, button.clicks.get(), "Click at updated projected 2D coordinates must fire moved button");
        }
    }

    /// Scans the cube widget bounds to find an interior point hitting {@code target}.
    private static float @Nullable [] findFacePoint(ViewCube3DWidget cube, CameraPreset target, float size) {
        for (int y = 2; y < (int) size - 2; y += 2) {
            for (int x = 2; x < (int) size - 2; x += 2) {
                if (cube.hitTestFace(x, y, size) == target) {
                    return new float[] {x, y};
                }
            }
        }
        return null;
    }

    /// Advances commit frames until all active tickers settle to zero or the frame budget is exhausted.
    private static long settleFrames(UIRuntime ui, long startNanos) {
        long timeNanos = startNanos;
        for (int i = 0; i < 180; i++) {
            ui.commitFrame(timeNanos);
            timeNanos += 16_666_667L;
            if (ui.activeTickers() == 0 && !ui.hasPendingWork()) {
                break;
            }
        }
        return timeNanos;
    }

    /// Regression test reproducing the damped CameraControls3D + Annotation3D + ViewCube + InfiniteGrid + Gizmo
    /// gallery scenario to verify zero CommitPhaseViolationException across orbit drag, wheel zoom, and ViewCube click.
    @Test
    void dampedOrbitWheelAndViewCubeWithAnnotationsNeverViolateCommitPhase() {
        var controls = new CameraControls3D(new Vec3(0f, 0.5f, 0f), 6.5f, 0.35f, 0.25f, 45f)
                .damping(true)
                .dampingFactor(0.18f);
        var gizmo = new TransformGizmo3D()
                .mode(GizmoMode.TRANSLATE)
                .targetTransform(Transform3D.IDENTITY);
        var cameraChanges = Signal.of(0);
        var occButton = new ProbeButton(48f, 24f);
        var freeButton = new ProbeButton(52f, 24f);

        var occAnnotation = Annotation3D.builder("anchor-occ", occButton.spec())
                .anchoredToNode("anchor-node", new Vec3(0f, 0.45f, 0f))
                .gravity(AnchorGravity.BOTTOM_CENTER)
                .occludeByDepth(true)
                .build();
        var freeAnnotation = Annotation3D.builder("anchor-free", freeButton.spec())
                .anchoredToNode("center-box", new Vec3(0f, 0.9f, 0f))
                .gravity(AnchorGravity.BOTTOM_CENTER)
                .occludeByDepth(false)
                .build();

        var centerBox = MeshNode3D.of(
                "center-box",
                Primitives3D.box(1.4f, 1.4f, 1.4f, Color.srgb(0.7f, 0.35f, 0.25f)),
                Material3D.DEFAULT_LIT,
                Transform3D.ofTranslation(new Vec3(0f, 0.5f, 0f)));
        var anchorNode = MeshNode3D.of(
                "anchor-node",
                Primitives3D.box(0.5f, 0.5f, 0.5f, Color.srgb(0.25f, 0.65f, 0.85f)),
                Material3D.DEFAULT_LIT,
                Transform3D.ofTranslation(new Vec3(1.4f, 0.5f, 0.3f)));
        var rootGroup = Group3D.of("root", Transform3D.IDENTITY, List.of(centerBox, anchorNode));

        var viewport = Viewport3DWidget.controls(controls, cam ->
                        Scene3D.ofGraph(cam, LightRig3D.STUDIO_DEFAULT, Color.BLACK, rootGroup))
                .preferHardwareGPU(false)
                .showViewCube(true)
                .infiniteGrid(InfiniteGrid3D.DEFAULT)
                .gizmo(gizmo)
                .annotations(List.of(occAnnotation, freeAnnotation))
                .onCameraChanged(() -> cameraChanges.set(cameraChanges.peek() + 1));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(480f, 320f), 1f, Color.WHITE);
            ui.mount(viewport);
            long t = settleFrames(ui, 0L);

            int occMeasures = occButton.measureCalls.get();
            int freeMeasures = freeButton.measureCalls.get();
            assertTrue(occMeasures >= 1 && freeMeasures >= 1);

            Widget occSlot = viewport.children().get(1);
            float initialTx = occSlot.presented(StyleKey.TRANSLATE_X);
            float initialTy = occSlot.presented(StyleKey.TRANSLATE_Y);

            // 1) Pointer drag (orbit) with damped CameraControls3D.
            int changesBeforeDrag = cameraChanges.peek();
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    180f, 160f, 1, ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.MOVE,
                    260f, 205f, 1, ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.UP,
                    260f, 205f, 1, ui.surfaceGeneration(), ui.commitVersion()));
            t = settleFrames(ui, t);

            assertTrue(cameraChanges.peek() > changesBeforeDrag, "onCameraChanged listener must fire safely");
            assertEquals(0, ui.activeTickers(), "Active tickers must settle to 0 after damped orbit");
            assertFalse(viewport.isCameraTickerActive());
            assertEquals(occMeasures, occButton.measureCalls.get(), "Orbit must not relayout occluded annotation");
            assertEquals(freeMeasures, freeButton.measureCalls.get(), "Orbit must not relayout free annotation");

            float afterDragTx = occSlot.presented(StyleKey.TRANSLATE_X);
            float afterDragTy = occSlot.presented(StyleKey.TRANSLATE_Y);
            assertTrue(Math.abs(afterDragTx - initialTx) > 1f || Math.abs(afterDragTy - initialTy) > 1f,
                    "Anchored annotation translation must update after orbit");

            // 2) Wheel zoom with damped CameraControls3D.
            int changesBeforeZoom = cameraChanges.peek();
            ui.inputDispatcher().dispatch(new PointerEvent(
                    2, PointerKind.MOUSE, StylusTool.NONE, PointerAction.SCROLL,
                    200f, 160f, 0f, 0f, -1f, false, 0, 0, 0,
                    t, ui.surfaceGeneration(), ui.commitVersion()));
            t = settleFrames(ui, t);

            assertTrue(cameraChanges.peek() > changesBeforeZoom, "onCameraChanged listener must fire after wheel zoom");
            assertEquals(0, ui.activeTickers(), "Active tickers must settle to 0 after damped wheel zoom");
            assertEquals(occMeasures, occButton.measureCalls.get(), "Zoom must not relayout occluded annotation");
            assertEquals(freeMeasures, freeButton.measureCalls.get(), "Zoom must not relayout free annotation");

            // 3) Managed ViewCube3DWidget face click.
            ViewCube3DWidget cube = viewport.children().stream()
                    .filter(ViewCube3DWidget.class::isInstance)
                    .map(ViewCube3DWidget.class::cast)
                    .findFirst()
                    .orElseThrow();
            float cubeSize = cube.sizeDp();
            float cubeOriginX = 480f - cubeSize - 12f;
            float cubeOriginY = 12f;
            float[] pt = findFacePoint(cube, CameraPreset.TOP, cubeSize);
            assertNotNull(pt, "TOP face should be visible for ViewCube click");

            int changesBeforeCube = cameraChanges.peek();
            ui.inputDispatcher().dispatch(new PointerEvent(3, PointerKind.MOUSE, PointerAction.DOWN,
                    cubeOriginX + pt[0], cubeOriginY + pt[1], 1, ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(3, PointerKind.MOUSE, PointerAction.UP,
                    cubeOriginX + pt[0], cubeOriginY + pt[1], 1, ui.surfaceGeneration(), ui.commitVersion()));
            t = settleFrames(ui, t);

            assertTrue(cameraChanges.peek() > changesBeforeCube, "onCameraChanged listener must fire after ViewCube click");
            assertEquals(0, ui.activeTickers(), "Active tickers must settle to 0 after ViewCube transition");
            assertEquals(CameraPreset.TOP.elevationRad(), controls.elevationRad(), 1e-3f);
            assertEquals(occMeasures, occButton.measureCalls.get(), "ViewCube click must not relayout occluded annotation");
            assertEquals(freeMeasures, freeButton.measureCalls.get(), "ViewCube click must not relayout free annotation");

            // Verify final settled annotation placement matches projection mathematically.
            var finalProj = Annotation3D.project(occAnnotation, viewport.currentScene(), 480f, 320f);
            if (finalProj.visible()) {
                assertEquals(finalProj.x() - 48f * 0.5f, occSlot.presented(StyleKey.TRANSLATE_X), 0.1f);
                assertEquals(finalProj.y() - 24f, occSlot.presented(StyleKey.TRANSLATE_Y), 0.1f);
            }
        }
    }

    /// Regression test verifying reactive Signal<List<Annotation3D>> updates and ActivityMode HIDDEN -> VISIBLE
    /// transitions with damped CameraControls3D never throw CommitPhaseViolationException.
    @Test
    void reactiveAnnotationsSignalAndActivityReactivationNeverViolateCommitPhase() {
        var controls = new CameraControls3D(Vec3.ZERO, 6f, 0f, 0f, 45f)
                .damping(true)
                .dampingFactor(0.18f);
        var mode = Signal.of(ActivityMode.VISIBLE);
        var cameraChanges = Signal.of(0);

        var firstBtn = new ProbeButton(44f, 22f);
        var secondBtn = new ProbeButton(44f, 22f);
        var ann1 = Annotation3D.builder("ann-1", firstBtn.spec())
                .worldPosition(new Vec3(0f, 0f, 0f))
                .gravity(AnchorGravity.CENTER)
                .build();
        var ann2 = Annotation3D.builder("ann-2", secondBtn.spec())
                .worldPosition(new Vec3(1.2f, 0.3f, 0f))
                .gravity(AnchorGravity.CENTER)
                .build();
        Signal<@Unmodifiable List<Annotation3D>> annotationsSig = Signal.of(List.of(ann1));

        var viewport = Viewport3DWidget.controls(controls, cam ->
                        new Scene3D(cam, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of()))
                .preferHardwareGPU(false)
                .showViewCube(true)
                .annotations(annotationsSig)
                .onCameraChanged(() -> cameraChanges.set(cameraChanges.peek() + 1));
        var activity = ActivityWidget.of(mode, viewport);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(400f, 300f), 1f, Color.WHITE);
            ui.mount(activity);
            long t = settleFrames(ui, 0L);

            assertEquals(1, viewport.annotations().size());
            assertEquals(0, ui.activeTickers());

            // 1) Mutate reactive annotation list signal while mounted (topology change: 1 -> 2 annotations).
            annotationsSig.set(List.of(ann1, ann2));
            t = settleFrames(ui, t);

            assertEquals(2, viewport.annotations().size());
            assertTrue(secondBtn.measureCalls.get() >= 1, "Added annotation widget must be mounted and laid out");

            // 2) Mutate existing annotation descriptor without topology change (same id, moved position).
            var ann2Moved = Annotation3D.builder("ann-2", secondBtn.spec())
                    .worldPosition(new Vec3(-1.2f, 0.3f, 0f))
                    .gravity(AnchorGravity.CENTER)
                    .build();
            annotationsSig.set(List.of(ann1, ann2Moved));
            t = settleFrames(ui, t);

            Widget secondSlot = viewport.children().get(2);
            var movedProj = Annotation3D.project(ann2Moved, viewport.currentScene(), 400f, 300f);
            assertTrue(movedProj.visible());
            assertEquals(movedProj.x() - 22f, secondSlot.presented(StyleKey.TRANSLATE_X), 0.1f);
            assertEquals(movedProj.y() - 11f, secondSlot.presented(StyleKey.TRANSLATE_Y), 0.1f);

            // 3) Hide with active damped camera motion, then restore with reduced motion so onActivate snaps immediately.
            controls.animateToView(CameraPreset.ISOMETRIC, false);
            mode.set(ActivityMode.HIDDEN);
            t = settleFrames(ui, t);
            assertEquals(0, ui.activeTickers(), "Hidden viewport must have 0 active tickers");

            int changesBeforeSnap = cameraChanges.peek();
            ui.updateEnvironment(Environment.empty().with(Environment.REDUCED_MOTION, true));
            mode.set(ActivityMode.VISIBLE);
            t = settleFrames(ui, t);

            assertTrue(cameraChanges.peek() > changesBeforeSnap, "onActivate snap must safely notify camera listener");
            assertFalse(controls.hasActiveMotion(), "Reduced motion reactivation must snap camera immediately");
            assertEquals(0, ui.activeTickers());
            assertEquals(CameraPreset.ISOMETRIC.azimuthRad(), controls.azimuthRad(), 1e-3f);

            // 4) Repeat HIDDEN -> VISIBLE with animations enabled while damped motion is active.
            ui.updateEnvironment(Environment.empty().with(Environment.REDUCED_MOTION, false));
            controls.animateToView(CameraPreset.FRONT, false);
            mode.set(ActivityMode.HIDDEN);
            t = settleFrames(ui, t);
            assertEquals(0, ui.activeTickers());

            mode.set(ActivityMode.VISIBLE);
            t = settleFrames(ui, t);
            assertEquals(0, ui.activeTickers(), "Reactivated damped motion must converge to 0 active tickers");
            assertEquals(CameraPreset.FRONT.azimuthRad(), controls.azimuthRad(), 1e-3f);
        }
    }
}
