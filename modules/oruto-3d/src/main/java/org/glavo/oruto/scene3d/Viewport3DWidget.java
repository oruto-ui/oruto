package org.glavo.oruto.scene3d;

import java.lang.foreign.MemorySegment;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.MountGuard;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.ContentClipHost;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.focus.FocusedValues;
import org.glavo.oruto.core.focus.GamepadHint;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.ClickSequenceTracker;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.GamepadAxisEvent;
import org.glavo.oruto.core.input.GamepadButtonEvent;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerCaptureMode;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.input.ScaleGestureRecognizer;
import org.glavo.oruto.core.input.ScaleUpdateEvent;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ClipShape;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.RectClip;
import org.glavo.oruto.scene3d.animation.AnimationMixer3D;
import org.glavo.oruto.scene3d.gizmo.GizmoAxis;
import org.glavo.oruto.scene3d.gizmo.TransformGizmo3D;
import org.glavo.oruto.scene3d.math.Ray;
import org.glavo.oruto.spi.controller.GamepadAxis;
import org.glavo.oruto.spi.controller.GamepadButton;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.spi.external.External3DProducer;
import org.glavo.oruto.spi.external.ExternalPixelFrame;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.gpu.GPUCommandEncoder;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.gpu.RenderGraphStats;
import org.glavo.oruto.spi.surface.CursorShape;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Interactive 3D viewport container widget with zero-readback hardware Z-buffer composition via
/// {@link ExternalSurfaceChannel}, automatic pure-Java {@link Software3DRasterizer} fallback, managed
/// 3D-anchored 2D {@link Annotation3D} widgets, interactive {@link TransformGizmo3D} overlay pass,
/// {@link ViewCube3D} corner orientation gizmo, damped {@link CameraControls3D}, {@link InfiniteGrid3D},
/// {@link Viewport3DShadingMode}, and shared {@link Thumbnail3DAtlas} PiP mode.
///
/// Stationary viewports register zero tickers and submit new revisions only when scene, camera, dimensions,
/// or rendering options actually change.
@NotNullByDefault
public final class Viewport3DWidget extends ContainerWidget implements OverlayPainter, ContentClipHost {
    /// Default grab cursor feedback for orbitable viewports.
    private static final StyleSheet DEFAULT_STYLE = new StyleBuilder().cursor(CursorShape.GRAB).build();
    /// Maximum pointer movement in logical pixels considered a click rather than a drag.
    private static final float CLICK_THRESHOLD_DP = 4f;
    /// Upper bound on per-tick delta time (seconds) to prevent large jumps after pauses or hitches.
    private static final float MAX_ANIMATION_DT_SECONDS = 0.1f;
    /// Default fixed frame step used on the very first damped camera tick.
    private static final float FIRST_CAMERA_DT_SECONDS = 1f / 60f;
    /// Corner inset in logical pixels for the managed {@link ViewCube3D} overlay.
    private static final float VIEW_CUBE_INSET_DP = 12f;
    /// Off-screen translation applied to hidden annotation slots so they never intercept pointer hits.
    private static final float HIDDEN_ANNOTATION_OFFSET = -1_000_000f;
    /// Sub-pixel translation tolerance suppressing redundant paint frames from projection float noise.
    private static final float PLACEMENT_EPSILON = 0.005f;
    /// Default fly-mode movement step per key press in world units.
    private static final float FLY_KEY_STEP = 0.45f;

    /// External surface mailbox owned for the active mount cycle (recreated on remount after close).
    private ExternalSurfaceChannel channel = new ExternalSurfaceChannel();
    /// Whether {@link #channel} was closed by {@link #onUnmount()}.
    private boolean channelClosed;
    /// Optional legacy orbit camera controller backing interactive navigation.
    private final @Nullable OrbitCameraController orbitController;
    /// Optional damped camera controller backing orbit, fly, preset, and projection transitions.
    private final @Nullable CameraControls3D cameraControls;
    /// Optional reactive scene source for controlled/static modes.
    private final @Nullable ReadableSignal<Scene3D> sceneSignal;
    /// Static scene snapshot when neither signal nor camera builder is supplied.
    private final @Nullable Scene3D staticScene;
    /// Dynamic scene builder invoked with the active camera controller's latest camera.
    private final @Nullable Function<Camera3D, Scene3D> sceneBuilder;
    /// Lazy software Z-buffer rasterizer used for CPU fallback and forced software mode.
    private final Software3DRasterizer software = new Software3DRasterizer();
    /// Lock guarding {@link #software} when accessed lazily from a render thread.
    private final Object softwareLock = new Object();
    /// Current hardware 3D producer bound to the latest published scene and options.
    private final Producer3D producer = new Producer3D();

    /// Unregistration callback returned by {@link WindowHostSession#registerExternalSurface}.
    private @Nullable Runnable removeChannel;
    /// Interactive orbit enable toggle.
    private boolean orbitEnabled;
    /// Interactive pan enable toggle.
    private boolean panEnabled = true;
    /// Interactive zoom enable toggle.
    private boolean zoomEnabled = true;
    /// Enables focused dual-stick and trigger camera manipulation.
    private boolean gamepadOrbitEnabled = true;
    /// When true, publishes hardware 3D frames with lazy software fallback; when false, forces software rasterization.
    private boolean preferHardwareGpu = true;
    /// Optional explicit render scale override ({@code NaN} uses inherited {@link Environment#RENDER_SCALE}).
    private float explicitScale = Float.NaN;
    /// Optional ray-pick listener invoked on primary non-drag clicks.
    private @Nullable Consumer<@Nullable PickHit3D> pickListener;
    /// Optional listener notified whenever interactive input or reset mutates the camera.
    private @Nullable Runnable cameraChangeListener;
    /// Optional keyframe animation mixer driving hierarchical scene graph poses and skinning.
    private @Nullable AnimationMixer3D animationMixer;
    /// Optional callback invoked after commit when an animation tick advances the scene.
    private @Nullable Runnable onAnimationFrame;
    /// Optional interactive transform gizmo rendered in a depth-cleared overlay pass.
    private @Nullable TransformGizmo3D gizmo;
    /// Optional anti-aliased infinite ground-plane grid configuration.
    private @Nullable InfiniteGrid3D infiniteGrid;
    /// Active viewport inspection shading mode.
    private Viewport3DShadingMode shadingMode = Viewport3DShadingMode.SHADED;
    /// Optional shared thumbnail atlas for PiP tile rendering.
    private @Nullable Thumbnail3DAtlas sharedAtlas;
    /// Allocated tile slot inside {@link #sharedAtlas} for the active mount cycle.
    private Thumbnail3DAtlas.@Nullable Tile atlasTile;
    /// Whether an orientation {@link ViewCube3D} overlay is managed in the top-right corner.
    private boolean showViewCube;

    /// Static annotation list when no reactive signal is bound.
    private @Unmodifiable List<Annotation3D> staticAnnotations = List.of();
    /// Optional reactive annotation list signal.
    private @Nullable ReadableSignal<@Unmodifiable List<Annotation3D>> annotationsSignal;
    /// Latest reconciled annotation descriptors.
    private @Unmodifiable List<Annotation3D> currentAnnotations = List.of();
    /// Mounted annotation slot wrappers keyed by {@link Annotation3D#id()} for widget reuse.
    private final Map<String, AnnotationSlot> annotationSlots = new LinkedHashMap<>();
    /// Dedicated background surface layer painting the 3D scene behind managed overlay children.
    private @Nullable SurfaceLayer surfaceLayer;
    /// Managed corner {@link ViewCube3DWidget} widget when {@link #showViewCube} and {@link #cameraControls} are active.
    private @Nullable ViewCube3DWidget managedViewCube;
    /// Latest laid-out viewport dimensions used for 3D-to-2D annotation projection.
    private float lastLayoutWidth = Float.NaN;
    /// Latest laid-out viewport height used for 3D-to-2D annotation projection and gizmo scaling.
    private float lastLayoutHeight = Float.NaN;
    /// Whether a post-commit annotation projection update is already queued for this mount.
    private boolean annotationProjectionSyncScheduled;
    /// Whether a post-commit camera change listener notification is already queued for this mount.
    private boolean cameraNotifyScheduled;
    /// Whether a post-commit annotation list reconciliation is already queued for this mount.
    private boolean annotationReconcileScheduled;
    /// Whether a post-commit paint invalidation is already queued for this mount.
    private boolean paintInvalidationScheduled;
    /// Latest deferred annotation descriptor list waiting for post-commit reconciliation.
    private @Nullable @Unmodifiable List<Annotation3D> pendingAnnotations;

    /// Single on-demand frame ticker active strictly while animated, visible, and motion is enabled.
    private final AnimationTicker animationTicker = new AnimationTicker();
    /// Whether {@link #animationTicker} has been registered on the current mount scope.
    private boolean animationTickerRegistered;
    /// Single on-demand frame ticker active strictly while {@link #cameraControls} has damped motion.
    private final CameraTicker cameraTicker = new CameraTicker();
    /// Whether {@link #cameraTicker} has been registered on the current mount scope.
    private boolean cameraTickerRegistered;
    /// Listener installed on {@link #animationMixer} to react immediately to play/pause/stop calls.
    private final Runnable mixerStateListener = this::onMixerStateChanged;

