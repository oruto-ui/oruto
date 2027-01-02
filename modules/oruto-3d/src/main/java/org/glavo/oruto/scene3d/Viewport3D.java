package org.glavo.oruto.scene3d;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.scene3d.animation.AnimationMixer3D;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link Viewport3DWidget}.
@NotNullByDefault
public final class Viewport3D extends AbstractWidgetSpec<Viewport3D> {
    /// Optional static 3D scene.
    private final @Nullable Scene3D staticScene;
    /// Optional reactive 3D scene signal.
    private final @Nullable ReadableSignal<Scene3D> sceneSignal;
    /// Optional orbit camera controller.
    private final @Nullable OrbitCameraController orbitController;
    /// Optional dynamic scene builder driven by orbit camera state.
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

    /// Full immutable constructor.
    private Viewport3D(
            WidgetModifiers modifiers,
            @Nullable Scene3D staticScene,
            @Nullable ReadableSignal<Scene3D> sceneSignal,
            @Nullable OrbitCameraController orbitController,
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
            @Nullable Runnable onAnimationFrame
    ) {
        super(modifiers);
        this.staticScene = staticScene;
        this.sceneSignal = sceneSignal;
        this.orbitController = orbitController;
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
    }

    /// Creates a viewport displaying a static 3D {@code scene}.
    public static Viewport3D of(Scene3D scene) {
        return new Viewport3D(WidgetModifiers.EMPTY, Objects.requireNonNull(scene, "scene"),
                null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a viewport driven by a reactive {@link Scene3D} signal.
    public static Viewport3D controlled(ReadableSignal<Scene3D> scene) {
        return new Viewport3D(WidgetModifiers.EMPTY, null, Objects.requireNonNull(scene, "scene"),
                null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates an interactive orbit viewport backed by {@code controller} and {@code sceneBuilder}.
    public static Viewport3D orbit(OrbitCameraController controller, Function<Camera3D, Scene3D> sceneBuilder) {
        return new Viewport3D(WidgetModifiers.EMPTY, null, null,
                Objects.requireNonNull(controller, "controller"),
                Objects.requireNonNull(sceneBuilder, "sceneBuilder"),
                null, null, null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected Viewport3D withModifiers(WidgetModifiers next) {
        return new Viewport3D(next, staticScene, sceneSignal, orbitController, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame);
    }

    /// Returns a copy toggling interactive orbit dragging.
    public Viewport3D orbitEnabled(boolean enabled) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, sceneBuilder,
                enabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame);
    }

    /// Returns a copy toggling interactive panning.
    public Viewport3D panEnabled(boolean enabled) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, sceneBuilder,
                orbitEnabled, enabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame);
    }

    /// Returns a copy toggling interactive zooming.
    public Viewport3D zoomEnabled(boolean enabled) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, sceneBuilder,
                orbitEnabled, panEnabled, enabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame);
    }

    /// Returns a copy toggling direct gamepad camera controls while focused.
    public Viewport3D gamepadOrbitEnabled(boolean enabled) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, enabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame);
    }

    /// Returns a copy preferring hardware GPU 3D rendering when available.
    public Viewport3D preferHardwareGPU(boolean enabled) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, enabled, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame);
    }

    /// Returns a copy overriding the backing render scale factor.
    public Viewport3D renderScaleFactor(float scale) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, scale,
                pointerLockOnOrbit, onPick, onCameraChanged, animationMixer, onAnimationFrame);
    }

    /// Returns a copy opting into relative pointer lock while orbiting.
    public Viewport3D pointerLockOnOrbit(boolean enabled) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                enabled, onPick, onCameraChanged, animationMixer, onAnimationFrame);
    }

    /// Returns a copy registering a ray-picking listener.
    public Viewport3D onPick(@Nullable Consumer<@Nullable PickHit3D> listener) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, listener, onCameraChanged, animationMixer, onAnimationFrame);
    }

    /// Returns a copy registering a camera-change listener.
    public Viewport3D onCameraChanged(@Nullable Runnable listener) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, listener, animationMixer, onAnimationFrame);
    }

    /// Returns a copy attaching an {@link AnimationMixer3D} driving scene-graph animations on demand.
    public Viewport3D animationMixer(@Nullable AnimationMixer3D mixer) {
        return animationMixer(mixer, null);
    }

    /// Returns a copy attaching an {@link AnimationMixer3D} with an optional post-commit frame listener.
    public Viewport3D animationMixer(@Nullable AnimationMixer3D mixer, @Nullable Runnable onFrameEvaluated) {
        return new Viewport3D(modifiers, staticScene, sceneSignal, orbitController, sceneBuilder,
                orbitEnabled, panEnabled, zoomEnabled, gamepadOrbitEnabled, preferHardwareGPU, renderScaleFactor,
                pointerLockOnOrbit, onPick, onCameraChanged, mixer, onFrameEvaluated);
    }

    @Override
    protected Widget createWidget() {
        Viewport3DWidget view;
        if (orbitController != null) {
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
        return view;
    }
}
