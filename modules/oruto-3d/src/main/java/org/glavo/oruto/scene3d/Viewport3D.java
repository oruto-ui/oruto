package org.glavo.oruto.scene3d;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.scene3d.animation.AnimationMixer3D;
import org.glavo.oruto.scene3d.gizmo.TransformGizmo3D;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link Viewport3DWidget}.
@NotNullByDefault
public final class Viewport3D extends AbstractWidgetSpec<Viewport3D> {
    /// Optional static 3D scene.
    private final @Nullable Scene3D staticScene;
    /// Optional reactive 3D scene signal.
    private final @Nullable ReadableSignal<Scene3D> sceneSignal;
    /// Optional legacy orbit camera controller.
    private final @Nullable OrbitCameraController orbitController;
    /// Optional damped camera controller.
    private final @Nullable CameraControls3D cameraControls;
    /// Optional dynamic scene builder driven by camera controller state.
    private final @Nullable Function<Camera3D, Scene3D> sceneBuilder;
    /// Optional orbit enable toggle.
    private final @Nullable Boolean orbitEnabled;
    /// Optional pan enable toggle.
    private final @Nullable Boolean panEnabled;
    /// Optional zoom enable toggle.
    private final @Nullable Boolean zoomEnabled;
    /// Optional gamepad orbit enable toggle.
    private final @Nullable Boolean gamepadOrbitEnabled;
    /// Optional hardware GPU preference toggle.
    private final @Nullable Boolean preferHardwareGPU;
    /// Optional explicit render scale factor.
    private final @Nullable Float renderScaleFactor;
    /// Optional pointer-lock orbit flag.
    private final @Nullable Boolean pointerLockOnOrbit;
    /// Optional ray-pick listener.
    private final @Nullable Consumer<@Nullable PickHit3D> onPick;
    /// Optional camera change listener.
    private final @Nullable Runnable onCameraChanged;
    /// Optional animation mixer driving scene-graph animation.
    private final @Nullable AnimationMixer3D animationMixer;
    /// Optional post-commit animation frame callback.
    private final @Nullable Runnable onAnimationFrame;
    /// Optional static annotation list.
    private final @Nullable @Unmodifiable List<Annotation3D> staticAnnotations;
    /// Optional reactive annotation list signal.
    private final @Nullable ReadableSignal<@Unmodifiable List<Annotation3D>> annotationsSignal;
    /// Optional interactive transform gizmo.
    private final @Nullable TransformGizmo3D gizmo;
    /// Optional ViewCube3D corner overlay visibility toggle.
    private final @Nullable Boolean showViewCube;
    /// Optional infinite reference ground grid.
    private final @Nullable InfiniteGrid3D infiniteGrid;
    /// Optional viewport inspection shading mode.
    private final @Nullable Viewport3DShadingMode shadingMode;
    /// Optional shared thumbnail atlas for PiP tile rendering.
    private final @Nullable Thumbnail3DAtlas sharedAtlas;

    /// Full immutable constructor.
    private Viewport3D(
            WidgetModifiers modifiers,
            @Nullable Scene3D staticScene,
            @Nullable ReadableSignal<Scene3D> sceneSignal,
            @Nullable OrbitCameraController orbitController,
            @Nullable CameraControls3D cameraControls,
            @Nullable Function<Camera3D, Scene3D> sceneBuilder,
            @Nullable Boolean orbitEnabled,
            @Nullable Boolean panEnabled,
            @Nullable Boolean zoomEnabled,
            @Nullable Boolean gamepadOrbitEnabled,
            @Nullable Boolean preferHardwareGPU,
            @Nullable Float renderScaleFactor,
            @Nullable Boolean pointerLockOnOrbit,
            @Nullable Consumer<@Nullable PickHit3D> onPick,
            @Nullable Runnable onCameraChanged,
            @Nullable AnimationMixer3D animationMixer,
            @Nullable Runnable onAnimationFrame,
            @Nullable @Unmodifiable List<Annotation3D> staticAnnotations,
            @Nullable ReadableSignal<@Unmodifiable List<Annotation3D>> annotationsSignal,
            @Nullable TransformGizmo3D gizmo,
            @Nullable Boolean showViewCube,
            @Nullable InfiniteGrid3D infiniteGrid,
            @Nullable Viewport3DShadingMode shadingMode,
            @Nullable Thumbnail3DAtlas sharedAtlas
    ) {
        super(modifiers);
        this.staticScene = staticScene;
        this.sceneSignal = sceneSignal;
        this.orbitController = orbitController;
        this.cameraControls = cameraControls;
        this.sceneBuilder = sceneBuilder;
        this.orbitEnabled = orbitEnabled;
        this.panEnabled = panEnabled;
        this.zoomEnabled = zoomEnabled;
        this.gamepadOrbitEnabled = gamepadOrbitEnabled;
        this.preferHardwareGPU = preferHardwareGPU;
        this.renderScaleFactor = renderScaleFactor;
        this.pointerLockOnOrbit = pointerLockOnOrbit;
        this.onPick = onPick;
        this.onCameraChanged = onCameraChanged;
        this.animationMixer = animationMixer;
        this.onAnimationFrame = onAnimationFrame;
        this.staticAnnotations = staticAnnotations;
        this.annotationsSignal = annotationsSignal;
        this.gizmo = gizmo;
        this.showViewCube = showViewCube;
        this.infiniteGrid = infiniteGrid;
        this.shadingMode = shadingMode;
        this.sharedAtlas = sharedAtlas;
    }

