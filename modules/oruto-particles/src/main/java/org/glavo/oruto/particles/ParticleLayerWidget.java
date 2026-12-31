package org.glavo.oruto.particles;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.EffectiveViewport;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Retained widget rendering a {@link ParticleSystemController} with Zero Idle Cost and localized damage.
@NotNullByDefault
public final class ParticleLayerWidget extends ContainerWidget implements UnderlayPainter, OverlayPainter {
    /// Anti-aliasing margin added around invalidated particle bounds.
    private static final float DIRTY_OUTSET = 2.0f;

    /// Simulation controller driving particle state and emitting wake notifications.
    private final ParticleSystemController controller;
    /// Optional wrapped child widget laid out without interference.
    private final @Nullable Widget child;
    /// Active particle geometry or sprite sheet.
    private ParticleAtlas atlas = new ParticleAtlas.Geometric(ParticleAtlas.Shape.RECT);
    /// Composite blend mode used for the single {@code TriangleMesh} draw.
    private BlendMode blendMode = BlendMode.SRC_OVER;
    /// Whether particles render behind or above {@link #child}.
    private ParticlePlacement placement = ParticlePlacement.OVERLAY;
    /// Overall layer opacity in {@code [0, 1]}.
    private float opacity = 1.0f;
    /// Whether underlay rendering (and local dirty invalidation) clips to widget bounds.
    private boolean clipToBounds = true;
    /// Policy deciding whether reduced motion or e-paper suppresses simulation.
    private ParticleMotionPolicy motionPolicy = ParticleMotionPolicy.RESPECT_REDUCED_MOTION;
    /// Whether off-screen visibility pauses the ticker automatically.
    private boolean pauseWhenOffscreen = true;

    /// Last measured widget width in logical pixels.
    private float layoutWidth;
    /// Last measured widget height in logical pixels.
    private float layoutHeight;
    /// Previous frame particle bounding box used to erase expired/moved particles cleanly.
    private Rect prevDirtyBounds = Rect.EMPTY;
    /// Previous monotonic frame timestamp in nanoseconds, valid when {@link #hasLastFrame} is true.
    private long lastFrameNanos;
    /// Whether {@link #lastFrameNanos} holds a timestamp for the current active playback run.
    private boolean hasLastFrame;
    /// Whether the effective viewport currently reports zero visible pixels.
    private boolean offscreen;
    /// Whether the active environment suppresses motion under {@link #motionPolicy}.
    private boolean motionSuppressed;
    /// Whether a deferred post-commit sync of {@code activeCountSignal} is already queued.
    private boolean countSyncQueued;

    /// Frame ticker deactivated strictly whenever paused, empty, off-screen, or suppressed.
    private final FrameTicker ticker = new FrameTicker() {
        @Override
        public boolean isActive() {
            return isTickerActive();
        }

        @Override
        public void tick(long frameTimeNanos) {
            advanceFrame(frameTimeNanos);
        }
    };

    /// Creates a retained layer attached to {@code controller} with an optional wrapped child.
    ParticleLayerWidget(ParticleSystemController controller, @Nullable WidgetSource child) {
        this.controller = Objects.requireNonNull(controller, "controller");
        if (child != null) {
            this.child = child.materialize();
            children(this.child);
        } else {
            this.child = null;
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        }
        if (pauseWhenOffscreen) {
            onEffectiveViewportChanged(this::onViewportChanged);
        }
    }

    /// Returns the attached simulation controller.
    public ParticleSystemController controller() {
        return controller;
    }

    /// Replaces the particle atlas and schedules a localized repaint.
    public ParticleLayerWidget atlas(ParticleAtlas atlas) {
        checkMutation();
        Objects.requireNonNull(atlas, "atlas");
        if (!this.atlas.equals(atlas)) {
            this.atlas = atlas;
            invalidateParticleBounds();
        }
        return this;
    }

    /// Replaces the mesh blend mode and schedules a localized repaint.
    public ParticleLayerWidget blendMode(BlendMode blendMode) {
        checkMutation();
        Objects.requireNonNull(blendMode, "blendMode");
        if (this.blendMode != blendMode) {
            this.blendMode = blendMode;
            invalidateParticleBounds();
        }
        return this;
    }

