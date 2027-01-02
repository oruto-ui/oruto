package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.GradientInterpolation;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Named multi-stop gradient preset selectable inside {@link GradientEditor} and {@link GradientEditorWidget}.
@NotNullByDefault
public record GradientPreset(
        String name,
        @Unmodifiable List<ColorStop> stops,
        GradientInterpolation interpolation
) {
    /// Built-in curated presets showcasing perceptual OKLab and classic sRGB transitions.
    public static final @Unmodifiable List<GradientPreset> STANDARD_PRESETS = List.of(
            new GradientPreset("Sunset", List.of(
                    new ColorStop(0f, Color.argb8(0xfff97316)),
                    new ColorStop(0.5f, Color.argb8(0xffec4899)),
                    new ColorStop(1f, Color.argb8(0xff6366f1))),
                    GradientInterpolation.OKLAB),
            new GradientPreset("Ocean", List.of(
                    new ColorStop(0f, Color.argb8(0xff0f172a)),
                    new ColorStop(0.5f, Color.argb8(0xff0284c7)),
                    new ColorStop(1f, Color.argb8(0xff22d3ee))),
                    GradientInterpolation.OKLAB),
            new GradientPreset("Emerald", List.of(
                    new ColorStop(0f, Color.argb8(0xff064e3b)),
                    new ColorStop(0.55f, Color.argb8(0xff10b981)),
                    new ColorStop(1f, Color.argb8(0xffbbf7d0))),
                    GradientInterpolation.OKLAB),
            new GradientPreset("Spectrum", List.of(
                    new ColorStop(0f, Color.argb8(0xffef4444)),
                    new ColorStop(0.25f, Color.argb8(0xffeab308)),
                    new ColorStop(0.5f, Color.argb8(0xff22c55e)),
                    new ColorStop(0.75f, Color.argb8(0xff3b82f6)),
                    new ColorStop(1f, Color.argb8(0xffa855f7))),
                    GradientInterpolation.SRGB),
            new GradientPreset("Fade", List.of(
                    new ColorStop(0f, Color.argb8(0xff3b82f6)),
                    new ColorStop(1f, Color.argb8(0x003b82f6))),
                    GradientInterpolation.LINEAR_SRGB),
            new GradientPreset("Mono", List.of(
                    new ColorStop(0f, Color.argb8(0xff111827)),
                    new ColorStop(1f, Color.argb8(0xfff9fafb))),
                    GradientInterpolation.LINEAR_SRGB)
    );

    /// Validates non-blank name, interpolation space, and ordered stop list of length at least 2.
    public GradientPreset {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(stops, "stops");
        Objects.requireNonNull(interpolation, "interpolation");
        if (name.isBlank()) {
            throw new IllegalArgumentException("GradientPreset name must not be blank");
        }
        stops = List.copyOf(stops);
        if (stops.size() < 2) {
            throw new IllegalArgumentException("GradientPreset requires at least 2 stops");
        }
        for (int i = 1; i < stops.size(); i++) {
            if (stops.get(i).offset() < stops.get(i - 1).offset()) {
                throw new IllegalArgumentException("GradientPreset stops must be sorted by offset");
            }
        }
    }
}
