package org.glavo.oruto.core.host;

import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.GPUDeviceLostException;
import org.glavo.oruto.spi.gpu.RenderGraphStats;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.surface.Surface;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Switches permanently to the alternate presenter after loss or unavailability.
@NotNullByDefault
public final class FallbackSurfacePresenter implements SurfacePresenter {
    /// Reports whether the selected backend depends on platform dispatch.
    @Override public boolean supportsIndependentPresentation(Surface surface) {
        return (degraded ? fallback : primary).supportsIndependentPresentation(surface);
    }

    /// Preferred backend.
    private final SurfacePresenter primary;
    /// Standby backend.
    private final SurfacePresenter fallback;
    /// Visible to status observers outside the render thread.
    private volatile boolean degraded;

    /// Borrows both presenters.
    public FallbackSurfacePresenter(SurfacePresenter primary, SurfacePresenter fallback) {
        this.primary = Objects.requireNonNull(primary);
        this.fallback = Objects.requireNonNull(fallback);
    }

    /// Whether the primary backend has failed.
    public boolean isDegraded() {
        return degraded;
    }

    /// Forwards text rasterization policy to both primary and fallback presenters.
    @Override
    public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
        primary.configureText(layout, hinting);
        if (primary != fallback) fallback.configureText(layout, hinting);
    }

    /// Forwards display color configuration to both primary and fallback presenters.
    @Override
    public void configureColor(DisplayColorSpace colorSpace, float hdrHeadroom, float sdrWhiteNits,
                               ColorManagementPolicy policy, ToneMappingMode toneMapping) {
        primary.configureColor(colorSpace, hdrHeadroom, sdrWhiteNits, policy, toneMapping);
        if (primary != fallback) fallback.configureColor(colorSpace, hdrHeadroom, sdrWhiteNits, policy, toneMapping);
    }

    /// Trims both presenters without changing the fallback policy.
    @Override
    public void hibernate() {
        try {
            primary.hibernate();
        } finally {
            if (primary != fallback) fallback.hibernate();
        }
    }

    /// Reports the most recent work of the selected backend.
    @Override public @Nullable PresentationMetrics lastPresentationMetrics() {
        return (degraded ? fallback : primary).lastPresentationMetrics();
    }

    /// Reports the most recent render graph statistics of the selected backend.
    @Override public @Nullable RenderGraphStats lastRenderGraphStats() {
        return (degraded ? fallback : primary).lastRenderGraphStats();
    }

    /// Preserves pose, disjoint damage, and submission identity across backend boundaries.
    @Override public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                     @Nullable DamageRegion logicalDamage, long presentationId) {
        if (!degraded) {
            try {
                if (primary.present(surface, scene, pose, logicalDamage, presentationId)) return true;
            } catch (GPUDeviceLostException lost) {
                // A lost generation cannot accept further submissions.
            }
            degraded = true;
            logicalDamage = null;
        }
        return fallback.present(surface, scene, pose, logicalDamage, presentationId);
    }
}
