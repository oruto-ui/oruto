package org.glavo.oruto.scene3d;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.MountGuard;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.ClickSequenceTracker;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.GamepadAxisEvent;
import org.glavo.oruto.core.input.GamepadButtonEvent;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerCaptureMode;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.ScaleGestureRecognizer;
import org.glavo.oruto.core.input.ScaleUpdateEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.spi.controller.GamepadButton;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene3d.animation.AnimationMixer3D;
import org.glavo.oruto.scene3d.math.Ray;
import org.glavo.oruto.spi.external.External3DProducer;
import org.glavo.oruto.spi.external.ExternalPixelFrame;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.gpu.GPUCommandEncoder;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.gpu.RenderGraphStats;
import org.glavo.oruto.spi.surface.CursorShape;
import java.time.Duration;
import java.lang.foreign.MemorySegment;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Interactive 3D viewport widget with zero-readback hardware Z-buffer composition via {@link ExternalSurfaceChannel}
/// and automatic pure-Java {@link Software3DRasterizer} fallback for CPU presenters, Web raster, and headless exports.
///
/// Stationary viewports register zero tickers and submit new revisions only when scene, camera, dimensions,
/// or rendering mode actually change.
@NotNullByDefault
public final class Viewport3DWidget extends Widget implements OverlayPainter {
    /// Default grab cursor feedback for orbitable viewports.
    private static final StyleSheet DEFAULT_STYLE = new StyleBuilder().cursor(CursorShape.GRAB).build();
    /// Maximum pointer movement in logical pixels considered a click rather than a drag.
    private static final float CLICK_THRESHOLD_DP = 4f;
    /// Upper bound on per-tick delta time (seconds) to prevent large jumps after pauses or hitches.
    private static final float MAX_ANIMATION_DT_SECONDS = 0.1f;

    /// External surface mailbox owned for the active mount cycle (recreated on remount after close).
    private ExternalSurfaceChannel channel = new ExternalSurfaceChannel();
    /// Whether {@link #channel} was closed by {@link #onUnmount()}.
    private boolean channelClosed;
    /// Optional orbit camera controller backing interactive navigation.
    private final @Nullable OrbitCameraController orbitController;
    /// Optional reactive scene source for controlled/static modes.
    private final @Nullable ReadableSignal<Scene3D> sceneSignal;
    /// Static scene snapshot when neither signal nor orbit builder is supplied.
    private final @Nullable Scene3D staticScene;
    /// Dynamic scene builder invoked with the orbit controller's latest camera.
    private final @Nullable Function<Camera3D, Scene3D> sceneBuilder;
    /// Lazy software Z-buffer rasterizer used for CPU fallback and forced software mode.
    private final Software3DRasterizer software = new Software3DRasterizer();
    /// Lock guarding {@link #software} when accessed lazily from a render thread.
    private final Object softwareLock = new Object();
    /// Current hardware 3D producer bound to the latest published scene.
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
    /// Optional listener notified whenever interactive input or reset mutates the orbit camera.
    private @Nullable Runnable cameraChangeListener;
    /// Optional keyframe animation mixer driving hierarchical scene graph poses and skinning.
    private @Nullable AnimationMixer3D animationMixer;
    /// Optional callback invoked after commit when an animation tick advances the scene.
    private @Nullable Runnable onAnimationFrame;
    /// Single on-demand frame ticker active strictly while animated, visible, and motion is enabled.
    private final AnimationTicker animationTicker = new AnimationTicker();
    /// Whether {@link #animationTicker} has been registered on the current mount scope.
    private boolean animationTickerRegistered;
    /// Listener installed on {@link #animationMixer} to react immediately to play/pause/stop calls.
    private final Runnable mixerStateListener = this::onMixerStateChanged;

    /// Revision counter bumped whenever camera orbit/pan/zoom/reset mutates internal state.
    private long cameraVersion;
    /// Revision counter bumped whenever animation state advances or changes.
    private long animationVersion;
    /// Last scene snapshot evaluated by {@link #watchPaint} or {@link #paintOverlay}.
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

    /// Captured drag pointer identifier, or {@code -1} when idle.
    private int dragPointer = -1;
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