    /// Selects {@link ParticlePlacement#UNDERLAY} or {@link ParticlePlacement#OVERLAY}.
    public ParticleLayerWidget placement(ParticlePlacement placement) {
        checkMutation();
        Objects.requireNonNull(placement, "placement");
        if (this.placement != placement) {
            this.placement = placement;
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Updates overall particle opacity in {@code [0, 1]}.
    public ParticleLayerWidget opacity(float opacity) {
        checkMutation();
        if (!Float.isFinite(opacity) || opacity < 0f || opacity > 1f) {
            throw new IllegalArgumentException("opacity must be in [0, 1]: " + opacity);
        }
        if (Float.compare(this.opacity, opacity) != 0) {
            this.opacity = opacity;
            invalidateParticleBounds();
        }
        return this;
    }

    /// Controls clipping of underlay particle draws and dirty invalidation regions to widget bounds.
    ///
    /// Note that {@link ParticlePlacement#OVERLAY} draws via {@link OverlayPainter}, which the scene
    /// projector always clips to widget layout bounds.
    public ParticleLayerWidget clipToBounds(boolean clipToBounds) {
        checkMutation();
        if (this.clipToBounds != clipToBounds) {
            this.clipToBounds = clipToBounds;
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Configures reduced-motion and e-paper suppression behavior.
    public ParticleLayerWidget motionPolicy(ParticleMotionPolicy motionPolicy) {
        checkMutation();
        Objects.requireNonNull(motionPolicy, "motionPolicy");
        if (this.motionPolicy != motionPolicy) {
            this.motionPolicy = motionPolicy;
            if (isMounted()) {
                syncMotionSuppression(evaluateSuppressed());
            }
        }
        return this;
    }

    /// Configures automatic ticker pausing when scrolled outside enclosing viewports.
    public ParticleLayerWidget pauseWhenOffscreen(boolean pauseWhenOffscreen) {
        checkMutation();
        if (this.pauseWhenOffscreen != pauseWhenOffscreen) {
            this.pauseWhenOffscreen = pauseWhenOffscreen;
            if (pauseWhenOffscreen) {
                onEffectiveViewportChanged(this::onViewportChanged);
            } else {
                onEffectiveViewportChanged(null);
                offscreen = false;
                wakeIfActive();
            }
        }
        return this;
    }

    /// Returns the last measured widget width in logical pixels.
    float layoutWidth() {
        return layoutWidth;
    }

    /// Returns the last measured widget height in logical pixels.
    float layoutHeight() {
        return layoutHeight;
    }

    /// Reports whether motion is currently suppressed by environment or widget animation policy.
    boolean isMotionSuppressed() {
        return motionSuppressed || evaluateSuppressed();
    }

    /// Measures the wrapped child transparently or fills available finite constraints when standalone.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        if (child != null) {
            var measured = cx.layout(child, limits, false);
            cx.place(child, 0f, 0f);
            layoutWidth = measured.width();
            layoutHeight = measured.height();
            return measured;
        }
        float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : limits.minWidth();
        float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : limits.minHeight();
        Size constrained = limits.constrain(new Size(w, h));
        layoutWidth = constrained.width();
        layoutHeight = constrained.height();
        return LayoutMetrics.of(layoutWidth, layoutHeight);
    }

    /// Delegates intrinsic sizing to the wrapped child or reports zero for standalone overlays.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return child != null ? cx.intrinsic(child) : 0f;
    }

    /// Attaches controller ownership, frame ticker, viewport observer, and motion-policy reaction.
    @Override
    protected void onMount() {
        super.onMount();
        lastFrameNanos = 0L;
        hasLastFrame = false;
        prevDirtyBounds = controller.activeBounds();
        controller.attach(this);
        runtime().addTicker(mountScope(), ticker);
        motionSuppressed = evaluateSuppressed();
        mountScope().effect(() -> {
            boolean suppressed = evaluateSuppressed();
            syncMotionSuppression(suppressed);
        });
        wakeIfActive();
    }

    /// Releases controller ownership and resets frame state on unmount.
    @Override
    protected void onUnmount() {
        MountId mountId = mountId();
        controller.detach(this, mountId);
        lastFrameNanos = 0L;
        hasLastFrame = false;
        prevDirtyBounds = Rect.EMPTY;
        offscreen = false;
        super.onUnmount();
    }

    /// Renders particles underneath the wrapped child when {@link #placement} is {@link ParticlePlacement#UNDERLAY}.
    @Override
    public void paintUnderlay(Canvas canvas, Rect localBounds) {
        if (placement == ParticlePlacement.UNDERLAY) {
            paintParticles(canvas, localBounds, clipToBounds);
        }
    }

    /// Renders particles above the wrapped child when {@link #placement} is {@link ParticlePlacement#OVERLAY}.
    @Override
    public void paintOverlay(Canvas canvas, Rect localBounds) {
        if (placement == ParticlePlacement.OVERLAY) {
            // SceneProjector already wraps OverlayPainter output in a widget-bounds clip node.
            paintParticles(canvas, localBounds, false);
        }
    }

    /// Invokes {@link ParticleRenderer#draw} when bounds are non-empty and motion is allowed.
    private void paintParticles(Canvas canvas, Rect localBounds, boolean applyClip) {
        if (localBounds.isEmpty() || isMotionSuppressed() || opacity <= 0f || controller.activeCount() == 0) {
            return;
        }
        if (applyClip) {
            canvas.withClip(localBounds, clipped -> ParticleRenderer.draw(clipped, controller, atlas, blendMode, opacity));
        } else {
            ParticleRenderer.draw(canvas, controller, atlas, blendMode, opacity);
        }
    }

    /// Called by the controller when bursts, emitters, or pause/resume mutate playback demand.
    void onControllerActivityChanged(boolean paintNeeded) {
        if (!isMounted()) {
            return;
        }
        if (paintNeeded) {
            Rect curr = controller.activeBounds();
            invalidateUnion(prevDirtyBounds, curr, false);
            prevDirtyBounds = curr;
        }
        if (isTickerActive()) {
            runtime().notifyTickerActive();
        } else {
            hasLastFrame = false;
        }
    }

    /// Called by the controller after {@link ParticleSystemController#clear()} removes live particles.
    void onControllerCleared(Rect previousBounds) {
        if (!isMounted()) {
            return;
        }
        invalidateUnion(prevDirtyBounds, previousBounds, false);
        prevDirtyBounds = Rect.EMPTY;
        hasLastFrame = false;
    }

    /// Evaluates whether the frame ticker currently needs another animation frame.
    private boolean isTickerActive() {
        return isMounted()
                && !offscreen
                && !isMotionSuppressed()
                && !controller.isPaused()
                && (controller.activeCount() > 0 || controller.hasActiveEmitters());
    }

    /// Advances simulation time on a frame tick and invalidates only the moved particle union.
    private void advanceFrame(long frameTimeNanos) {
        if (!isTickerActive()) {
            hasLastFrame = false;
            return;
        }
        float dt;
        if (!hasLastFrame) {
            dt = 0f;
            lastFrameNanos = frameTimeNanos;
            hasLastFrame = true;
        } else {
            long elapsed = Math.max(0L, frameTimeNanos - lastFrameNanos);
            dt = elapsed * 1e-9f;
            lastFrameNanos = frameTimeNanos;
        }
        if (dt <= 0f) {
            return;
        }
        boolean changed = controller.stepInternal(dt, layoutWidth, layoutHeight, false);
        if (changed) {
            Rect curr = controller.activeBounds();
            invalidateUnion(prevDirtyBounds, curr, true);
            prevDirtyBounds = curr;
        }
        if (controller.needsActiveCountSync() && !countSyncQueued) {
            countSyncQueued = true;
            runtime().scheduleAfterCommit(() -> {
                countSyncQueued = false;
                if (isMounted()) {
                    controller.syncActiveCountSignal();
                }
            });
        }
        if (!isTickerActive()) {
            hasLastFrame = false;
        }
    }

    /// Tracks viewport visibility changes and wakes the ticker cleanly when returning on screen.
    private void onViewportChanged(EffectiveViewport viewport) {
        boolean nextOffscreen = !viewport.isVisible();
        if (offscreen == nextOffscreen) {
            return;
        }
        offscreen = nextOffscreen;
        if (offscreen) {
            hasLastFrame = false;
        } else {
            hasLastFrame = false;
            wakeIfActive();
        }
    }

    /// Evaluates reduced-motion and e-paper suppression from the inherited environment.
    private boolean evaluateSuppressed() {
        if (motionPolicy == ParticleMotionPolicy.ALWAYS_RUN) {
            return false;
        }
        var env = environment();
        return !animationsEnabled() || env.get(Environment.DISPLAY_MEDIUM) == DisplayMedium.E_PAPER;
    }

    /// Applies updated motion suppression and defers clearing particles out of commit phases.
    private void syncMotionSuppression(boolean suppressed) {
        if (motionSuppressed == suppressed) {
            return;
        }
        motionSuppressed = suppressed;
        if (suppressed) {
            hasLastFrame = false;
            Rect prior = prevDirtyBounds.union(controller.activeBounds());
            runtime().scheduleAfterCommit(() -> {
                if (isMounted() && motionSuppressed) {
                    if (controller.activeCount() > 0) {
                        controller.clear();
                    } else {
                        invalidateUnion(prior, Rect.EMPTY, false);
                    }
                }
            });
        } else {
            hasLastFrame = false;
            wakeIfActive();
        }
    }

    /// Wakes the runtime when this widget's ticker becomes active while idle.
    private void wakeIfActive() {
        if (isTickerActive()) {
            runtime().notifyTickerActive();
        }
    }

    /// Invalidates the current live particle region without dirtying unrelated screen areas.
    private void invalidateParticleBounds() {
        if (isMounted()) {
            invalidateUnion(prevDirtyBounds, controller.activeBounds(), false);
        }
    }

    /// Computes {@code union(a, b)} outset by {@link #DIRTY_OUTSET} and emits localized paint damage.
    private void invalidateUnion(Rect a, Rect b, boolean fromTicker) {
        Rect dirty = a.union(b);
        if (dirty.isEmpty()) {
            return;
        }
        dirty = dirty.outset(DIRTY_OUTSET, DIRTY_OUTSET);
        if (clipToBounds || placement == ParticlePlacement.OVERLAY) {
            if (layoutWidth <= 0f || layoutHeight <= 0f) {
                return;
            }
            dirty = dirty.intersect(new Rect(0f, 0f, layoutWidth, layoutHeight));
        }
        if (!dirty.isEmpty()) {
            if (fromTicker) {
                runtime().invalidateTickerOwner(this, DirtyDomain.PAINT);
            } else {
                invalidatePaint(dirty);
            }
        }
    }
}
