package org.glavo.oruto.devtools;

import java.util.List;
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
import org.jetbrains.annotations.Unmodifiable;

/// Immutable hardware and display-medium simulation profile applied inside {@link DevToolsSession}.
@NotNullByDefault
public record HardwareSimulationPreset(
        String id,
        String label,
        @Nullable Size viewportSize,
        SurfaceRotation rotation,
        @Nullable Rect safeInsets,
        @Nullable Float renderScale,
        @Nullable DisplayMedium displayMedium,
        @Nullable SoftwarePixelLayout pixelLayoutHint,
        @Nullable InputModality inputModality,
        @Nullable ControllerGlyphStyle glyphStyle,
        @Nullable ControllerKind controllerKind,
        @Nullable Boolean reducedMotion,
        @Nullable Boolean highContrast,
        int simulatedDelayMillis
) {
    /// Embedded 320x240 RGB565 panel paired with a rotary encoder.
    public static final HardwareSimulationPreset EMBEDDED_320X240_ROTARY =
            builder("embedded-320x240-rotary", "320×240 Rotary")
                    .viewportSize(new Size(320f, 240f))
                    .rotation(SurfaceRotation.DEGREES_0)
                    .renderScale(1f)
                    .displayMedium(DisplayMedium.STANDARD)
                    .pixelLayoutHint(SoftwarePixelLayout.RGB565)
                    .inputModality(InputModality.GAMEPAD)
                    .glyphStyle(ControllerGlyphStyle.GENERIC)
                    .controllerKind(ControllerKind.ROTARY)
                    .simulatedDelayMillis(0)
                    .build();

    /// Bistable 400x300 e-paper panel enforcing reduced motion, high contrast, and refresh latency.
    public static final HardwareSimulationPreset E_PAPER_400X300 =
            builder("epaper-400x300", "E-Paper")
                    .viewportSize(new Size(400f, 300f))
                    .rotation(SurfaceRotation.DEGREES_0)
                    .renderScale(1f)
                    .displayMedium(DisplayMedium.E_PAPER)
                    .pixelLayoutHint(SoftwarePixelLayout.L8_UNORM)
                    .reducedMotion(true)
                    .highContrast(true)
                    .simulatedDelayMillis(120)
                    .build();

    /// 128x64 monochrome 1-bit OLED / e-paper panel previewing MSB-first {@code I1} packing and crisp legibility.
    public static final HardwareSimulationPreset OLED_128X64_I1 =
            builder("oled-128x64-i1", "128×64 I1")
                    .viewportSize(new Size(128f, 64f))
                    .rotation(SurfaceRotation.DEGREES_0)
                    .renderScale(1f)
                    .displayMedium(DisplayMedium.OLED)
                    .pixelLayoutHint(SoftwarePixelLayout.I1)
                    .reducedMotion(true)
                    .highContrast(true)
                    .simulatedDelayMillis(0)
                    .build();

    /// 400x300 16-level grayscale e-paper panel previewing MSB-first {@code I4} dithering and GC16 refreshes.
    public static final HardwareSimulationPreset E_PAPER_400X300_I4 =
            builder("epaper-400x300-i4", "E-Paper I4")
                    .viewportSize(new Size(400f, 300f))
                    .rotation(SurfaceRotation.DEGREES_0)
                    .renderScale(1f)
                    .displayMedium(DisplayMedium.E_PAPER)
                    .pixelLayoutHint(SoftwarePixelLayout.I4)
                    .reducedMotion(true)
                    .highContrast(true)
                    .simulatedDelayMillis(120)
                    .build();

    /// 720p OLED handheld gaming profile with Steam Deck glyph prompts.
    public static final HardwareSimulationPreset HANDHELD_720P_GAMEPAD =
            builder("handheld-720p-gamepad", "720p Gamepad")
                    .viewportSize(new Size(1280f, 720f))
                    .rotation(SurfaceRotation.DEGREES_0)
                    .displayMedium(DisplayMedium.OLED)
                    .inputModality(InputModality.GAMEPAD)
                    .glyphStyle(ControllerGlyphStyle.STEAM_DECK)
                    .controllerKind(ControllerKind.GAMEPAD)
                    .simulatedDelayMillis(0)
                    .build();

    /// 480x320 touch panel rotated 90 degrees clockwise to 320x480 portrait with top/bottom safe insets.
    public static final HardwareSimulationPreset PORTRAIT_90_TOUCH =
            builder("portrait-90-touch", "90° Portrait")
                    .viewportSize(new Size(480f, 320f))
                    .rotation(SurfaceRotation.DEGREES_90)
                    .safeInsets(new Rect(0f, 12f, 0f, 12f))
                    .displayMedium(DisplayMedium.STANDARD)
                    .inputModality(InputModality.TOUCH)
                    .simulatedDelayMillis(0)
                    .build();

    /// 960x540 TV overscan profile driven by a directional remote control.
    public static final HardwareSimulationPreset TV_REMOTE_OVERSCAN =
            builder("tv-remote-overscan", "TV Remote")
                    .viewportSize(new Size(960f, 540f))
                    .rotation(SurfaceRotation.DEGREES_0)
                    .safeInsets(new Rect(36f, 24f, 36f, 24f))
                    .displayMedium(DisplayMedium.STANDARD)
                    .inputModality(InputModality.GAMEPAD)
                    .glyphStyle(ControllerGlyphStyle.GENERIC)
                    .controllerKind(ControllerKind.REMOTE)
                    .simulatedDelayMillis(0)
                    .build();

    /// Ordered collection of curated built-in hardware simulation presets.
    public static final @Unmodifiable List<HardwareSimulationPreset> BUILT_IN = List.of(
            EMBEDDED_320X240_ROTARY,
            E_PAPER_400X300,
            OLED_128X64_I1,
            E_PAPER_400X300_I4,
            HANDHELD_720P_GAMEPAD,
            PORTRAIT_90_TOUCH,
            TV_REMOTE_OVERSCAN
    );

    /// Validates preset identifiers, positive finite dimensions/scales, rotation, and latency bounds.
    public HardwareSimulationPreset {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(rotation, "rotation");
        if (id.isBlank()) throw new IllegalArgumentException("Preset id must not be blank");
        if (label.isBlank()) throw new IllegalArgumentException("Preset label must not be blank");
        if (viewportSize != null && (!(viewportSize.width() > 0f) || !(viewportSize.height() > 0f)
                || !Float.isFinite(viewportSize.width()) || !Float.isFinite(viewportSize.height()))) {
            throw new IllegalArgumentException("viewportSize must be positive and finite, got " + viewportSize);
        }
        if (renderScale != null && (!(renderScale > 0f) || !Float.isFinite(renderScale))) {
            throw new IllegalArgumentException("renderScale must be positive and finite, got " + renderScale);
        }
        if (simulatedDelayMillis < 0 || simulatedDelayMillis > 150) {
            throw new IllegalArgumentException("simulatedDelayMillis must be in [0, 150], got " + simulatedDelayMillis);
        }
    }

    /// Returns the logical viewport dimensions after applying {@link #rotation}, or {@code null} if unconstrained.
    public @Nullable Size effectiveLogicalViewport() {
        if (viewportSize == null) return null;
        return rotation.swapsAxes()
                ? new Size(viewportSize.height(), viewportSize.width())
                : viewportSize;
    }

    /// Returns a copy with {@link #rotation} replaced by {@code nextRotation}.
    public HardwareSimulationPreset withRotation(SurfaceRotation nextRotation) {
        Objects.requireNonNull(nextRotation, "nextRotation");
        if (rotation == nextRotation) return this;
        return new HardwareSimulationPreset(id, label, viewportSize, nextRotation, safeInsets, renderScale,
                displayMedium, pixelLayoutHint, inputModality, glyphStyle, controllerKind,
                reducedMotion, highContrast, simulatedDelayMillis);
    }

    /// Creates a fluent builder for a custom simulation preset.
    public static Builder builder(String id, String label) {
        return new Builder(id, label);
    }

    /// Fluent builder for custom {@link HardwareSimulationPreset} instances.
    @NotNullByDefault
    public static final class Builder {
        /// Preset identifier.
        private final String id;
        /// Display label shown in simulator controls.
        private final String label;
        /// Optional unrotated logical viewport size.
        private @Nullable Size viewportSize;
        /// Scanout rotation applied to {@link #viewportSize}.
        private SurfaceRotation rotation = SurfaceRotation.DEGREES_0;
        /// Optional safe-area insets override.
        private @Nullable Rect safeInsets;
        /// Optional logical-to-physical scale override.
        private @Nullable Float renderScale;
        /// Optional physical display medium override.
        private @Nullable DisplayMedium displayMedium;
        /// Optional software framebuffer layout metadata hint.
        private @Nullable SoftwarePixelLayout pixelLayoutHint;
        /// Optional input modality override.
        private @Nullable InputModality inputModality;
        /// Optional controller glyph family override.
        private @Nullable ControllerGlyphStyle glyphStyle;
        /// Optional default virtual controller kind.
        private @Nullable ControllerKind controllerKind;
        /// Optional reduced-motion override.
        private @Nullable Boolean reducedMotion;
        /// Optional high-contrast override.
        private @Nullable Boolean highContrast;
        /// Simulated presentation delay in milliseconds ({@code 0..150}).
        private int simulatedDelayMillis;

        /// Starts a builder with the required preset ID and label.
        private Builder(String id, String label) {
            this.id = Objects.requireNonNull(id, "id");
            this.label = Objects.requireNonNull(label, "label");
        }

        /// Sets the optional unrotated logical viewport dimensions.
        public Builder viewportSize(@Nullable Size viewportSize) {
            this.viewportSize = viewportSize;
            return this;
        }

        /// Sets the simulated clockwise surface rotation.
        public Builder rotation(SurfaceRotation rotation) {
            this.rotation = Objects.requireNonNull(rotation, "rotation");
            return this;
        }

        /// Sets optional safe-area insets.
        public Builder safeInsets(@Nullable Rect safeInsets) {
            this.safeInsets = safeInsets;
            return this;
        }

        /// Sets the optional render scale override.
        public Builder renderScale(@Nullable Float renderScale) {
            this.renderScale = renderScale;
            return this;
        }

        /// Sets the optional display medium override.
        public Builder displayMedium(@Nullable DisplayMedium displayMedium) {
            this.displayMedium = displayMedium;
            return this;
        }

        /// Sets the optional software pixel layout hint displayed in the bezel badge.
        public Builder pixelLayoutHint(@Nullable SoftwarePixelLayout pixelLayoutHint) {
            this.pixelLayoutHint = pixelLayoutHint;
            return this;
        }

        /// Sets the optional input modality override.
        public Builder inputModality(@Nullable InputModality inputModality) {
            this.inputModality = inputModality;
            return this;
        }

        /// Sets the optional controller glyph family override.
        public Builder glyphStyle(@Nullable ControllerGlyphStyle glyphStyle) {
            this.glyphStyle = glyphStyle;
            return this;
        }

        /// Sets the optional default virtual controller kind.
        public Builder controllerKind(@Nullable ControllerKind controllerKind) {
            this.controllerKind = controllerKind;
            return this;
        }

        /// Sets the optional reduced-motion override.
        public Builder reducedMotion(@Nullable Boolean reducedMotion) {
            this.reducedMotion = reducedMotion;
            return this;
        }

        /// Sets the optional high-contrast override.
        public Builder highContrast(@Nullable Boolean highContrast) {
            this.highContrast = highContrast;
            return this;
        }

        /// Sets the simulated presentation delay in milliseconds ({@code 0..150}).
        public Builder simulatedDelayMillis(int millis) {
            this.simulatedDelayMillis = millis;
            return this;
        }

        /// Validates and creates the immutable preset.
        public HardwareSimulationPreset build() {
            return new HardwareSimulationPreset(id, label, viewportSize, rotation, safeInsets, renderScale,
                    displayMedium, pixelLayoutHint, inputModality, glyphStyle, controllerKind,
                    reducedMotion, highContrast, simulatedDelayMillis);
        }
    }
}