    /// Creates a viewport displaying a static 3D {@code scene}.
    public static Viewport3D of(Scene3D scene) {
        return new Viewport3D(WidgetModifiers.EMPTY, Objects.requireNonNull(scene, "scene"),
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null);
    }

    /// Creates a viewport driven by a reactive {@link Scene3D} signal.
    public static Viewport3D controlled(ReadableSignal<Scene3D> scene) {
        return new Viewport3D(WidgetModifiers.EMPTY, null, Objects.requireNonNull(scene, "scene"),
                null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null);
    }

    /// Creates an interactive orbit viewport backed by {@code controller} and {@code sceneBuilder}.
    public static Viewport3D orbit(OrbitCameraController controller, Function<Camera3D, Scene3D> sceneBuilder) {
        return new Viewport3D(WidgetModifiers.EMPTY, null, null,
                Objects.requireNonNull(controller, "controller"),
                null,
                Objects.requireNonNull(sceneBuilder, "sceneBuilder"),
                null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null);
    }

    /// Creates an interactive viewport backed by damped {@link CameraControls3D} and {@code sceneBuilder}.
    public static Viewport3D controls(CameraControls3D controls, Function<Camera3D, Scene3D> sceneBuilder) {
        return new Viewport3D(WidgetModifiers.EMPTY, null, null,
                null,
                Objects.requireNonNull(controls, "controls"),
                Objects.requireNonNull(sceneBuilder, "sceneBuilder"),
                null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected Viewport3D withModifiers(WidgetModifiers next) {
        return new Viewport3D(next, staticScene, sceneSignal, orbitController, cameraControls, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame,
                staticAnnotations, annotationsSignal, gizmo, showViewCube, infiniteGrid, shadingMode, sharedAtlas);
    }

    /// Returns a copy toggling interactive orbit dragging.
    public Viewport3D orbitEnabled(boolean enabled) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, cameraControls, sceneBuilder,
                enabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame,
                staticAnnotations, annotationsSignal, gizmo, showViewCube, infiniteGrid, shadingMode, sharedAtlas);
    }