    /// Revision counter bumped whenever camera orbit/pan/zoom/reset/gizmo mutates internal state.
    private long cameraVersion;
    /// Revision counter bumped whenever animation state advances or changes.
    private long animationVersion;
    /// Revision counter bumped whenever shading/grid/gizmo options change.
    private long optionsVersion;
    /// Last scene snapshot evaluated by {@link #watchPaint} or {@link #paintSurface}.
    private @Nullable Scene3D currentScene;
    /// Cached base scene corresponding to {@link #cachedAnimatedScene}.
    private @Nullable Scene3D cachedAnimatedBase;
    /// Cached mixer-evaluated scene reused while neither base scene nor animation version changed.
    private @Nullable Scene3D cachedAnimatedScene;
    /// Animation version stored in {@link #cachedAnimatedScene}.
    private long cachedAnimationVersion = -1L;
    /// True when {@link #watchPaint} already evaluated {@link #sceneBuilder} for the upcoming paint.
    private boolean watchedSceneReady;
    /// Last submitted scene reference for change detection.
    private @Nullable Scene3D lastSubmittedScene;
    /// Last submitted physical width.
    private int lastWidth;
    /// Last submitted physical height.
    private int lastHeight;
    /// Last submitted hardware preference.
    private boolean lastPreferGpu = true;
    /// Last submitted camera version.
    private long lastCameraVersion = -1L;
    /// Last submitted options version.
    private long lastOptionsVersion = -1L;
    /// Last submitted rendering options snapshot.
    private RenderOptions3D lastSubmittedOptions = RenderOptions3D.DEFAULT;
    /// Last submitted shared atlas instance.
    private @Nullable Thumbnail3DAtlas lastSubmittedAtlas;

    /// Captured drag pointer identifier, or {@code -1} when idle.
    private int dragPointer = -1;
    /// True while the active pointer capture drags {@link #gizmo} instead of camera controls.
    private boolean draggingGizmo;
    /// True when the active drag pans instead of orbiting.
    private boolean dragPan;
    /// True once pointer motion exceeds {@value #CLICK_THRESHOLD_DP}.
    private boolean dragMoved;
    /// Pointer coordinates at drag start.
    private float downX, downY;
    /// Pointer coordinates from the previous move sample.
    private float lastX, lastY;
    /// Consecutive clicks on this surface.
    private final ClickSequenceTracker clicks = new ClickSequenceTracker(Duration.ofMillis(350), 6f, 16f);

    /// Opt-in unbounded mouse navigation.
    private boolean lockOnOrbit;
    /// Only release a lock requested by this viewport.
    private @Nullable WindowHostSession lockedSession;

    /// Internal constructor unifying static, controlled, orbit, and damped camera-controls modes.
    private Viewport3DWidget(
            @Nullable Scene3D staticScene,
            @Nullable ReadableSignal<Scene3D> sceneSignal,
            @Nullable OrbitCameraController orbitController,
            @Nullable CameraControls3D cameraControls,
            @Nullable Function<Camera3D, Scene3D> sceneBuilder
    ) {
        this.staticScene = staticScene;
        this.sceneSignal = sceneSignal;
        this.orbitController = orbitController;
        this.cameraControls = cameraControls;
        this.sceneBuilder = sceneBuilder;
        this.orbitEnabled = orbitController != null || cameraControls != null;
        focusable(true);
        if (hasCameraController()) {
            addGestureRecognizer(ScaleGestureRecognizer.builder()
                    .pointerFilter(e -> e.kind() == PointerKind.TOUCH)
                    .canStart(e -> zoomEnabled || panEnabled || orbitEnabled)
                    .onStart(e -> clicks.reset())
                    .onUpdate(this::transformCamera).build());
        }
        onPointer(EventPhase.AT_TARGET, this::handlePointer);
        onKey(EventPhase.AT_TARGET, this::handleKey);
        onGamepadAxis(EventPhase.AT_TARGET, this::handleGamepadAxis);
        onGamepadButton(EventPhase.AT_TARGET, this::handleGamepadButton);
        focusedValue(FocusedValues.GAMEPAD_HINTS, List.of(
                GamepadHint.of(GamepadButton.LEFT_STICK, "Reset View"),
                GamepadHint.of(GamepadAxis.LEFT_TRIGGER, "Zoom Out"),
                GamepadHint.of(GamepadAxis.RIGHT_TRIGGER, "Zoom In"),
                GamepadHint.of(UINavigationAction.CANCEL, "Back")));
    }

    /// Creates a viewport displaying a static {@link Scene3D}.
    public static Viewport3DWidget of(Scene3D scene) {
        return new Viewport3DWidget(Objects.requireNonNull(scene), null, null, null, null);
    }

    /// Creates a viewport reactively tracking a {@link ReadableSignal} of {@link Scene3D}.
    public static Viewport3DWidget controlled(ReadableSignal<Scene3D> scene) {
        return new Viewport3DWidget(null, Objects.requireNonNull(scene), null, null, null);
    }

    /// Creates an interactive orbitable viewport rebuilt from {@code controller.camera()} on demand.
    public static Viewport3DWidget orbit(OrbitCameraController controller, Function<Camera3D, Scene3D> sceneBuilder) {
        return new Viewport3DWidget(null, null,
                Objects.requireNonNull(controller), null, Objects.requireNonNull(sceneBuilder));
    }

    /// Creates an interactive viewport driven by damped {@link CameraControls3D} and {@code sceneBuilder}.
    public static Viewport3DWidget controls(CameraControls3D controls, Function<Camera3D, Scene3D> sceneBuilder) {
        return new Viewport3DWidget(null, null,
                null, Objects.requireNonNull(controls), Objects.requireNonNull(sceneBuilder));
    }

    /// Returns whether either {@link #cameraControls} or {@link #orbitController} is attached.
    private boolean hasCameraController() {
        return cameraControls != null || orbitController != null;
    }

    /// Supplies grab cursor feedback.
    @Override
    protected StyleSheet defaultStyle() {
        return DEFAULT_STYLE;
    }

    /// Clips managed annotation overlays and the corner {@link ViewCube3D} cleanly to viewport bounds.
    @Override
    public @Nullable ClipShape resolveContentClip(Rect worldBounds, float scale) {
        return new RectClip(worldBounds);
    }

    /// Enables or disables left-drag orbiting.
    public Viewport3DWidget orbitEnabled(boolean value) {
        checkMutation();
        this.orbitEnabled = value;
        return this;
    }

    /// Enables or disables right-drag and Shift+left-drag panning.
    public Viewport3DWidget panEnabled(boolean value) {
        checkMutation();
        this.panEnabled = value;
        return this;
    }

    /// Enables or disables scroll-wheel and keyboard zoom.
    public Viewport3DWidget zoomEnabled(boolean value) {
        checkMutation();
        this.zoomEnabled = value;
        return this;
    }

    /// Enables or disables direct dual-stick and trigger gamepad camera controls while focused.
    public Viewport3DWidget gamepadOrbitEnabled(boolean value) {
        checkMutation();
        this.gamepadOrbitEnabled = value;
        return this;
    }

    /// Returns whether direct gamepad camera controls are enabled.
    public boolean gamepadOrbitEnabled() {
        return gamepadOrbitEnabled;
    }

