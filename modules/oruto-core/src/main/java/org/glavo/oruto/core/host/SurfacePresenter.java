package org.glavo.oruto.core.host;

import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.SceneSurfacePresenter;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.RenderGraphStats;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Synchronous presentation boundary. Calls finish using all leased resources before returning.
@FunctionalInterface
@NotNullByDefault
public interface SurfacePresenter {
    /// Releases private presentation resources on the rendering thread.
    default void hibernate() {}

    /// Updates text subpixel and hinting policy for subsequent frames.
    default void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {}

    /// Updates display color capabilities and color-management policy for subsequent frames.
    default void configureColor(DisplayColorSpace colorSpace, float hdrHeadroom, float sdrWhiteNits,
                                ColorManagementPolicy policy, ToneMappingMode toneMapping) {}

    /// Returns true on successful presentation. Null damage requests a full redraw.
    default boolean present(Surface surface, Scene scene, @Nullable Rect logicalDamage) {
        return present(surface, scene, logicalDamage == null ? null : DamageRegion.of(logicalDamage));
    }

    /// Delivers disjoint logical damage regions, defaulting to the scene commit identity.
    default boolean present(Surface surface, Scene scene, @Nullable DamageRegion logicalDamage) {
        return present(surface, scene, null, logicalDamage, scene.commitVersion());
    }

    /// Borrows the pose for the duration of this call, defaulting to the scene commit identity.
    default boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                            @Nullable DamageRegion logicalDamage) {
        return present(surface, scene, pose, logicalDamage, scene.commitVersion());
    }

    /// Submits one presentation identified independently of the logical commit.
    boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                    @Nullable DamageRegion logicalDamage, long presentationId);

    /// Whether this backend can complete presentation without the UI loop.
    default boolean supportsIndependentPresentation(Surface surface) {
        return surface.supportsIndependentPresentation();
    }

    /// Optional counters on the presenting thread.
    default @Nullable PresentationMetrics lastPresentationMetrics() { return null; }

    /// Optional concise summary of the active backend mode and transition reason for DevTools HUD telemetry.
    default @Nullable String activeBackendSummary() { return null; }

    /// Optional statistics snapshot from the latest compiled frame render graph.
    default @Nullable RenderGraphStats lastRenderGraphStats() { return null; }

    /// Adapts a backend-neutral scene presenter preserving pose, multi-rect damage, and {@code presentationId}.
    static SurfacePresenter of(SceneSurfacePresenter presenter) {
        return new SurfacePresenter() {
            /// Forwards pose, sparse damage, and submission identity without collapsing to a bounding rect.
            @Override public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                             @Nullable DamageRegion damage, long presentationId) {
                return presenter.present(surface, scene, pose, damage, presentationId);
            }

            /// Defers independent-presentation support to the scene presenter.
            @Override public boolean supportsIndependentPresentation(Surface surface) {
                return presenter.supportsIndependentPresentation(surface);
            }

            /// Reports physical work from the scene backend.
            @Override public PresentationMetrics lastPresentationMetrics() {
                return PresentationMetrics.from(presenter.lastRenderStats());
            }

            /// Forwards text rasterization policy to the scene presenter.
            @Override public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
                presenter.configureText(layout, hinting);
            }

            /// Forwards display color and tone-mapping configuration to the scene presenter.
            @Override public void configureColor(DisplayColorSpace colorSpace, float hdrHeadroom, float sdrWhiteNits,
                                                 ColorManagementPolicy policy, ToneMappingMode toneMapping) {
                presenter.configureColor(hdrHeadroom, sdrWhiteNits, toneMapping, policy);
            }

            /// Releases backend workspaces.
            @Override public void hibernate() { presenter.hibernate(); }
        };
    }
}