    /// Returns a copy toggling interactive panning.
    public Viewport3D panEnabled(boolean enabled) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, cameraControls, sceneBuilder,
                orbitEnabled, enabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame,
                staticAnnotations, annotationsSignal, gizmo, showViewCube, infiniteGrid, shadingMode, sharedAtlas);
    }

    /// Returns a copy toggling interactive zooming.
    public Viewport3D zoomEnabled(boolean enabled) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, cameraControls, sceneBuilder,
                orbitEnabled, panEnabled, enabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame,
                staticAnnotations, annotationsSignal, gizmo, showViewCube, infiniteGrid, shadingMode, sharedAtlas);
    }

    /// Returns a copy toggling direct gamepad camera controls while focused.
    public Viewport3D gamepadOrbitEnabled(boolean enabled) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, cameraControls, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, enabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame,
                staticAnnotations, annotationsSignal, gizmo, showViewCube, infiniteGrid, shadingMode, sharedAtlas);
    }

    /// Returns a copy preferring hardware GPU 3D rendering when available.
    public Viewport3D preferHardwareGPU(boolean enabled) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, cameraControls, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, enabled, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame,
                staticAnnotations, annotationsSignal, gizmo, showViewCube, infiniteGrid, shadingMode, sharedAtlas);
    }

    /// Returns a copy overriding the backing render scale factor.
    public Viewport3D renderScaleFactor(float scale) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, cameraControls, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, scale,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame,
                staticAnnotations, annotationsSignal, gizmo, showViewCube, infiniteGrid, shadingMode, sharedAtlas);
    }

    /// Returns a copy opting into relative pointer lock while orbiting.
    public Viewport3D pointerLockOnOrbit(boolean enabled) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, cameraControls, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                enabled, onPick, onCameraChanged, animationMixer, onAnimationFrame,
                staticAnnotations, annotationsSignal, gizmo, showViewCube, infiniteGrid, shadingMode, sharedAtlas);
    }

    /// Returns a copy registering a ray-picking listener.
    public Viewport3D onPick(@Nullable Consumer<@Nullable PickHit3D> listener) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, cameraControls, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, listener, onCameraChanged, animationMixer, onAnimationFrame,
                staticAnnotations, annotationsSignal, gizmo, showViewCube, infiniteGrid, shadingMode, sharedAtlas);
    }

    /// Returns a copy registering a camera-change listener.
    public Viewport3D onCameraChanged(@Nullable Runnable listener) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, cameraControls, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, listener, animationMixer, onAnimationFrame,
                staticAnnotations, annotationsSignal, gizmo, showViewCube, infiniteGrid, shadingMode, sharedAtlas);
    }

    /// Returns a copy attaching an {@link AnimationMixer3D} driving scene-graph animations on demand.
    public Viewport3D animationMixer(@Nullable AnimationMixer3D mixer) {
        return animationMixer(mixer, null);
    }

    /// Returns a copy attaching an {@link AnimationMixer3D} with an optional post-commit frame listener.
    public Viewport3D animationMixer(@Nullable AnimationMixer3D mixer, @Nullable Runnable onFrameEvaluated) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, cameraControls, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, mixer, onFrameEvaluated,
                staticAnnotations, annotationsSignal, gizmo, showViewCube, infiniteGrid, shadingMode, sharedAtlas);
    }

    /// Returns a copy binding a static list of 3D-anchored 2D {@link Annotation3D} overlay widgets.
    public Viewport3D annotations(@Unmodifiable List<Annotation3D> annotations) {
        Objects.requireNonNull(annotations, "annotations");
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, cameraControls, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame,
                List.copyOf(annotations), null, gizmo, showViewCube, infiniteGrid, shadingMode, sharedAtlas);
    }

    /// Returns a copy binding a reactive signal of 3D-anchored 2D {@link Annotation3D} overlay widgets.
    public Viewport3D annotations(ReadableSignal<@Unmodifiable List<Annotation3D>> annotations) {
        Objects.requireNonNull(annotations, "annotations");
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, cameraControls, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame,
                null, annotations, gizmo, showViewCube, infiniteGrid, shadingMode, sharedAtlas);
    }

    /// Returns a copy attaching an interactive {@link TransformGizmo3D} rendered in a depth-cleared overlay pass.
    public Viewport3D gizmo(@Nullable TransformGizmo3D gizmo) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, cameraControls, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame,
                staticAnnotations, annotationsSignal, gizmo, showViewCube, infiniteGrid, shadingMode, sharedAtlas);
    }

    /// Returns a copy toggling the managed {@code 88×88 dp} {@link ViewCube3D} overlay.
    public Viewport3D showViewCube(boolean show) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, cameraControls, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame,
                staticAnnotations, annotationsSignal, gizmo, show, infiniteGrid, shadingMode, sharedAtlas);
    }

    /// Returns a copy configuring the anti-aliased {@link InfiniteGrid3D} reference ground plane.
    public Viewport3D infiniteGrid(@Nullable InfiniteGrid3D grid) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, cameraControls, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame,
                staticAnnotations, annotationsSignal, gizmo, showViewCube, grid, shadingMode, sharedAtlas);
    }

    /// Returns a copy configuring the viewport inspection {@link Viewport3DShadingMode}.
    public Viewport3D shadingMode(Viewport3DShadingMode mode) {
        Objects.requireNonNull(mode, "mode");
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, cameraControls, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame,
                staticAnnotations, annotationsSignal, gizmo, showViewCube, infiniteGrid, mode, sharedAtlas);
    }

    /// Returns a copy opting into shared {@link Thumbnail3DAtlas} PiP tile rendering.
    public Viewport3D sharedAtlas(@Nullable Thumbnail3DAtlas atlas) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, cameraControls, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame,
                staticAnnotations, annotationsSignal, gizmo, showViewCube, infiniteGrid, shadingMode, atlas);
    }

    @Override
    protected Widget createWidget() {
        Viewport3DWidget view;
        if (cameraControls != null) {
            view = Viewport3DWidget.controls(cameraControls, Objects.requireNonNull(sceneBuilder));
        } else if (orbitController != null) {
            view = Viewport3DWidget.orbit(orbitController, Objects.requireNonNull(sceneBuilder));
        } else if (sceneSignal != null) {
            view = Viewport3DWidget.controlled(sceneSignal);
        } else {
            view = Viewport3DWidget.of(Objects.requireNonNull(staticScene));
        }
        if (orbitEnabled != null) view.orbitEnabled(orbitEnabled);
        if (panEnabled != null) view.panEnabled(panEnabled);
        if (zoomEnabled != null) view.zoomEnabled(zoomEnabled);
        if (gamepadOrbitEnabled != null) view.gamepadOrbitEnabled(gamepadOrbitEnabled);
        if (preferHardwareGPU != null) view.preferHardwareGPU(preferHardwareGPU);
        if (renderScaleFactor != null) view.renderScaleFactor(renderScaleFactor);
        if (pointerLockOnOrbit != null) view.pointerLockOnOrbit(pointerLockOnOrbit);
        if (onPick != null) view.onPick(onPick);
        if (onCameraChanged != null) view.onCameraChanged(onCameraChanged);
        if (animationMixer != null) view.animationMixer(animationMixer, onAnimationFrame);
        if (annotationsSignal != null) view.annotations(annotationsSignal);
        else if (staticAnnotations != null) view.annotations(staticAnnotations);
        if (gizmo != null) view.gizmo(gizmo);
        if (showViewCube != null) view.showViewCube(showViewCube);
        if (infiniteGrid != null) view.infiniteGrid(infiniteGrid);
        if (shadingMode != null) view.shadingMode(shadingMode);
        if (sharedAtlas != null) view.sharedAtlas(sharedAtlas);
        return view;
    }
}
