package org.glavo.oruto.core.host;

import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.render.cpu.CpuSurfacePresenter;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.tree.Scene;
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
    boolean present(Surface surface, Scene scene, @Nullable Rect logicalDamage);

    /// Delivers logical regions to capable backends and a bounding rectangle to legacy presenters.
    default boolean present(Surface surface, Scene scene, @Nullable DamageRegion logicalDamage) {
        return present(surface, scene, logicalDamage == null ? null : logicalDamage.bounds());
    }

    /// Borrows the pose for the duration of this call.
    default boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                            @Nullable DamageRegion logicalDamage) {
        return present(surface, scene, logicalDamage);
    }

    /// Identifies an individual submission independently of the logical commit.
    default boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                            @Nullable DamageRegion logicalDamage, long presentationId) {
        return present(surface, scene, pose, logicalDamage);
    }

    /// Adapter for backends that consume sampled presentations.
    @FunctionalInterface
    @NotNullByDefault
    interface Sampled extends SurfacePresenter {
        /// Uses the commit identity for legacy calls.
        @Override default boolean present(Surface surface, Scene scene, @Nullable Rect damage) {
            return present(surface, scene, null, damage == null ? null : DamageRegion.of(damage));
        }

        /// Uses the commit identity when no submission ID was supplied.
        @Override default boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                          @Nullable DamageRegion damage) {
            return present(surface, scene, pose, damage, scene.commitVersion());
        }

        /// Submits one sampled presentation.
        @Override boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                  @Nullable DamageRegion damage, long presentationId);
    }

    /// Whether this backend can complete presentation without the UI loop.
    default boolean supportsIndependentPresentation(Surface surface) {
        return surface.supportsIndependentPresentation();
    }

    /// Optional counters on the presenting thread.
    default @Nullable PresentationMetrics lastPresentationMetrics() { return null; }

    /// Adapts a software presenter without losing sparse damage or diagnostics.
    static SurfacePresenter cpu(CpuSurfacePresenter cpu) {
        return new SurfacePresenter() {
            /// Forwards legacy damage.
            @Override public boolean present(Surface surface, Scene scene, @Nullable Rect damage) {
                return cpu.present(surface, scene, damage);
            }

            /// Forwards all changed rectangles.
            @Override public boolean present(Surface surface, Scene scene, @Nullable DamageRegion damage) {
                return cpu.present(surface, scene, damage);
            }

            /// Preserves sampled decorators.
            @Override public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                             @Nullable DamageRegion damage) {
                return cpu.present(surface, scene, pose, damage);
            }

            /// Uses the software path even when the surface also hosts native swapchains.
            @Override public boolean supportsIndependentPresentation(Surface surface) {
                return surface.supportsIndependentSoftwarePresentation();
            }

            /// Reports physical work from the software backend.
            @Override public PresentationMetrics lastPresentationMetrics() {
                return PresentationMetrics.from(cpu.lastRenderStats());
            }

            /// Forwards text rasterization policy to the software presenter.
            @Override public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
                cpu.configureText(layout, hinting);
            }

            /// Forwards display color and tone-mapping configuration to the software presenter.
            @Override public void configureColor(DisplayColorSpace colorSpace, float hdrHeadroom, float sdrWhiteNits,
                                                 ColorManagementPolicy policy, ToneMappingMode toneMapping) {
                cpu.configureColor(hdrHeadroom, sdrWhiteNits, toneMapping, policy);
            }

            /// Releases software workspaces.
            @Override public void hibernate() { cpu.hibernate(); }
        };
    }
}
