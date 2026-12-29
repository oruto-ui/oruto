package org.glavo.oruto.scene.resource;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.jetbrains.annotations.NotNullByDefault;

/// Output color-management configuration consumed by scene renderers and swapchain negotiation.
///
/// @param targetColorSpace target display color space for the destination surface
/// @param targetHeadroom target peak luminance relative to SDR diffuse white ({@code >= 1.0})
/// @param sdrWhiteScale linear white multiplier applied to extended-linear outputs (for example {@code sdrWhiteNits / 80f} on Windows scRGB)
/// @param toneMapping tone-mapping operator applied when managed highlights exceed {@code targetHeadroom}
/// @param policy whether color management transforms or bypasses scene colors
/// @param sdrWhiteNits absolute luminance in nits assigned to SDR diffuse white
/// @param pqOutput whether to encode the resolved output with ST.2084 PQ on Rec.2020 primaries
@NotNullByDefault
public record SceneColorConfig(DisplayColorSpace targetColorSpace, float targetHeadroom, float sdrWhiteScale,
                               ToneMappingMode toneMapping, ColorManagementPolicy policy,
                               float sdrWhiteNits, boolean pqOutput) {
    /// Default SDR sRGB configuration using the zero-extra-pass fast path.
    public static final SceneColorConfig DEFAULT = new SceneColorConfig(
            DisplayColorSpace.SRGB, 1.0f, 1.0f, ToneMappingMode.BT2408, ColorManagementPolicy.MANAGED);

    /// Creates a non-PQ configuration using the reference 203-nit SDR white level.
    public SceneColorConfig(DisplayColorSpace targetColorSpace, float targetHeadroom, float sdrWhiteScale,
                            ToneMappingMode toneMapping, ColorManagementPolicy policy) {
        this(targetColorSpace, targetHeadroom, sdrWhiteScale, toneMapping, policy,
                Color.REFERENCE_SDR_WHITE_NITS, false);
    }

    /// Validates non-null enums and finite positive luminance parameters.
    public SceneColorConfig {
        Objects.requireNonNull(targetColorSpace, "targetColorSpace");
        Objects.requireNonNull(toneMapping, "toneMapping");
        Objects.requireNonNull(policy, "policy");
        if (!Float.isFinite(targetHeadroom) || targetHeadroom < 1.0f) {
            throw new IllegalArgumentException("targetHeadroom must be finite and >= 1.0");
        }
        if (!Float.isFinite(sdrWhiteScale) || !(sdrWhiteScale > 0.0f)) {
            throw new IllegalArgumentException("sdrWhiteScale must be finite and > 0.0");
        }
        if (!Float.isFinite(sdrWhiteNits) || !(sdrWhiteNits > 0.0f)) {
            throw new IllegalArgumentException("sdrWhiteNits must be finite and > 0.0");
        }
    }
}
