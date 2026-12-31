package org.glavo.oruto.particles;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.scene.BlendMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link ParticleLayerWidget}.
@NotNullByDefault
public final class ParticleLayer extends AbstractWidgetSpec<ParticleLayer> {
    /// Simulation controller driving particle state.
    private final ParticleSystemController controller;
    /// Optional wrapped child widget specification.
    private final @Nullable WidgetSpec child;
    /// Particle geometry or sprite-sheet configuration.
    private final ParticleAtlas atlas;
    /// Composite blend mode used when emitting the single {@code TriangleMesh}.
    private final BlendMode blendMode;
    /// Render ordering relative to {@link #child}.
    private final ParticlePlacement placement;
    /// Overall layer opacity in {@code [0, 1]}.
    private final float opacity;
    /// Whether underlay rendering and local dirty invalidation clip to widget bounds.
    private final boolean clipToBounds;
    /// Accessibility and e-paper motion policy.
    private final ParticleMotionPolicy motionPolicy;
    /// Whether off-screen visibility automatically pauses the frame ticker.
    private final boolean pauseWhenOffscreen;

    /// Constructs a full immutable particle-layer specification.
    private ParticleLayer(WidgetModifiers modifiers, ParticleSystemController controller, @Nullable WidgetSpec child,
                          ParticleAtlas atlas, BlendMode blendMode, ParticlePlacement placement, float opacity,
                          boolean clipToBounds, ParticleMotionPolicy motionPolicy, boolean pauseWhenOffscreen) {
        super(modifiers);
        this.controller = Objects.requireNonNull(controller, "controller");
        this.child = child;
        this.atlas = Objects.requireNonNull(atlas, "atlas");
        this.blendMode = Objects.requireNonNull(blendMode, "blendMode");
        this.placement = Objects.requireNonNull(placement, "placement");
        if (!Float.isFinite(opacity) || opacity < 0f || opacity > 1f) {
            throw new IllegalArgumentException("opacity must be in [0, 1]: " + opacity);
        }
        this.opacity = opacity;
        this.clipToBounds = clipToBounds;
        this.motionPolicy = Objects.requireNonNull(motionPolicy, "motionPolicy");
        this.pauseWhenOffscreen = pauseWhenOffscreen;
    }

    /// Creates a standalone passthrough particle layer bound to {@code controller}.
    public static ParticleLayer of(ParticleSystemController controller) {
        return new ParticleLayer(
                WidgetModifiers.EMPTY, controller, null,
                new ParticleAtlas.Geometric(ParticleAtlas.Shape.RECT),
                BlendMode.SRC_OVER, ParticlePlacement.OVERLAY, 1.0f, true,
                ParticleMotionPolicy.RESPECT_REDUCED_MOTION, true);
    }

    /// Wraps {@code child} with a particle layer without altering its layout or hit-test bounds.
    public static ParticleLayer wrap(ParticleSystemController controller, WidgetSpec child) {
        return new ParticleLayer(
                WidgetModifiers.EMPTY, controller, Objects.requireNonNull(child, "child"),
                new ParticleAtlas.Geometric(ParticleAtlas.Shape.RECT),
                BlendMode.SRC_OVER, ParticlePlacement.OVERLAY, 1.0f, true,
                ParticleMotionPolicy.RESPECT_REDUCED_MOTION, true);
    }

    /// Returns a copy configured with {@code atlas}.
    public ParticleLayer atlas(ParticleAtlas atlas) {
        return new ParticleLayer(modifiers, controller, child, atlas, blendMode, placement, opacity,
                clipToBounds, motionPolicy, pauseWhenOffscreen);
    }

    /// Returns a copy configured with {@code blendMode}.
    public ParticleLayer blendMode(BlendMode blendMode) {
        return new ParticleLayer(modifiers, controller, child, atlas, blendMode, placement, opacity,
                clipToBounds, motionPolicy, pauseWhenOffscreen);
    }

    /// Returns a copy selecting {@link ParticlePlacement#UNDERLAY} or {@link ParticlePlacement#OVERLAY}.
    public ParticleLayer placement(ParticlePlacement placement) {
        return new ParticleLayer(modifiers, controller, child, atlas, blendMode, placement, opacity,
                clipToBounds, motionPolicy, pauseWhenOffscreen);
    }

    /// Returns a copy overriding overall particle opacity in {@code [0, 1]}.
    public ParticleLayer layerOpacity(float opacity) {
        return new ParticleLayer(modifiers, controller, child, atlas, blendMode, placement, opacity,
                clipToBounds, motionPolicy, pauseWhenOffscreen);
    }

    /// Returns a copy controlling bounds clipping for underlay rendering and dirty invalidation.
    public ParticleLayer clipToBounds(boolean clipToBounds) {
        return new ParticleLayer(modifiers, controller, child, atlas, blendMode, placement, opacity,
                clipToBounds, motionPolicy, pauseWhenOffscreen);
    }

    /// Returns a copy setting {@link ParticleMotionPolicy}.
    public ParticleLayer motionPolicy(ParticleMotionPolicy motionPolicy) {
        return new ParticleLayer(modifiers, controller, child, atlas, blendMode, placement, opacity,
                clipToBounds, motionPolicy, pauseWhenOffscreen);
    }

    /// Returns a copy controlling automatic ticker pausing when scrolled off-screen.
    public ParticleLayer pauseWhenOffscreen(boolean pauseWhenOffscreen) {
        return new ParticleLayer(modifiers, controller, child, atlas, blendMode, placement, opacity,
                clipToBounds, motionPolicy, pauseWhenOffscreen);
    }

    @Override
    protected ParticleLayer withModifiers(WidgetModifiers next) {
        return new ParticleLayer(next, controller, child, atlas, blendMode, placement, opacity,
                clipToBounds, motionPolicy, pauseWhenOffscreen);
    }

    @Override
    protected Widget createWidget() {
        var widget = new ParticleLayerWidget(controller, child);
        widget.atlas(atlas)
                .blendMode(blendMode)
                .placement(placement)
                .opacity(opacity)
                .clipToBounds(clipToBounds)
                .motionPolicy(motionPolicy)
                .pauseWhenOffscreen(pauseWhenOffscreen);
        return widget;
    }
}