    /// Internal constructor unifying static, controlled, and interactive orbit modes.
    private Viewport3DWidget(@Nullable Scene3D staticScene,
                       @Nullable ReadableSignal<Scene3D> sceneSignal,
                       @Nullable OrbitCameraController orbitController,
                       @Nullable Function<Camera3D, Scene3D> sceneBuilder) {
        this.staticScene = staticScene;
        this.sceneSignal = sceneSignal;
        this.orbitController = orbitController;
        this.sceneBuilder = sceneBuilder;
        this.orbitEnabled = orbitController != null;
        focusable(true);
        if (orbitController != null) {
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
        focusedValue(org.glavo.oruto.core.focus.FocusedValues.GAMEPAD_HINTS, List.of(
                org.glavo.oruto.core.focus.GamepadHint.of(GamepadButton.LEFT_STICK, "Reset View"),
                org.glavo.oruto.core.focus.GamepadHint.of(
                        org.glavo.oruto.spi.controller.GamepadAxis.LEFT_TRIGGER, "Zoom Out"),
                org.glavo.oruto.core.focus.GamepadHint.of(
                        org.glavo.oruto.spi.controller.GamepadAxis.RIGHT_TRIGGER, "Zoom In"),
                org.glavo.oruto.core.focus.GamepadHint.of(
                        org.glavo.oruto.spi.controller.UINavigationAction.CANCEL, "Back")));
    }

    /// Creates a viewport displaying a static {@link Scene3D}.
    public static Viewport3DWidget of(Scene3D scene) {
        return new Viewport3DWidget(Objects.requireNonNull(scene), null, null, null);
    }

    /// Creates a viewport reactively tracking a {@link ReadableSignal} of {@link Scene3D}.
    public static Viewport3DWidget controlled(ReadableSignal<Scene3D> scene) {
        return new Viewport3DWidget(null, Objects.requireNonNull(scene), null, null);
    }

    /// Creates an interactive orbitable viewport rebuilt from {@code controller.camera()} on demand.
    public static Viewport3DWidget orbit(OrbitCameraController controller, Function<Camera3D, Scene3D> sceneBuilder) {
        return new Viewport3DWidget(null, null, Objects.requireNonNull(controller), Objects.requireNonNull(sceneBuilder));
    }

    /// Supplies grab cursor feedback.
    @Override
    protected StyleSheet defaultStyle() {
        return DEFAULT_STYLE;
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

    /// Returns whether this viewport should currently run animation frame ticks.
    private boolean shouldAnimate() {
        @Nullable AnimationMixer3D mixer = animationMixer;
        return isMounted()
                && isSubtreeActive()
                && animationsEnabled()
                && mixer != null
                && mixer.hasActiveAnimations();
    }

    /// Registers {@link #animationTicker} once per mount cycle against {@link #mountScope()}.
    private void ensureAnimationTickerRegistered() {
        if (!animationTickerRegistered && isMounted()) {
            animationTickerRegistered = true;
            runtime().addTicker(mountScope(), animationTicker);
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
        markDirty(DirtyDomain.PAINT);
    }

    /// Resets the attached orbit controller, if present, and requests a repaint.
    public void resetView() {
        clicks.reset();
        if (orbitController == null) return;
        orbitController.reset();
        cameraVersion++;
        watchedSceneReady = false;
        notifyCameraChanged();
        if (isMounted()) markDirty(DirtyDomain.PAINT);
    }

    /// Notifies {@link #cameraChangeListener} when attached.
    private void notifyCameraChanged() {
        @Nullable Runnable listener = cameraChangeListener;
        if (listener != null) listener.run();
    }

    /// Marks the scene dirty after external mutations to the orbit controller or dynamic scene inputs.
    public void invalidateScene() {
        cameraVersion++;
        watchedSceneReady = false;
        if (isMounted()) markDirty(DirtyDomain.PAINT);
    }

    /// Returns the attached orbit controller, or {@code null} for fixed/controlled scenes.
    public @Nullable OrbitCameraController orbitController() {
        return orbitController;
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
        synchronized (softwareLock) {
            return software.render(scene, width, height);
        }
    }

    /// Registers the external surface with the enclosing {@link WindowHostSession} and watches reactive scene inputs.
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
        }
        @Nullable var session = environment().get(WindowHostSession.CURRENT);
        if (session != null) {
            removeChannel = session.registerExternalSurface(channel);
        }
        if (sceneSignal != null) {
            watchPaint(sceneSignal::get);
        } else if (sceneBuilder != null && orbitController != null) {
            watchPaint(() -> {
                cameraVersion++;
                currentScene = sceneBuilder.apply(orbitController.camera());
                watchedSceneReady = true;
            });
        }
        @Nullable AnimationMixer3D mixer = animationMixer;
        if (mixer != null) {
            mixer.setStateChangeListener(mixerStateListener);
            ensureAnimationTickerRegistered();
        }
    }

    /// Resumes animation ticker scheduling when returning from {@code ActivityMode.HIDDEN}.
    @Override
    protected void onActivate(EffectScope activeScope) {
        super.onActivate(activeScope);
        animationTicker.resetClock();
        if (animationMixer != null) {
            ensureAnimationTickerRegistered();
            if (shouldAnimate()) {
                runtime().notifyTickerActive();
            }
        }
    }

    /// Clears the previous tick timestamp when hibernating so resuming does not spike {@code deltaSeconds}.
    @Override
    protected void onDeactivate() {
        animationTicker.resetClock();
        super.onDeactivate();
    }

    /// Unregisters the external surface channel before closing it so render-thread retirement stays race-free.
    @Override
    protected void onUnmount() {
        @Nullable AnimationMixer3D mixer = animationMixer;
        if (mixer != null) {
            mixer.setStateChangeListener(null);
        }
        animationTickerRegistered = false;
        animationTicker.resetClock();
        cachedAnimatedBase = null;
        cachedAnimatedScene = null;
        cachedAnimationVersion = -1L;
        releaseOrbitLock();
        clicks.reset();
        if (dragPointer >= 0) {
            runtime().inputDispatcher().releasePointerCapture(dragPointer);
            dragPointer = -1;
            dragMoved = false;
        }
        if (removeChannel != null) {
            removeChannel.run();
            removeChannel = null;
        }
        lastSubmittedScene = null;
        lastWidth = 0;
        lastHeight = 0;
        channel.close();
        channelClosed = true;
        super.onUnmount();
    }

    /// Requests a balanced 3D viewport extent constrained by parent layout limits.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 480f;
        var size = limits.constrain(new Size(w, 300f));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Reports stable intrinsic dimensions matching {@link #measure}.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        return inline != cx.writingMode().isVertical() ? 480f : 300f;
    }

    /// Publishes an updated 3D frame only when scene, camera, pixel size, or rendering preference changed.
    @Override
    public void paintOverlay(Canvas canvas, Rect area) {
        if (area.width() <= 0f || area.height() <= 0f) return;
        float scale = Float.isNaN(explicitScale)
                ? Math.clamp(environment().get(Environment.RENDER_SCALE), 1f, 2f)
                : explicitScale;
        int physW = Math.max(1, Math.round(area.width() * scale));
        int physH = Math.max(1, Math.round(area.height() * scale));

        long rev = ensureSurfaceReady(physW, physH);
        if (rev > 0L) {
            canvas.drawExternalSurface(channel.viewId(), rev, area, ImageSampling.LINEAR, 1f);
        }
    }

    /// Ensures the external surface holds a frame for the active scene at {@code (width, height)} without replacing
    /// the real hardware {@link External3DProducer}. Returns the published revision.
    public long ensureSurfaceReady(int width, int height) {
        int physW = Math.max(1, width);
        int physH = Math.max(1, height);
        Scene3D scene = evaluateScene();
        boolean changed = channel.viewRevision() == 0L
                || scene != lastSubmittedScene
                || physW != lastWidth
                || physH != lastHeight
                || preferHardwareGpu != lastPreferGpu
                || cameraVersion != lastCameraVersion;
        if (changed) {
            lastSubmittedScene = scene;
            lastWidth = physW;
            lastHeight = physH;
            lastPreferGpu = preferHardwareGpu;
            lastCameraVersion = cameraVersion;
            producer.scene = scene;
            if (preferHardwareGpu) {
                channel.submit3D(physW, physH, producer, () -> rasterizeFallback(scene, physW, physH));
            } else {
                channel.submitPixels(physW, physH, physW * 4, GPUTextureFormat.RGBA8_UNORM, true,
                        rasterizePixels(scene, physW, physH), List.of());
            }
        }
        return channel.viewRevision();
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
        } else if (orbitController != null && sceneBuilder != null) {
            base = sceneBuilder.apply(orbitController.camera());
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

    /// Rasterizes {@code scene} through the software Z-buffer into an immutable {@link ExternalPixelFrame}.
    private ExternalPixelFrame rasterizeFallback(Scene3D scene, int width, int height) {
        var pixels = rasterizePixels(scene, width, height);
        return new ExternalPixelFrame(channel.viewRevision(), width, height, width * 4,
                GPUTextureFormat.RGBA8_UNORM, true, pixels, List.of());
    }

    /// Supplies RGBA bytes for both forced software rendering and lazy fallback directly into a heap {@link MemorySegment}.
    private MemorySegment rasterizePixels(Scene3D scene, int width, int height) {
        var pixels = MemorySegment.ofArray(new byte[Math.multiplyExact(width, Math.multiplyExact(height, 4))]);
        synchronized (softwareLock) {
            software.render(scene, width, height, pixels);
        }
        return pixels;
    }

    /// Applies the enabled camera operations together for a single touch sample.
    private void transformCamera(ScaleUpdateEvent event) {
        if (orbitController == null) return;
        @Nullable var hits = runtime().lastHitTestSnapshot();
        @Nullable var entry = hits == null ? null : hits.entry(this, null);
        if (entry == null || entry.worldBounds().isEmpty()) return;
        var bounds = entry.worldBounds();
        if (zoomEnabled && event.scaleDelta() != 1f) orbitController.zoom(1f / event.scaleDelta());
        if (panEnabled && (event.focalDeltaX() != 0 || event.focalDeltaY() != 0)) {
            orbitController.pan(event.focalDeltaX(), event.focalDeltaY(), bounds.width(), bounds.height());
        }
        if (orbitEnabled && event.rotationDeltaRadians() != 0) {
            orbitController.azimuthRad(orbitController.azimuthRad() - event.rotationDeltaRadians());
        }
        cameraChanged();
    }

    /// Publishes a camera change and invalidates the cached scene.
    private void cameraChanged() {
        cameraVersion++;
        watchedSceneReady = false;
        notifyCameraChanged();
        markDirty(DirtyDomain.PAINT);
    }

    /// Handles orbit, pan, zoom, double-click reset, and primary click ray picking.
    private void handlePointer(RoutedEventContext<PointerEvent> cx) {
        var ev = cx.event();
        var hits = runtime().lastHitTestSnapshot();
        var entry = hits == null ? null : hits.entry(this, null);
        if (entry == null) return;
        Rect b = entry.worldBounds();
        var dispatcher = runtime().inputDispatcher();

        switch (ev.action()) {
            case DOWN -> {
                if (dragPointer >= 0) return;
                runtime().focusManager().requestFocus(new FocusTarget(this), FocusOrigin.POINTER);
                dragPointer = ev.pointerId();
                dragMoved = false;
                dragPan = panEnabled && (ev.button() == 2 || (ev.modifiersMask() & KeyEvent.SHIFT) != 0);
                downX = ev.x();
                downY = ev.y();
                lastX = ev.x();
                lastY = ev.y();
                dispatcher.setPointerCapture(dragPointer, this, null,
                        ev.kind() == PointerKind.TOUCH ? PointerCaptureMode.INTERRUPTIBLE : PointerCaptureMode.EXCLUSIVE);
                if (lockOnOrbit && ev.kind() == PointerKind.MOUSE && orbitController != null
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
                if (ev.pointerId() != dragPointer) return;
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
                if (dragMoved && orbitController != null) {
                    if (dragPan && panEnabled) {
                        orbitController.pan(dx, dy, b.width(), b.height());
                        cameraChanged();
                    } else if (orbitEnabled) {
                        orbitController.orbit(dx, dy, 0.008f);
                        cameraChanged();
                    }
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
            case UP -> {
                if (ev.pointerId() != dragPointer) return;
                releaseOrbitLock();
                dispatcher.releasePointerCapture(dragPointer);
                boolean wasDrag = dragMoved;
                int btn = ev.button();
                dragPointer = -1;
                dragMoved = false;
                if (!wasDrag && btn <= 1) {
                    if (clicks.record(mountId(), ev) == 2 && orbitController != null) {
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
                clicks.reset();
                releaseOrbitLock();
                dispatcher.releasePointerCapture(dragPointer);
                dragPointer = -1;
                dragMoved = false;
            }
            case MAGNIFY, ROTATE -> {
                if (orbitController == null) return;
                if (ev.action() == PointerAction.MAGNIFY) {
                    if (!zoomEnabled || ev.gestureScale() == 1f) return;
                    orbitController.zoom(1f / ev.gestureScale());
                } else {
                    if (!orbitEnabled || ev.gestureRotationRadians() == 0f) return;
                    orbitController.azimuthRad(orbitController.azimuthRad() - ev.gestureRotationRadians());
                }
                cameraChanged();
                cx.preventDefault();
                cx.stopPropagation();
            }
            case SCROLL -> {
                if (!zoomEnabled || orbitController == null) return;
                float dy = ev.scrollDeltaY();
                if (dy == 0f) return;
                orbitController.zoom(dy > 0f ? 1.15f : (1f / 1.15f));
                cameraChanged();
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
        float nx = Math.clamp(lx / w, 0f, 1f);
        float ny = Math.clamp(ly / h, 0f, 1f);
        float aspect = w / h;
        Scene3D scene = evaluateScene();
        Ray ray = scene.camera().screenToRay(nx, ny, aspect);
        listener.accept(scene.pick(ray));
    }

    /// Handles arrow-key orbit, +/- zoom, and R/Home reset when focused.
    private void handleKey(RoutedEventContext<KeyEvent> cx) {
        if (Viewport3DInputHandler.handleKey(cx, orbitController, orbitEnabled, zoomEnabled)) {
            cameraChanged();
        }
    }

    /// Consumes focused dual-stick and trigger axes for camera pan/orbit/zoom without stealing focus.
    private void handleGamepadAxis(RoutedEventContext<GamepadAxisEvent> cx) {
        if (orbitController == null || !gamepadOrbitEnabled) return;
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
                    if (Math.abs(value) > 0.001f) { orbitController.pan(value * 16f, 0f, w, h); changed = true; }
                    cx.preventDefault();
                } else if (orbitEnabled) {
                    if (Math.abs(value) > 0.001f) { orbitController.orbit(value * 12f, 0f, 0.008f); changed = true; }
                    cx.preventDefault();
                }
            }
            case LEFT_Y -> {
                if (panEnabled) {
                    if (Math.abs(value) > 0.001f) { orbitController.pan(0f, value * 16f, w, h); changed = true; }
                    cx.preventDefault();
                } else if (orbitEnabled) {
                    if (Math.abs(value) > 0.001f) { orbitController.orbit(0f, value * 12f, 0.008f); changed = true; }
                    cx.preventDefault();
                }
            }
            case RIGHT_X -> {
                if (orbitEnabled) {
                    if (Math.abs(value) > 0.001f) { orbitController.orbit(value * 14f, 0f, 0.008f); changed = true; }
                    cx.preventDefault();
                }
            }
            case RIGHT_Y -> {
                if (orbitEnabled) {
                    if (Math.abs(value) > 0.001f) { orbitController.orbit(0f, value * 14f, 0.008f); changed = true; }
                    cx.preventDefault();
                }
            }
            case LEFT_TRIGGER -> {
                if (zoomEnabled) {
                    if (value > 0.05f) { orbitController.zoom(1f + value * 0.12f); changed = true; }
                    cx.preventDefault();
                }
            }
            case RIGHT_TRIGGER -> {
                if (zoomEnabled) {
                    if (value > 0.05f) { orbitController.zoom(1f / (1f + value * 0.12f)); changed = true; }
                    cx.preventDefault();
                }
            }
        }
        if (changed) cameraChanged();
    }

    /// Consumes L3 ({@link GamepadButton#LEFT_STICK}) to reset the camera while leaving back/menu unconsumed.
    private void handleGamepadButton(RoutedEventContext<GamepadButtonEvent> cx) {
        if (orbitController == null || !gamepadOrbitEnabled) return;
        var ev = cx.event();
        if (ev.button() == GamepadButton.LEFT_STICK) {
            if (ev.pressed()) resetView();
            cx.preventDefault();
        }
    }

    /// Render-thread hardware 3D producer caching a {@link GPU3DSceneRenderer} per device generation.
    @NotNullByDefault
    private static final class Producer3D implements External3DProducer {
        /// Latest scene snapshot written on the UI thread and read on the render thread.
        volatile @Nullable Scene3D scene;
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
            gpuRenderer.render(snapshot, encoder, colorTarget, depthTarget);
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

    /// Opt-in unbounded mouse navigation.
    private boolean lockOnOrbit;
    /// Only release a lock requested by this viewport.
    private @Nullable WindowHostSession lockedSession;

    /// Enables relative orbit and pan while dragging with a mouse.
    public Viewport3DWidget pointerLockOnOrbit(boolean enabled) {
        checkMutation();
        lockOnOrbit = enabled;
        if (!enabled) releaseOrbitLock();
        return this;
    }

    /// Cancels a pending request as well as an active lock.
    private void releaseOrbitLock() {
        @Nullable var session = lockedSession;
        lockedSession = null;
        // The session releases the platform lock before disposing the widget tree.
        if (session != null && !session.runtime().isClosed()) session.setPointerLocked(false);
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
}