    /// Selects hardware GPU 3D composition (with lazy software fallback) or forces pure-Java software Z-buffer rasterization.
    public Viewport3DWidget preferHardwareGPU(boolean value) {
        checkMutation();
        if (this.preferHardwareGpu != value) {
            this.preferHardwareGpu = value;
            if (isMounted()) markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Returns whether hardware GPU 3D rendering is preferred.
    public boolean preferHardwareGPU() {
        return preferHardwareGpu;
    }

    /// Overrides the physical render scale factor (clamped to {@code [1, 2]}).
    public Viewport3DWidget renderScaleFactor(float scale) {
        checkMutation();
        if (!Float.isFinite(scale) || scale <= 0f) {
            throw new IllegalArgumentException("Invalid render scale factor: " + scale);
        }
        this.explicitScale = Math.clamp(scale, 1f, 2f);
        if (isMounted()) markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Registers a listener invoked on primary non-drag clicks with the ray-pick result (or {@code null} on miss).
    public Viewport3DWidget onPick(@Nullable Consumer<@Nullable PickHit3D> listener) {
        checkMutation();
        this.pickListener = listener;
        return this;
    }

    /// Registers a listener notified whenever interactive gestures, keys, or {@link #resetView()} mutate the camera.
    public Viewport3DWidget onCameraChanged(@Nullable Runnable listener) {
        checkMutation();
        this.cameraChangeListener = listener;
        return this;
    }

    /// Attaches a static list of 3D-anchored 2D overlay annotations reconciled by {@link Annotation3D#id()}.
    public Viewport3DWidget annotations(@Unmodifiable List<Annotation3D> annotations) {
        checkMutation();
        Objects.requireNonNull(annotations, "annotations");
        this.annotationsSignal = null;
        this.pendingAnnotations = null;
        this.staticAnnotations = List.copyOf(annotations);
        reconcileAnnotations(this.staticAnnotations);
        return this;
    }

    /// Attaches a reactive signal of 3D-anchored 2D overlay annotations reconciled by {@link Annotation3D#id()}.
    public Viewport3DWidget annotations(ReadableSignal<@Unmodifiable List<Annotation3D>> annotations) {
        checkMutation();
        this.annotationsSignal = Objects.requireNonNull(annotations, "annotations");
        this.pendingAnnotations = null;
        this.staticAnnotations = List.of();
        reconcileAnnotations(List.copyOf(annotations.peek()));
        return this;
    }

    /// Returns the currently active immutable list of annotations.
    public @Unmodifiable List<Annotation3D> annotations() {
        return currentAnnotations;
    }

    /// Attaches or clears an interactive {@link TransformGizmo3D} rendered in a depth-cleared overlay pass.
    public Viewport3DWidget gizmo(@Nullable TransformGizmo3D gizmo) {
        checkMutation();
        if (this.gizmo != gizmo) {
            this.gizmo = gizmo;
            this.draggingGizmo = false;
            this.optionsVersion++;
            if (isMounted()) markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Returns the attached {@link TransformGizmo3D}, or {@code null}.
    public @Nullable TransformGizmo3D gizmo() {
        return gizmo;
    }

    /// Shows or hides the managed {@code 88×88 dp} {@link ViewCube3D} overlay when {@link #cameraControls()} is present.
    public Viewport3DWidget showViewCube(boolean show) {
        checkMutation();
        if (this.showViewCube != show) {
            this.showViewCube = show;
            reconcileManagedChildren();
        }
        return this;
    }

    /// Returns whether the managed {@link ViewCube3D} overlay is enabled.
    public boolean showViewCube() {
        return showViewCube;
    }

    /// Attaches or clears the anti-aliased infinite ground-plane reference grid.
    public Viewport3DWidget infiniteGrid(@Nullable InfiniteGrid3D grid) {
        checkMutation();
        if (!Objects.equals(this.infiniteGrid, grid)) {
            this.infiniteGrid = grid;
            this.optionsVersion++;
            if (isMounted()) markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Returns the configured {@link InfiniteGrid3D}, or {@code null}.
    public @Nullable InfiniteGrid3D infiniteGrid() {
        return infiniteGrid;
    }

    /// Selects the viewport surface inspection shading mode.
    public Viewport3DWidget shadingMode(Viewport3DShadingMode mode) {
        checkMutation();
        Objects.requireNonNull(mode, "mode");
        if (this.shadingMode != mode) {
            this.shadingMode = mode;
            this.optionsVersion++;
            if (isMounted()) markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Returns the active {@link Viewport3DShadingMode}.
    public Viewport3DShadingMode shadingMode() {
        return shadingMode;
    }

    /// Attaches or clears a shared {@link Thumbnail3DAtlas} for PiP tile rendering.
    public Viewport3DWidget sharedAtlas(@Nullable Thumbnail3DAtlas atlas) {
        checkMutation();
        if (this.sharedAtlas != atlas) {
            releaseAtlasTile();
            this.sharedAtlas = atlas;
            this.lastSubmittedAtlas = null;
            if (isMounted() && atlas != null) {
                atlasTile = atlas.allocateTile();
            }
            if (isMounted()) markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Returns the attached {@link Thumbnail3DAtlas}, or {@code null}.
    public @Nullable Thumbnail3DAtlas sharedAtlas() {
        return sharedAtlas;
    }

    /// Returns the allocated tile inside {@link #sharedAtlas()}, or {@code null} when unmounted or unset.
    public Thumbnail3DAtlas.@Nullable Tile atlasTile() {
        return atlasTile;
    }

    /// Attaches or clears an {@link AnimationMixer3D} driving scene-graph animation with zero idle cost.
    public Viewport3DWidget animationMixer(@Nullable AnimationMixer3D mixer) {
        return animationMixer(mixer, null);
    }

    /// Attaches or clears an {@link AnimationMixer3D} with an optional post-commit frame notification callback.
    public Viewport3DWidget animationMixer(@Nullable AnimationMixer3D mixer, @Nullable Runnable onFrameEvaluated) {
        checkMutation();
        @Nullable AnimationMixer3D previous = this.animationMixer;
        if (previous != null && previous != mixer) {
            previous.setStateChangeListener(null);
        }
        this.animationMixer = mixer;
        this.onAnimationFrame = onFrameEvaluated;
        this.cachedAnimatedBase = null;
        this.cachedAnimatedScene = null;
        this.cachedAnimationVersion = -1L;
        this.animationVersion++;
        this.animationTicker.resetClock();
        if (isMounted()) {
            if (mixer != null) {
                mixer.setStateChangeListener(mixerStateListener);
                ensureAnimationTickerRegistered();
                if (shouldAnimate()) {
                    runtime().notifyTickerActive();
                }
            }
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Returns the attached {@link AnimationMixer3D}, or {@code null} when static.
    public @Nullable AnimationMixer3D animationMixer() {
        return animationMixer;
    }

    /// Reports whether the animation {@link FrameTicker} is actively requesting frames.
    public boolean isAnimationTickerActive() {
        return animationTickerRegistered && isMounted() && animationTicker.isActive();
    }

    /// Reports whether the damped {@link CameraControls3D} {@link FrameTicker} is actively requesting frames.
    public boolean isCameraTickerActive() {
        return cameraTickerRegistered && isMounted() && cameraTicker.isActive();
    }

    /// Enables relative orbit and pan while dragging with a mouse.
    public Viewport3DWidget pointerLockOnOrbit(boolean enabled) {
        checkMutation();
        lockOnOrbit = enabled;
        if (!enabled) releaseOrbitLock();
        return this;
    }

    /// Resets the attached camera controller, if present, and requests a repaint.
    public void resetView() {
        clicks.reset();
        if (cameraControls != null) {
            cameraControls.reset();
            onCameraControlsMutated();
            return;
        }
        if (orbitController == null) return;
        orbitController.reset();
        cameraChanged();
    }

    /// Marks the scene dirty after external mutations to the camera controller, gizmo, or dynamic scene inputs.
    public void invalidateScene() {
        cameraVersion++;
        watchedSceneReady = false;
        if (cameraControls != null && isMounted()) {
            if (!animationsEnabled() && cameraControls.hasActiveMotion()) {
                cameraControls.step(0f);
                cameraTicker.resetClock();
            } else if (shouldRunCameraTicker()) {
                ensureCameraTickerRegistered();
                runtime().notifyTickerActive();
            }
        }
        if (!annotationSlots.isEmpty() && isMounted()) {
            requestAnnotationProjectionSync();
        }
        if (isMounted()) requestPaintInvalidation();
    }

    /// Returns the attached legacy {@link OrbitCameraController}, or {@code null}.
    public @Nullable OrbitCameraController orbitController() {
        return orbitController;
    }

    /// Returns the attached damped {@link CameraControls3D}, or {@code null}.
    public @Nullable CameraControls3D cameraControls() {
        return cameraControls;
    }

    /// Exposes the underlying external surface mailbox (for diagnostics and tests).
    public ExternalSurfaceChannel surfaceChannel() {
        return channel;
    }

    /// Returns the most recent 3D {@link RenderGraphStats} recorded by the hardware GPU renderer,
    /// or {@code null} when no hardware 3D frame has rendered yet.
    public @Nullable RenderGraphStats lastRenderGraphStats() {
        return producer.lastRenderGraphStats();
    }

    /// Evaluates and returns the active {@link Scene3D} snapshot.
    public Scene3D currentScene() {
        return evaluateScene();
    }

    /// Renders the active scene through the pure-Java software Z-buffer into packed {@code 0xRRGGBBAA} pixels.
    public int[] renderSoftwareSnapshot(int width, int height) {
        Scene3D scene = currentScene();
        RenderOptions3D options = buildRenderOptions(scene, effectiveViewportHeight(height));
        synchronized (softwareLock) {
            return software.render(scene, width, height, options);
        }
    }

    /// Registers the external surface with the enclosing {@link WindowHostSession} and watches reactive inputs.
    @Override
    protected void onMount() {
        super.onMount();
        if (channelClosed) {
            channel = new ExternalSurfaceChannel();
            channelClosed = false;
            lastSubmittedScene = null;
            lastWidth = 0;
            lastHeight = 0;
            lastCameraVersion = -1L;
            lastOptionsVersion = -1L;
        }
        if (sharedAtlas != null && atlasTile == null) {
            atlasTile = sharedAtlas.allocateTile();
        }
        @Nullable var session = environment().get(WindowHostSession.CURRENT);
        if (session != null) {
            removeChannel = session.registerExternalSurface(channel);
        }
        if (sceneSignal != null) {
            watchPaint(() -> {
                sceneSignal.get();
                if (!annotationSlots.isEmpty()) {
                    requestAnnotationProjectionSync();
                }
            });
        } else if (sceneBuilder != null && hasCameraController()) {
            watchPaint(() -> {
                cameraVersion++;
                currentScene = sceneBuilder.apply(activeCamera());
                watchedSceneReady = true;
                if (!annotationSlots.isEmpty()) {
                    requestAnnotationProjectionSync();
                }
            });
        }
        if (annotationsSignal != null) {
            ReadableSignal<@Unmodifiable List<Annotation3D>> sig = annotationsSignal;
            watchLayout(() -> {
                @Unmodifiable List<Annotation3D> next = List.copyOf(sig.get());
                if (!next.equals(currentAnnotations)) {
                    requestAnnotationReconcile(next);
                } else {
                    pendingAnnotations = null;
                }
            });
        }
        @Nullable AnimationMixer3D mixer = animationMixer;
        if (mixer != null) {
            mixer.setStateChangeListener(mixerStateListener);
            ensureAnimationTickerRegistered();
        }
        if (cameraControls != null) {
            ensureCameraTickerRegistered();
            if (!animationsEnabled() && cameraControls.hasActiveMotion()) {
                cameraControls.step(0f);
            } else if (shouldRunCameraTicker()) {
                runtime().notifyTickerActive();
            }
        }
    }

    /// Resumes ticker scheduling when returning from {@code ActivityMode.HIDDEN}.
    @Override
    protected void onActivate(EffectScope activeScope) {
        super.onActivate(activeScope);
        animationTicker.resetClock();
        cameraTicker.resetClock();
        if (animationMixer != null) {
            ensureAnimationTickerRegistered();
            if (shouldAnimate()) {
                runtime().notifyTickerActive();
            }
        }
        if (cameraControls != null) {
            ensureCameraTickerRegistered();
            if (!animationsEnabled() && cameraControls.hasActiveMotion()) {
                cameraControls.step(0f);
                cameraVersion++;
                watchedSceneReady = false;
                requestCameraChangedNotification();
                requestAnnotationProjectionSync();
                requestPaintInvalidation();
            } else if (shouldRunCameraTicker()) {
                runtime().notifyTickerActive();
            }
        }
    }

    /// Clears tick timestamps when hibernating so resuming does not spike {@code deltaSeconds}.
    @Override
    protected void onDeactivate() {
        animationTicker.resetClock();
        cameraTicker.resetClock();
        super.onDeactivate();
    }

    /// Unregisters the external surface channel before closing it and releases any shared atlas tile.
    @Override
    protected void onUnmount() {
        @Nullable AnimationMixer3D mixer = animationMixer;
        if (mixer != null) {
            mixer.setStateChangeListener(null);
        }
        animationTickerRegistered = false;
        animationTicker.resetClock();
        cameraTickerRegistered = false;
        cameraTicker.resetClock();
        annotationProjectionSyncScheduled = false;
        cameraNotifyScheduled = false;
        annotationReconcileScheduled = false;
        paintInvalidationScheduled = false;
        pendingAnnotations = null;
        cachedAnimatedBase = null;
        cachedAnimatedScene = null;
        cachedAnimationVersion = -1L;
        releaseOrbitLock();
        releaseAtlasTile();
        clicks.reset();
        if (dragPointer >= 0) {
            runtime().inputDispatcher().releasePointerCapture(dragPointer);
            dragPointer = -1;
            dragMoved = false;
            draggingGizmo = false;
        }
        if (removeChannel != null) {
            removeChannel.run();
            removeChannel = null;
        }
        lastSubmittedScene = null;
        lastWidth = 0;
        lastHeight = 0;
        lastSubmittedAtlas = null;
        channel.close();
        channelClosed = true;
        super.onUnmount();
    }

    /// Requests a balanced 3D viewport extent and lays out optional managed overlay children.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 480f;
        Size size = limits.constrain(new Size(w, 300f));
        float outW = size.width();
        float outH = size.height();
        boolean sizeChanged = lastLayoutWidth != outW || lastLayoutHeight != outH;
        boolean anySlotResized = false;

        if (surfaceLayer != null) {
            cx.layout(surfaceLayer, BoxConstraints.tight(new Size(outW, outH)));
            cx.place(surfaceLayer, 0f, 0f);
        }
        BoxConstraints loose = BoxConstraints.loose(new Size(Math.max(0f, outW), Math.max(0f, outH)));
        for (AnnotationSlot slot : annotationSlots.values()) {
            LayoutMetrics m = cx.layout(slot, loose);
            if (slot.measuredW != m.width() || slot.measuredH != m.height() || !slot.projectionApplied) {
                slot.measuredW = m.width();
                slot.measuredH = m.height();
                anySlotResized = true;
            }
            cx.place(slot, 0f, 0f);
        }
        if (managedViewCube != null) {
            float cubeSize = managedViewCube.sizeDp();
            LayoutMetrics cm = cx.layout(managedViewCube, BoxConstraints.loose(new Size(cubeSize, cubeSize)));
            float cxPos = Math.max(0f, outW - cm.width() - VIEW_CUBE_INSET_DP);
            cx.place(managedViewCube, cxPos, VIEW_CUBE_INSET_DP);
        }

        lastLayoutWidth = outW;
        lastLayoutHeight = outH;
        if (!annotationSlots.isEmpty() && (sizeChanged || anySlotResized) && isMounted()) {
            requestAnnotationProjectionSync();
        }
        return LayoutMetrics.of(outW, outH);
    }

    /// Reports stable intrinsic dimensions matching {@link #measure}.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        return inline != cx.writingMode().isVertical() ? 480f : 300f;
    }

    /// Paints the 3D external surface directly when no managed overlay children are active;
    /// otherwise {@link #surfaceLayer} paints the 3D surface strictly behind all overlay children.
    @Override
    public void paintOverlay(Canvas canvas, Rect area) {
        if (surfaceLayer == null) {
            paintSurface(canvas, area);
        }
    }

    /// Publishes an updated 3D frame only when scene, camera, pixel size, or rendering options changed.
    private void paintSurface(Canvas canvas, Rect area) {
        if (area.width() <= 0f || area.height() <= 0f) return;
        float scale = Float.isNaN(explicitScale)
                ? Math.clamp(environment().get(Environment.RENDER_SCALE), 1f, 2f)
                : explicitScale;
        int physW = Math.max(1, Math.round(area.width() * scale));
        int physH = Math.max(1, Math.round(area.height() * scale));

        long rev = ensureSurfaceReady(physW, physH, area.height());
        if (rev > 0L) {
            canvas.drawExternalSurface(channel.viewId(), rev, area, ImageSampling.LINEAR, 1f);
        }
    }

    /// Ensures the external surface holds a frame for the active scene at {@code (width, height)} without replacing
    /// the real hardware {@link External3DProducer}. Returns the published revision.
    public long ensureSurfaceReady(int width, int height) {
        return ensureSurfaceReady(width, height, effectiveViewportHeight(height));
    }

    /// Internal surface synchronization accepting logical viewport height for screen-size-invariant gizmo scaling.
    private long ensureSurfaceReady(int width, int height, float viewportHeightDp) {
        int physW = Math.max(1, width);
        int physH = Math.max(1, height);
        Scene3D scene = evaluateScene();
        RenderOptions3D options = buildRenderOptions(scene, viewportHeightDp);

        @Nullable Thumbnail3DAtlas atlas = sharedAtlas;
        Thumbnail3DAtlas.@Nullable Tile tile = atlasTile;
        if (atlas != null && tile != null && !tile.isClosed()) {
            tile.setScene(scene);
            boolean atlasChanged = channel.viewRevision() == 0L
                    || lastSubmittedAtlas != atlas
                    || tile.isDirty()
                    || optionsVersion != lastOptionsVersion
                    || !Objects.equals(options, lastSubmittedOptions);
            if (atlasChanged) {
                lastSubmittedAtlas = atlas;
                lastSubmittedScene = scene;
                lastOptionsVersion = optionsVersion;
                lastSubmittedOptions = options;
                lastCameraVersion = cameraVersion;
                int tileSize = atlas.tileSize();
                lastWidth = tileSize;
                lastHeight = tileSize;
                tile.markDirty();
                synchronized (softwareLock) {
                    atlas.renderDirtyTilesSoftware(software, options);
                }
                var pixels = MemorySegment.ofArray(
                        new byte[Math.multiplyExact(tileSize, Math.multiplyExact(tileSize, 4))]);
                if (atlas.copyTilePixels(tile, pixels)) {
                    channel.submitPixels(tileSize, tileSize, tileSize * 4, GPUTextureFormat.RGBA8_UNORM, true,
                            pixels, List.of());
                }
            }
            return channel.viewRevision();
        }

        boolean changed = channel.viewRevision() == 0L
                || scene != lastSubmittedScene
                || physW != lastWidth
                || physH != lastHeight
                || preferHardwareGpu != lastPreferGpu
                || cameraVersion != lastCameraVersion
                || optionsVersion != lastOptionsVersion
                || !Objects.equals(options, lastSubmittedOptions);
        if (changed) {
            lastSubmittedAtlas = null;
            lastSubmittedScene = scene;
            lastWidth = physW;
            lastHeight = physH;
            lastPreferGpu = preferHardwareGpu;
            lastCameraVersion = cameraVersion;
            lastOptionsVersion = optionsVersion;
            lastSubmittedOptions = options;
            producer.scene = scene;
            producer.options = options;
            if (preferHardwareGpu) {
                channel.submit3D(physW, physH, producer, () -> rasterizeFallback(scene, physW, physH, options));
            } else {
                channel.submitPixels(physW, physH, physW * 4, GPUTextureFormat.RGBA8_UNORM, true,
                        rasterizePixels(scene, physW, physH, options), List.of());
            }
        }
        return channel.viewRevision();
    }

    /// Builds immutable per-frame {@link RenderOptions3D} including optional grid and gizmo overlay nodes.
    private RenderOptions3D buildRenderOptions(Scene3D scene, float viewportHeightDp) {
        @Nullable TransformGizmo3D g = gizmo;
        List<Node3D> overlays = g == null
                ? List.of()
                : g.buildOverlayNodes(scene.camera(), Math.max(1f, viewportHeightDp));
        return new RenderOptions3D(shadingMode, infiniteGrid, overlays);
    }

    /// Resolves logical viewport height falling back to {@code fallbackHeight} before first layout.
    private float effectiveViewportHeight(int fallbackHeight) {
        return Float.isFinite(lastLayoutHeight) && lastLayoutHeight > 0f
                ? lastLayoutHeight
                : Math.max(1f, fallbackHeight);
    }

    /// Returns the active camera from {@link #cameraControls} or {@link #orbitController}.
    private Camera3D activeCamera() {
        if (cameraControls != null) return cameraControls.camera();
        return Objects.requireNonNull(orbitController).camera();
    }

    /// Evaluates the latest scene while avoiding duplicate {@link #sceneBuilder} calls in the same frame,
    /// applying {@link #animationMixer} poses without mutating the source scene graph.
    private Scene3D evaluateScene() {
        Scene3D base;
        if (watchedSceneReady && currentScene != null) {
            watchedSceneReady = false;
            base = currentScene;
        } else if (sceneSignal != null) {
            base = sceneSignal.peek();
        } else if (hasCameraController() && sceneBuilder != null) {
            base = sceneBuilder.apply(activeCamera());
        } else {
            base = Objects.requireNonNull(staticScene);
        }
        @Nullable AnimationMixer3D mixer = animationMixer;
        if (mixer != null && base.root() != null) {
            if (base == cachedAnimatedBase
                    && animationVersion == cachedAnimationVersion
                    && cachedAnimatedScene != null) {
                currentScene = cachedAnimatedScene;
                return cachedAnimatedScene;
            }
            Scene3D evaluated = base.withRoot(mixer.evaluate(Objects.requireNonNull(base.root())));
            cachedAnimatedBase = base;
            cachedAnimationVersion = animationVersion;
            cachedAnimatedScene = evaluated;
            currentScene = evaluated;
            return evaluated;
        }
        currentScene = base;
        return base;
    }

    /// Reconciles managed {@link AnnotationSlot} children keyed by {@link Annotation3D#id()}.
    private void reconcileAnnotations(@Unmodifiable List<Annotation3D> nextList) {
        this.currentAnnotations = nextList;
        Map<String, AnnotationSlot> nextMap = new LinkedHashMap<>(nextList.size());
        boolean topologyChanged = nextList.size() != annotationSlots.size();
        int idx = 0;
        for (Annotation3D ann : nextList) {
            @Nullable AnnotationSlot existing = annotationSlots.get(ann.id());
            if (existing != null) {
                existing.annotation = ann;
                nextMap.put(ann.id(), existing);
            } else {
                nextMap.put(ann.id(), new AnnotationSlot(ann));
                topologyChanged = true;
            }
            idx++;
        }
        if (!topologyChanged) {
            // Verify insertion order matches so paint stacking stays deterministic.
            var oldIt = annotationSlots.keySet().iterator();
            var newIt = nextMap.keySet().iterator();
            while (oldIt.hasNext() && newIt.hasNext()) {
                if (!oldIt.next().equals(newIt.next())) {
                    topologyChanged = true;
                    break;
                }
            }
        }
        annotationSlots.clear();
        annotationSlots.putAll(nextMap);
        if (topologyChanged) {
            reconcileManagedChildren();
        }
        if (isMounted() && Float.isFinite(lastLayoutWidth) && Float.isFinite(lastLayoutHeight)) {
            requestAnnotationProjectionSync();
        }
    }

    /// Reconciles annotations immediately in mutable phases or coalesces until post-commit during guarded phases.
    private void requestAnnotationReconcile(@Unmodifiable List<Annotation3D> next) {
        if (isCommitPhaseGuarded()) {
            pendingAnnotations = next;
            if (!annotationReconcileScheduled) {
                annotationReconcileScheduled = true;
                MountGuard guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    annotationReconcileScheduled = false;
                    @Nullable @Unmodifiable List<Annotation3D> latest = pendingAnnotations;
                    pendingAnnotations = null;
                    if (guard.isAlive() && latest != null) {
                        reconcileAnnotations(latest);
                    }
                });
            }
            return;
        }
        pendingAnnotations = null;
        reconcileAnnotations(next);
    }

    /// Returns whether the runtime currently prohibits reactive writes and external tree mutations.
    private boolean isCommitPhaseGuarded() {
        if (!isMounted()) return false;
        return switch (runtime().currentPhase()) {
            case IDLE, EVENT_BATCH, POST_COMMIT_EFFECTS -> false;
            default -> true;
        };
    }

    /// Updates annotation projections immediately when allowed, or coalesces a single post-commit sync otherwise.
    private void requestAnnotationProjectionSync() {
        if (!isMounted() || annotationSlots.isEmpty()) return;
        if (isCommitPhaseGuarded()) {
            if (!annotationProjectionSyncScheduled) {
                annotationProjectionSyncScheduled = true;
                MountGuard guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    annotationProjectionSyncScheduled = false;
                    if (guard.isAlive()) {
                        updateAnnotationProjections();
                    }
                });
            }
            return;
        }
        updateAnnotationProjections();
    }

    /// Notifies {@link #cameraChangeListener} immediately when allowed, or coalesces a single post-commit dispatch.
    private void requestCameraChangedNotification() {
        if (cameraChangeListener == null) return;
        if (isCommitPhaseGuarded()) {
            if (!cameraNotifyScheduled) {
                cameraNotifyScheduled = true;
                MountGuard guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    cameraNotifyScheduled = false;
                    if (guard.isAlive()) {
                        notifyCameraChanged();
                    }
                });
            }
            return;
        }
        notifyCameraChanged();
    }

    /// Marks paint dirty immediately when allowed, or coalesces a single post-commit invalidation otherwise.
    private void requestPaintInvalidation() {
        if (!isMounted()) return;
        if (isCommitPhaseGuarded()) {
            if (!paintInvalidationScheduled) {
                paintInvalidationScheduled = true;
                MountGuard guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    paintInvalidationScheduled = false;
                    if (guard.isAlive()) {
                        markDirty(DirtyDomain.PAINT);
                    }
                });
            }
            return;
        }
        markDirty(DirtyDomain.PAINT);
    }

    /// Rebuilds the managed child list whenever overlay topology changes ({@link SurfaceLayer}, annotations, {@link ViewCube3D}).
    private void reconcileManagedChildren() {
        boolean wantCube = showViewCube && cameraControls != null;
        boolean wantChildren = !annotationSlots.isEmpty() || wantCube;
        if (!wantChildren) {
            surfaceLayer = null;
            managedViewCube = null;
            replaceChildren(List.of());
            return;
        }
        if (surfaceLayer == null) {
            surfaceLayer = new SurfaceLayer();
        }
        if (wantCube) {
            if (managedViewCube == null || managedViewCube.controls() != cameraControls) {
                managedViewCube = new ViewCube3DWidget(Objects.requireNonNull(cameraControls), this::onCameraControlsMutated);
            }
        } else {
            managedViewCube = null;
        }
        List<Widget> children = new ArrayList<>(1 + annotationSlots.size() + (managedViewCube != null ? 1 : 0));
        children.add(surfaceLayer);
        children.addAll(annotationSlots.values());
        if (managedViewCube != null) {
            children.add(managedViewCube);
        }
        replaceChildren(List.copyOf(children));
    }

    /// Projects all active annotations into placement-only translation/opacity updates (zero child relayout!).
    private void updateAnnotationProjections() {
        if (annotationSlots.isEmpty()) return;
        float w = lastLayoutWidth;
        float h = lastLayoutHeight;
        if (!Float.isFinite(w) || !Float.isFinite(h) || w <= 0f || h <= 0f) return;
        updateAnnotationProjections(evaluateScene(), w, h);
    }

    /// Projects every managed annotation slot against {@code scene} and updates placement-only reactive signals.
    private void updateAnnotationProjections(Scene3D scene, float viewportWidth, float viewportHeight) {
        if (annotationSlots.isEmpty() || viewportWidth <= 0f || viewportHeight <= 0f) return;
        for (AnnotationSlot slot : annotationSlots.values()) {
            Annotation3D ann = slot.annotation;
            Annotation3D.ProjectedAnnotation proj = Annotation3D.project(ann, scene, viewportWidth, viewportHeight);
            if (proj.visible()) {
                float tx = proj.x() - ann.gravity().alignX() * slot.measuredW;
                float ty = proj.y() - ann.gravity().alignY() * slot.measuredH;
                slot.applyPlacement(tx, ty, true);
            } else {
                slot.applyPlacement(HIDDEN_ANNOTATION_OFFSET, HIDDEN_ANNOTATION_OFFSET, false);
            }
        }
    }

    /// Reconciles damped camera ticker scheduling and invalidates scene after {@link #cameraControls} mutation.
    private void onCameraControlsMutated() {
        if (cameraControls != null && isMounted()) {
            if (!animationsEnabled() && cameraControls.hasActiveMotion()) {
                cameraControls.step(0f);
                cameraTicker.resetClock();
            } else if (shouldRunCameraTicker()) {
                ensureCameraTickerRegistered();
                runtime().notifyTickerActive();
            }
        }
        cameraChanged();
    }

    /// Returns whether the animation mixer ticker should request frames.
    private boolean shouldAnimate() {
        @Nullable AnimationMixer3D mixer = animationMixer;
        return isMounted()
                && isSubtreeActive()
                && animationsEnabled()
                && mixer != null
                && mixer.hasActiveAnimations();
    }

    /// Returns whether the damped camera ticker should request frames.
    private boolean shouldRunCameraTicker() {
        return isMounted()
                && isSubtreeActive()
                && animationsEnabled()
                && cameraControls != null
                && cameraControls.hasActiveMotion();
    }

    /// Registers {@link #animationTicker} once per mount cycle against {@link #mountScope()}.
    private void ensureAnimationTickerRegistered() {
        if (!animationTickerRegistered && isMounted()) {
            animationTickerRegistered = true;
            runtime().addTicker(mountScope(), animationTicker);
        }
    }

    /// Registers {@link #cameraTicker} once per mount cycle against {@link #mountScope()}.
    private void ensureCameraTickerRegistered() {
        if (!cameraTickerRegistered && isMounted()) {
            cameraTickerRegistered = true;
            runtime().addTicker(mountScope(), cameraTicker);
        }
    }

    /// Reconciles ticker wakeups when the attached mixer changes playback state externally.
    private void onMixerStateChanged() {
        animationVersion++;
        watchedSceneReady = false;
        cachedAnimatedBase = null;
        cachedAnimatedScene = null;
        if (!isMounted()) return;
        if (shouldAnimate()) {
            ensureAnimationTickerRegistered();
            runtime().notifyTickerActive();
        } else {
            animationTicker.resetClock();
        }
        requestPaintInvalidation();
    }

    /// Notifies {@link #cameraChangeListener} when attached.
    private void notifyCameraChanged() {
        @Nullable Runnable listener = cameraChangeListener;
        if (listener != null) listener.run();
    }

    /// Releases the active {@link #atlasTile} back to {@link #sharedAtlas}, if any.
    private void releaseAtlasTile() {
        if (atlasTile != null) {
            atlasTile.close();
            atlasTile = null;
        }
    }

    /// Rasterizes {@code scene} through the software Z-buffer into an immutable {@link ExternalPixelFrame}.
    private ExternalPixelFrame rasterizeFallback(Scene3D scene, int width, int height, RenderOptions3D options) {
        var pixels = rasterizePixels(scene, width, height, options);
        return new ExternalPixelFrame(channel.viewRevision(), width, height, width * 4,
                GPUTextureFormat.RGBA8_UNORM, true, pixels, List.of());
    }

    /// Supplies RGBA bytes for both forced software rendering and lazy fallback directly into a heap {@link MemorySegment}.
    private MemorySegment rasterizePixels(Scene3D scene, int width, int height, RenderOptions3D options) {
        var pixels = MemorySegment.ofArray(new byte[Math.multiplyExact(width, Math.multiplyExact(height, 4))]);
        synchronized (softwareLock) {
            software.render(scene, width, height, pixels, options);
        }
        return pixels;
    }

    /// Applies the enabled camera operations together for a single touch sample.
    private void transformCamera(ScaleUpdateEvent event) {
        if (!hasCameraController()) return;
        @Nullable var hits = runtime().lastHitTestSnapshot();
        @Nullable var entry = hits == null ? null : hits.entry(this, null);
        if (entry == null || entry.worldBounds().isEmpty()) return;
        var bounds = entry.worldBounds();
        if (cameraControls != null) {
            if (zoomEnabled && event.scaleDelta() != 1f) cameraControls.zoom(1f / event.scaleDelta());
            if (panEnabled && (event.focalDeltaX() != 0 || event.focalDeltaY() != 0)) {
                cameraControls.pan(event.focalDeltaX(), event.focalDeltaY(), bounds.width(), bounds.height());
            }
            if (orbitEnabled && event.rotationDeltaRadians() != 0) {
                cameraControls.azimuthRad(cameraControls.azimuthRad() - event.rotationDeltaRadians());
            }
            onCameraControlsMutated();
        } else if (orbitController != null) {
            if (zoomEnabled && event.scaleDelta() != 1f) orbitController.zoom(1f / event.scaleDelta());
            if (panEnabled && (event.focalDeltaX() != 0 || event.focalDeltaY() != 0)) {
                orbitController.pan(event.focalDeltaX(), event.focalDeltaY(), bounds.width(), bounds.height());
            }
            if (orbitEnabled && event.rotationDeltaRadians() != 0) {
                orbitController.azimuthRad(orbitController.azimuthRad() - event.rotationDeltaRadians());
            }
            cameraChanged();
        }
    }

    /// Publishes a camera change, updates placement-only annotation projections, and invalidates paint.
    private void cameraChanged() {
        cameraVersion++;
        watchedSceneReady = false;
        requestCameraChangedNotification();
        if (!annotationSlots.isEmpty() && isMounted()) {
            requestAnnotationProjectionSync();
        }
        if (isMounted()) requestPaintInvalidation();
    }

    /// Builds a world-space picking ray at local viewport coordinates {@code (lx, ly)}.
    private Ray localPointToRay(Scene3D scene, float lx, float ly, float w, float h) {
        float nx = Math.clamp(lx / Math.max(1f, w), 0f, 1f);
        float ny = Math.clamp(ly / Math.max(1f, h), 0f, 1f);
        float aspect = Math.max(1f, w) / Math.max(1f, h);
        return scene.camera().screenToRay(nx, ny, aspect);
    }

    /// Handles gizmo hover/drag/cancel, orbit, pan, zoom, double-click reset, and primary click ray picking.
    private void handlePointer(RoutedEventContext<PointerEvent> cx) {
        var ev = cx.event();
        var hits = runtime().lastHitTestSnapshot();
        var entry = hits == null ? null : hits.entry(this, null);
        if (entry == null) return;
        Rect b = entry.worldBounds();
        var dispatcher = runtime().inputDispatcher();
        @Nullable TransformGizmo3D g = gizmo;

        switch (ev.action()) {
            case DOWN -> {
                if (draggingGizmo && ev.button() == 2 && g != null) {
                    g.cancelDrag();
                    dispatcher.releasePointerCapture(dragPointer);
                    draggingGizmo = false;
                    dragPointer = -1;
                    optionsVersion++;
                    invalidateScene();
                    cx.preventDefault();
                    cx.stopPropagation();
                    return;
                }
                if (dragPointer >= 0) return;
                runtime().focusManager().requestFocus(new FocusTarget(this), FocusOrigin.POINTER);
                if (ev.button() <= 1 && g != null && b.width() > 0f && b.height() > 0f) {
                    Scene3D scene = evaluateScene();
                    Ray ray = localPointToRay(scene, ev.x() - b.x(), ev.y() - b.y(), b.width(), b.height());
                    if (g.beginDrag(ray, scene.camera(), b.height())) {
                        draggingGizmo = true;
                        dragPointer = ev.pointerId();
                        dragMoved = true;
                        dispatcher.setPointerCapture(dragPointer, this, null,
                                ev.kind() == PointerKind.TOUCH
                                        ? PointerCaptureMode.INTERRUPTIBLE
                                        : PointerCaptureMode.EXCLUSIVE);
                        optionsVersion++;
                        invalidateScene();
                        cx.preventDefault();
                        cx.stopPropagation();
                        return;
                    }
                }
                dragPointer = ev.pointerId();
                dragMoved = false;
                dragPan = panEnabled && (ev.button() == 2 || (ev.modifiersMask() & KeyEvent.SHIFT) != 0);
                downX = ev.x();
                downY = ev.y();
                lastX = ev.x();
                lastY = ev.y();
                dispatcher.setPointerCapture(dragPointer, this, null,
                        ev.kind() == PointerKind.TOUCH ? PointerCaptureMode.INTERRUPTIBLE : PointerCaptureMode.EXCLUSIVE);
                if (lockOnOrbit && ev.kind() == PointerKind.MOUSE && hasCameraController()
                        && (dragPan || orbitEnabled)) {
                    @Nullable var session = environment().get(WindowHostSession.CURRENT);
                    if (session != null && !session.isPointerLocked() && session.setPointerLocked(true)) {
                        lockedSession = session;
                    }
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
            case MOVE -> {
                if (draggingGizmo && ev.pointerId() == dragPointer && g != null) {
                    Scene3D scene = evaluateScene();
                    Ray ray = localPointToRay(scene, ev.x() - b.x(), ev.y() - b.y(), b.width(), b.height());
                    boolean ctrl = (ev.modifiersMask() & KeyEvent.CTRL) != 0;
                    boolean shift = (ev.modifiersMask() & KeyEvent.SHIFT) != 0;
                    g.updateDrag(ray, scene.camera(), ctrl, shift);
                    optionsVersion++;
                    invalidateScene();
                    cx.preventDefault();
                    cx.stopPropagation();
                    return;
                }
                if (ev.pointerId() != dragPointer) {
                    if (dragPointer < 0 && g != null && b.width() > 0f && b.height() > 0f) {
                        Scene3D scene = evaluateScene();
                        Ray ray = localPointToRay(scene, ev.x() - b.x(), ev.y() - b.y(), b.width(), b.height());
                        GizmoAxis hit = g.hitTest(ray, scene.camera(), b.height());
                        if (hit != g.hoveredAxis()) {
                            g.hoveredAxis(hit);
                            optionsVersion++;
                            invalidateScene();
                        }
                    }
                    return;
                }
                boolean relative = lockOnOrbit && ev.kind() == PointerKind.MOUSE
                        && ((lockedSession != null && lockedSession.isPointerLocked())
                        || ev.relativeDeltaX() != 0 || ev.relativeDeltaY() != 0);
                float dx = relative ? ev.relativeDeltaX() : ev.x() - lastX;
                float dy = relative ? ev.relativeDeltaY() : ev.y() - lastY;
                if (relative && (dx != 0 || dy != 0)) dragMoved = true;
                lastX = ev.x();
                lastY = ev.y();
                if (!dragMoved && Math.hypot(ev.x() - downX, ev.y() - downY) >= CLICK_THRESHOLD_DP) {
                    dragMoved = true;
                }
                if (dragMoved) {
                    if (cameraControls != null) {
                        if (dragPan && panEnabled) {
                            cameraControls.pan(dx, dy, b.width(), b.height());
                            onCameraControlsMutated();
                        } else if (cameraControls.mode() == CameraControlMode.FLY && orbitEnabled) {
                            cameraControls.flyLook(dx, dy, 0.008f);
                            onCameraControlsMutated();
                        } else if (orbitEnabled) {
                            cameraControls.orbit(dx, dy, 0.008f);
                            onCameraControlsMutated();
                        }
                    } else if (orbitController != null) {
                        if (dragPan && panEnabled) {
                            orbitController.pan(dx, dy, b.width(), b.height());
                            cameraChanged();
                        } else if (orbitEnabled) {
                            orbitController.orbit(dx, dy, 0.008f);
                            cameraChanged();
                        }
                    }
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
            case UP -> {
                if (ev.pointerId() != dragPointer) return;
                if (draggingGizmo && g != null) {
                    g.endDrag();
                    dispatcher.releasePointerCapture(dragPointer);
                    draggingGizmo = false;
                    dragPointer = -1;
                    dragMoved = false;
                    optionsVersion++;
                    invalidateScene();
                    cx.preventDefault();
                    cx.stopPropagation();
                    return;
                }
                releaseOrbitLock();
                dispatcher.releasePointerCapture(dragPointer);
                boolean wasDrag = dragMoved;
                int btn = ev.button();
                dragPointer = -1;
                dragMoved = false;
                if (!wasDrag && btn <= 1) {
                    if (clicks.record(mountId(), ev) == 2 && hasCameraController()) {
                        resetView();
                    } else {
                        dispatchPick(ev.x() - b.x(), ev.y() - b.y(), b.width(), b.height());
                    }
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
            case CANCEL -> {
                if (ev.pointerId() != dragPointer) return;
                if (draggingGizmo && g != null) {
                    g.cancelDrag();
                    draggingGizmo = false;
                    optionsVersion++;
                }
                clicks.reset();
                releaseOrbitLock();
                dispatcher.releasePointerCapture(dragPointer);
                dragPointer = -1;
                dragMoved = false;
            }
            case MAGNIFY, ROTATE -> {
                if (!hasCameraController()) return;
                if (cameraControls != null) {
                    if (ev.action() == PointerAction.MAGNIFY) {
                        if (!zoomEnabled || ev.gestureScale() == 1f) return;
                        cameraControls.zoom(1f / ev.gestureScale());
                    } else {
                        if (!orbitEnabled || ev.gestureRotationRadians() == 0f) return;
                        cameraControls.azimuthRad(cameraControls.azimuthRad() - ev.gestureRotationRadians());
                    }
                    onCameraControlsMutated();
                } else if (orbitController != null) {
                    if (ev.action() == PointerAction.MAGNIFY) {
                        if (!zoomEnabled || ev.gestureScale() == 1f) return;
                        orbitController.zoom(1f / ev.gestureScale());
                    } else {
                        if (!orbitEnabled || ev.gestureRotationRadians() == 0f) return;
                        orbitController.azimuthRad(orbitController.azimuthRad() - ev.gestureRotationRadians());
                    }
                    cameraChanged();
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
            case SCROLL -> {
                if (!zoomEnabled || !hasCameraController()) return;
                float dy = ev.scrollDeltaY();
                if (dy == 0f) return;
                float factor = dy > 0f ? 1.15f : (1f / 1.15f);
                if (cameraControls != null) {
                    cameraControls.zoom(factor);
                    onCameraControlsMutated();
                } else if (orbitController != null) {
                    orbitController.zoom(factor);
                    cameraChanged();
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
            default -> {}
        }
    }

    /// Casts a picking ray at local coordinates {@code (lx, ly)} and invokes {@link #pickListener}.
    private void dispatchPick(float lx, float ly, float w, float h) {
        @Nullable var listener = pickListener;
        if (listener == null || w <= 0f || h <= 0f) return;
        Scene3D scene = evaluateScene();
        listener.accept(scene.pick(localPointToRay(scene, lx, ly, w, h)));
    }

    /// Handles gizmo Escape cancel, FLY mode WASD/QE navigation, arrow-key orbit, +/- zoom, and R/Home reset.
    private void handleKey(RoutedEventContext<KeyEvent> cx) {
        KeyEvent ev = cx.event();
        if (ev.action() == KeyAction.DOWN && ev.physicalKey() == PhysicalKey.ESCAPE
                && draggingGizmo && gizmo != null) {
            gizmo.cancelDrag();
            if (dragPointer >= 0) {
                runtime().inputDispatcher().releasePointerCapture(dragPointer);
                dragPointer = -1;
            }
            draggingGizmo = false;
            dragMoved = false;
            optionsVersion++;
            invalidateScene();
            cx.preventDefault();
            cx.stopPropagation();
            return;
        }
        if (cameraControls != null) {
            if (ev.action() != KeyAction.DOWN && ev.action() != KeyAction.REPEAT) return;
            boolean handled = false;
            if (cameraControls.mode() == CameraControlMode.FLY) {
                handled = switch (ev.physicalKey()) {
                    case W -> { cameraControls.flyMove(1f, 0f, 0f, FLY_KEY_STEP); yield true; }
                    case S -> { cameraControls.flyMove(-1f, 0f, 0f, FLY_KEY_STEP); yield true; }
                    case A -> { cameraControls.flyMove(0f, -1f, 0f, FLY_KEY_STEP); yield true; }
                    case D -> { cameraControls.flyMove(0f, 1f, 0f, FLY_KEY_STEP); yield true; }
                    case Q -> { cameraControls.flyMove(0f, 0f, -1f, FLY_KEY_STEP); yield true; }
                    case E -> { cameraControls.flyMove(0f, 0f, 1f, FLY_KEY_STEP); yield true; }
                    default -> false;
                };
            }
            if (!handled) {
                handled = switch (ev.physicalKey()) {
                    case LEFT -> {
                        if (orbitEnabled) { cameraControls.orbit(-14f, 0f, 0.008f); yield true; }
                        yield false;
                    }
                    case RIGHT -> {
                        if (orbitEnabled) { cameraControls.orbit(14f, 0f, 0.008f); yield true; }
                        yield false;
                    }
                    case UP -> {
                        if (orbitEnabled) { cameraControls.orbit(0f, -14f, 0.008f); yield true; }
                        yield false;
                    }
                    case DOWN -> {
                        if (orbitEnabled) { cameraControls.orbit(0f, 14f, 0.008f); yield true; }
                        yield false;
                    }
                    case R, HOME -> { cameraControls.reset(); yield true; }
                    default -> {
                        if (zoomEnabled && "+".equals(ev.text())) { cameraControls.zoom(1f / 1.15f); yield true; }
                        if (zoomEnabled && "-".equals(ev.text())) { cameraControls.zoom(1.15f); yield true; }
                        yield false;
                    }
                };
            }
            if (handled) {
                onCameraControlsMutated();
                cx.preventDefault();
                cx.stopPropagation();
            }
            return;
        }
        if (Viewport3DInputHandler.handleKey(cx, orbitController, orbitEnabled, zoomEnabled)) {
            cameraChanged();
        }
    }

    /// Consumes focused dual-stick and trigger axes for camera pan/orbit/zoom without stealing focus.
    private void handleGamepadAxis(RoutedEventContext<GamepadAxisEvent> cx) {
        if (!hasCameraController() || !gamepadOrbitEnabled) return;
        var ev = cx.event();
        float value = ev.value();
        boolean changed = false;
        @Nullable var hits = runtime().lastHitTestSnapshot();
        @Nullable var entry = hits == null ? null : hits.entry(this, null);
        float w = entry == null || entry.worldBounds().isEmpty() ? 480f : entry.worldBounds().width();
        float h = entry == null || entry.worldBounds().isEmpty() ? 300f : entry.worldBounds().height();
        switch (ev.axis()) {
            case LEFT_X -> {
                if (panEnabled) {
                    if (Math.abs(value) > 0.001f) { applyPan(value * 16f, 0f, w, h); changed = true; }
                    cx.preventDefault();
                } else if (orbitEnabled) {
                    if (Math.abs(value) > 0.001f) { applyOrbit(value * 12f, 0f); changed = true; }
                    cx.preventDefault();
                }
            }
            case LEFT_Y -> {
                if (panEnabled) {
                    if (Math.abs(value) > 0.001f) { applyPan(0f, value * 16f, w, h); changed = true; }
                    cx.preventDefault();
                } else if (orbitEnabled) {
                    if (Math.abs(value) > 0.001f) { applyOrbit(0f, value * 12f); changed = true; }
                    cx.preventDefault();
                }
            }
            case RIGHT_X -> {
                if (orbitEnabled) {
                    if (Math.abs(value) > 0.001f) { applyOrbit(value * 14f, 0f); changed = true; }
                    cx.preventDefault();
                }
            }
            case RIGHT_Y -> {
                if (orbitEnabled) {
                    if (Math.abs(value) > 0.001f) { applyOrbit(0f, value * 14f); changed = true; }
                    cx.preventDefault();
                }
            }
            case LEFT_TRIGGER -> {
                if (zoomEnabled) {
                    if (value > 0.05f) { applyZoom(1f + value * 0.12f); changed = true; }
                    cx.preventDefault();
                }
            }
            case RIGHT_TRIGGER -> {
                if (zoomEnabled) {
                    if (value > 0.05f) { applyZoom(1f / (1f + value * 0.12f)); changed = true; }
                    cx.preventDefault();
                }
            }
        }
        if (changed) {
            if (cameraControls != null) onCameraControlsMutated();
            else cameraChanged();
        }
    }

    /// Applies pan delta onto whichever camera controller is active.
    private void applyPan(float dx, float dy, float w, float h) {
        if (cameraControls != null) cameraControls.pan(dx, dy, w, h);
        else if (orbitController != null) orbitController.pan(dx, dy, w, h);
    }

    /// Applies orbit delta onto whichever camera controller is active.
    private void applyOrbit(float dx, float dy) {
        if (cameraControls != null) cameraControls.orbit(dx, dy, 0.008f);
        else if (orbitController != null) orbitController.orbit(dx, dy, 0.008f);
    }

    /// Applies zoom factor onto whichever camera controller is active.
    private void applyZoom(float factor) {
        if (cameraControls != null) cameraControls.zoom(factor);
        else if (orbitController != null) orbitController.zoom(factor);
    }

    /// Consumes L3 ({@link GamepadButton#LEFT_STICK}) to reset the camera while leaving back/menu unconsumed.
    private void handleGamepadButton(RoutedEventContext<GamepadButtonEvent> cx) {
        if (!hasCameraController() || !gamepadOrbitEnabled) return;
        var ev = cx.event();
        if (ev.button() == GamepadButton.LEFT_STICK) {
            if (ev.pressed()) resetView();
            cx.preventDefault();
        }
    }

    /// Cancels a pending request as well as an active pointer lock.
    private void releaseOrbitLock() {
        @Nullable var session = lockedSession;
        lockedSession = null;
        if (session != null && !session.runtime().isClosed()) session.setPointerLocked(false);
    }

    /// Dedicated background surface widget painting the 3D frame behind managed annotation and ViewCube children.
    @NotNullByDefault
    private final class SurfaceLayer extends Widget implements OverlayPainter {
        /// Creates a passthrough surface layer covering the viewport area.
        SurfaceLayer() {
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        }

        /// Paints the 3D external surface at child layer 0.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            paintSurface(canvas, area);
        }
    }

    /// Managed container wrapping one {@link Annotation3D}'s native 2D widget positioned via placement-only
    /// {@code translateX}/{@code translateY}/{@code opacity} style signals (zero child relayout on camera orbit).
    @NotNullByDefault
    private static final class AnnotationSlot extends ContainerWidget {
        /// Latest annotation descriptor bound to this slot.
        Annotation3D annotation;
        /// Reactive horizontal translation in logical pixels ({@code DirtyDomain.PAINT} only).
        private final Signal<Float> txSignal = Signal.of(HIDDEN_ANNOTATION_OFFSET);
        /// Reactive vertical translation in logical pixels ({@code DirtyDomain.PAINT} only).
        private final Signal<Float> tySignal = Signal.of(HIDDEN_ANNOTATION_OFFSET);
        /// Reactive opacity ({@code 1f} visible, {@code 0f} hidden; {@code DirtyDomain.PAINT} only).
        private final Signal<Float> opacitySignal = Signal.of(0f);
        /// Last measured natural width in logical pixels.
        float measuredW;
        /// Last measured natural height in logical pixels.
        float measuredH;
        /// Whether at least one projection placement has been applied.
        boolean projectionApplied;
        /// Last applied visibility state.
        private boolean visibleState;
        /// Last applied X translation.
        private float lastTx = HIDDEN_ANNOTATION_OFFSET;
        /// Last applied Y translation.
        private float lastTy = HIDDEN_ANNOTATION_OFFSET;

        /// Materializes {@code annotation.content()} once and binds placement-only reactive transforms.
        AnnotationSlot(Annotation3D annotation) {
            this.annotation = annotation;
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
            disabled(true);
            semanticInvisible(true);
            style(b -> b
                    .translateX(txSignal::get)
                    .translateY(tySignal::get)
                    .opacity(opacitySignal::get));
            children(annotation.content());
        }

        /// Updates placement translation and visibility without triggering {@code DirtyDomain.LAYOUT}.
        void applyPlacement(float tx, float ty, boolean visible) {
            projectionApplied = true;
            if (Math.abs(lastTx - tx) > PLACEMENT_EPSILON) {
                lastTx = tx;
                txSignal.set(tx);
            }
            if (Math.abs(lastTy - ty) > PLACEMENT_EPSILON) {
                lastTy = ty;
                tySignal.set(ty);
            }
            if (visibleState != visible) {
                visibleState = visible;
                opacitySignal.set(visible ? 1f : 0f);
                disabled(!visible);
                semanticInvisible(!visible);
            }
        }
    }

    /// Render-thread hardware 3D producer caching a {@link GPU3DSceneRenderer} per device generation.
    @NotNullByDefault
    private static final class Producer3D implements External3DProducer {
        /// Latest scene snapshot written on the UI thread and read on the render thread.
        volatile @Nullable Scene3D scene;
        /// Latest rendering options snapshot written on the UI thread and read on the render thread.
        volatile RenderOptions3D options = RenderOptions3D.DEFAULT;
        /// Latest 3D render-graph statistics snapshot recorded on the render thread.
        volatile @Nullable RenderGraphStats lastStats;
        /// Render-thread cached GPU 3D scene renderer.
        private @Nullable GPU3DSceneRenderer gpuRenderer;

        /// Returns the latest 3D render-graph statistics snapshot, or {@code null} before first GPU render.
        @Nullable RenderGraphStats lastRenderGraphStats() {
            return lastStats;
        }

        /// Executes the 3D scene pass into {@code colorTarget} and {@code depthTarget}.
        @Override
        public void render(GPUDevice device, GPUCommandEncoder encoder, GPUTexture colorTarget, GPUTexture depthTarget) {
            @Nullable Scene3D snapshot = scene;
            if (snapshot == null) return;
            if (gpuRenderer == null || gpuRenderer.deviceGeneration() != device.deviceGeneration()) {
                if (gpuRenderer != null) {
                    gpuRenderer.close();
                }
                gpuRenderer = new GPU3DSceneRenderer(device);
            }
            gpuRenderer.render(snapshot, encoder, colorTarget, depthTarget, options);
            lastStats = gpuRenderer.lastRenderGraphStats();
        }

        /// Releases cached GPU buffers/textures when the owning device generation retires or closes.
        @Override
        public void releaseDeviceResources(long deviceGeneration) {
            if (gpuRenderer != null && gpuRenderer.deviceGeneration() == deviceGeneration) {
                gpuRenderer.close();
                gpuRenderer = null;
                lastStats = null;
            }
        }
    }

    /// On-demand frame ticker advancing {@link #animationMixer} strictly while playing, visible, and motion-enabled.
    @NotNullByDefault
    private final class AnimationTicker implements FrameTicker {
        /// Previous monotonic frame timestamp in nanoseconds, or {@link Long#MIN_VALUE} when reset.
        private long lastFrameNanos = Long.MIN_VALUE;

        /// Clears the stored timestamp so the next activation starts cleanly with zero delta spike.
        void resetClock() {
            lastFrameNanos = Long.MIN_VALUE;
        }

        /// Reports whether the animation mixer requires another frame.
        @Override
        public boolean isActive() {
            return shouldAnimate();
        }

        /// Advances the animation mixer by clamped {@code deltaSeconds} and invalidates paint if state changed.
        @Override
        public void tick(long frameTimeNanos) {
            @Nullable AnimationMixer3D mixer = animationMixer;
            if (mixer == null || !shouldAnimate()) {
                resetClock();
                return;
            }
            float dtSeconds;
            if (lastFrameNanos == Long.MIN_VALUE) {
                dtSeconds = 0f;
            } else {
                long elapsedNanos = Math.max(0L, frameTimeNanos - lastFrameNanos);
                dtSeconds = Math.clamp((float) (elapsedNanos * 1e-9), 0f, MAX_ANIMATION_DT_SECONDS);
            }
            lastFrameNanos = frameTimeNanos;

            boolean changed = mixer.update(dtSeconds);
            if (changed) {
                animationVersion++;
                watchedSceneReady = false;
                if (!annotationSlots.isEmpty()) {
                    requestAnnotationProjectionSync();
                }
                runtime().invalidateTickerOwner(Viewport3DWidget.this, DirtyDomain.PAINT);
                @Nullable Runnable callback = onAnimationFrame;
                if (callback != null) {
                    MountGuard guard = mountGuard();
                    runtime().scheduleAfterCommit(() -> {
                        if (guard.isAlive()) {
                            callback.run();
                        }
                    });
                }
            }
            if (!mixer.hasActiveAnimations()) {
                resetClock();
            }
        }
    }

    /// On-demand frame ticker advancing damped {@link #cameraControls} motion strictly until settled.
    @NotNullByDefault
    private final class CameraTicker implements FrameTicker {
        /// Previous monotonic frame timestamp in nanoseconds, or {@link Long#MIN_VALUE} when reset.
        private long lastFrameNanos = Long.MIN_VALUE;

        /// Clears the stored timestamp so the next activation starts with a clean fixed step.
        void resetClock() {
            lastFrameNanos = Long.MIN_VALUE;
        }

        /// Reports whether damped camera controls require another frame.
        @Override
        public boolean isActive() {
            return shouldRunCameraTicker();
        }

        /// Advances damped camera motion and settles cleanly to zero active tickers when converged.
        @Override
        public void tick(long frameTimeNanos) {
            @Nullable CameraControls3D controls = cameraControls;
            if (controls == null || !shouldRunCameraTicker()) {
                resetClock();
                return;
            }
            float dtSeconds;
            if (lastFrameNanos == Long.MIN_VALUE) {
                dtSeconds = FIRST_CAMERA_DT_SECONDS;
            } else {
                long elapsedNanos = Math.max(0L, frameTimeNanos - lastFrameNanos);
                dtSeconds = elapsedNanos == 0L
                        ? FIRST_CAMERA_DT_SECONDS
                        : Math.clamp((float) (elapsedNanos * 1e-9), 1f / 240f, MAX_ANIMATION_DT_SECONDS);
            }
            lastFrameNanos = frameTimeNanos;

            boolean stillMoving = controls.step(dtSeconds);
            cameraVersion++;
            watchedSceneReady = false;
            requestCameraChangedNotification();
            if (!annotationSlots.isEmpty()) {
                requestAnnotationProjectionSync();
            }
            runtime().invalidateTickerOwner(Viewport3DWidget.this, DirtyDomain.PAINT);
            if (managedViewCube != null && managedViewCube.isMounted()) {
                runtime().invalidateTickerOwner(managedViewCube, DirtyDomain.PAINT);
            }
            if (!stillMoving) {
                resetClock();
            }
        }
    }
}
