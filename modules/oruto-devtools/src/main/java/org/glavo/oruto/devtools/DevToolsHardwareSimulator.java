package org.glavo.oruto.devtools;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.input.InputModality;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.surface.SoftwarePixelLayout;
import org.glavo.oruto.spi.surface.SurfaceRotation;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Holds hardware and display-medium simulation overrides extracted from {@link DevToolsSession}.
@NotNullByDefault
final class DevToolsHardwareSimulator {
    /// Active hardware simulation preset, if any.
    @Nullable HardwareSimulationPreset preset;
    /// Optional unrotated logical viewport override.
    @Nullable Size viewportOverride;
    /// Active simulated clockwise rotation.
    SurfaceRotation rotationOverride = SurfaceRotation.DEGREES_0;
    /// Optional safe-area insets override.
    @Nullable Rect safeInsetsOverride;
    /// Optional render scale override.
    @Nullable Float renderScaleOverride;
    /// Optional physical display medium override.
    @Nullable DisplayMedium displayMediumOverride;
    /// Optional input modality override.
    @Nullable InputModality inputModalityOverride;
    /// Optional controller glyph family override.
    @Nullable ControllerGlyphStyle glyphStyleOverride;
    /// Default device kind attached to virtual D-pad navigation events.
    ControllerKind virtualControllerKind = ControllerKind.ROTARY;
    /// Default simulated soft-keyboard height in logical pixels (300dp).
    static final float DEFAULT_SOFT_KEYBOARD_HEIGHT = 300f;
    /// Whether the simulated soft-keyboard occlusion bar is active.
    boolean softKeyboardEnabled;
    /// Simulated soft-keyboard occlusion height in logical pixels.
    float softKeyboardHeight = DEFAULT_SOFT_KEYBOARD_HEIGHT;
    /// Optional accessibility overrides.
    @Nullable Boolean contrast, reduced;
    /// Last laid-out simulated viewport rectangle inside the DevTools stage.
    @Nullable Rect simulatedViewportRect;
    /// Whether {@link #simulatedViewportRect} was clamped below the requested target dimensions.
    boolean simulatedViewportClipped;

    /// Applies {@code nextPreset} override fields.
    void applyPreset(HardwareSimulationPreset nextPreset) {
        preset = nextPreset;
        viewportOverride = nextPreset.viewportSize();
        rotationOverride = nextPreset.rotation();
        safeInsetsOverride = nextPreset.safeInsets();
        renderScaleOverride = nextPreset.renderScale();
        displayMediumOverride = nextPreset.displayMedium();
        inputModalityOverride = nextPreset.inputModality();
        glyphStyleOverride = nextPreset.glyphStyle();
        virtualControllerKind = nextPreset.controllerKind() != null
                ? nextPreset.controllerKind() : ControllerKind.ROTARY;
        reduced = nextPreset.reducedMotion();
        contrast = nextPreset.highContrast();
    }

    /// Resets all simulation override fields to unconstrained defaults.
    void clear() {
        preset = null;
        viewportOverride = null;
        rotationOverride = SurfaceRotation.DEGREES_0;
        safeInsetsOverride = null;
        renderScaleOverride = null;
        displayMediumOverride = null;
        inputModalityOverride = null;
        glyphStyleOverride = null;
        virtualControllerKind = ControllerKind.ROTARY;
        softKeyboardEnabled = false;
        softKeyboardHeight = DEFAULT_SOFT_KEYBOARD_HEIGHT;
        reduced = null;
        contrast = null;
        simulatedViewportRect = null;
        simulatedViewportClipped = false;
    }

    /// Returns the rotated logical viewport size currently simulated, or {@code null} when unconstrained.
    @Nullable Size effectiveViewport() {
        if (viewportOverride == null) return null;
        return rotationOverride.swapsAxes()
                ? new Size(viewportOverride.height(), viewportOverride.width())
                : viewportOverride;
    }

    /// Validates and sets the unrotated simulated viewport size.
    void setViewport(@Nullable Size size) {
        if (size != null && (!(size.width() > 0f) || !(size.height() > 0f)
                || !Float.isFinite(size.width()) || !Float.isFinite(size.height()))) {
            throw new IllegalArgumentException("viewportSize must be positive and finite, got " + size);
        }
        viewportOverride = size;
    }

    /// Validates and sets the simulated render scale.
    void setRenderScale(@Nullable Float scale) {
        if (scale != null && (!(scale > 0f) || !Float.isFinite(scale))) {
            throw new IllegalArgumentException("renderScale must be positive and finite, got " + scale);
        }
        renderScaleOverride = scale;
    }

    /// Sets the simulated clockwise surface rotation.
    void setRotation(SurfaceRotation rotation) {
        rotationOverride = Objects.requireNonNull(rotation, "rotation");
    }

    /// Returns the active software pixel layout hint, if provided by the current preset.
    @Nullable SoftwarePixelLayout pixelLayoutHint() {
        return preset == null ? null : preset.pixelLayoutHint();
    }
}
