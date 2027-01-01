package org.glavo.oruto.scene;

import java.util.List;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.resource.RenderStats;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.UnmodifiableView;

/// Backend-neutral scene presenter for surfaces that support frame or region presentation.
@NotNullByDefault
public interface SceneSurfacePresenter {
    /// Releases private presentation scratch storage between frames.
    default void hibernate() {}

    /// Updates text subpixel and hinting policy for subsequent frames.
    default void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {}

    /// Updates HDR headroom, SDR white luminance, tone mapping, and color-management policy.
    default void configureColor(float targetHeadroom, float sdrWhiteNits,
                                ToneMappingMode toneMapping, ColorManagementPolicy policy) {}

    /// Renders and submits a frame using a single bounding damage rectangle, or null for a full redraw.
    default boolean present(Surface surface, Scene scene, @Nullable Rect logicalDamage) {
        return present(surface, scene, logicalDamage == null ? null : DamageRegion.of(logicalDamage));
    }

    /// Renders and submits disjoint damage regions, or null for a full redraw.
    default boolean present(Surface surface, Scene scene, @Nullable DamageRegion logicalDamage) {
        return present(surface, scene, null, logicalDamage);
    }

    /// Renders and submits a frame with an optional sampled pose and damage region.
    boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                    @Nullable DamageRegion logicalDamage);

    /// Renders and submits a frame with an explicit submission identity, defaulting to ignoring {@code presentationId}.
    default boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                            @Nullable DamageRegion logicalDamage, long presentationId) {
        return present(surface, scene, pose, logicalDamage);
    }

    /// Configures physical pixel rectangles where the primary UI pass must punch `alpha = 0`
    /// for hardware underlay planes on the next presentation.
    default void setUnderlayHolePunchRects(@UnmodifiableView List<IntRect> holePunchRects) {}

    /// Counters from the last completed presentation.
    default RenderStats lastRenderStats() {
        return RenderStats.EMPTY;
    }

    /// Whether this presenter can complete presentation independently of the UI loop.
    default boolean supportsIndependentPresentation(Surface surface) {
        return surface.supportsIndependentSoftwarePresentation();
    }
}
