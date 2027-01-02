package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.scene.composition.CompositionCurve;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Named easing preset selectable inside {@link CurveEditor} and {@link CurveEditorWidget}.
@NotNullByDefault
public record CurvePreset(String name, CompositionCurve.CubicBezier bezier) {
    /// Built-in standard easing presets covering CSS, Material Design 3, and overshoot motion.
    public static final @Unmodifiable List<CurvePreset> STANDARD_PRESETS = List.of(
            new CurvePreset("Linear", new CompositionCurve.CubicBezier(0f, 0f, 1f, 1f)),
            new CurvePreset("Ease", CompositionCurve.CubicBezier.EASE),
            new CurvePreset("Ease In", CompositionCurve.CubicBezier.EASE_IN),
            new CurvePreset("Ease Out", CompositionCurve.CubicBezier.EASE_OUT),
            new CurvePreset("Ease In-Out", CompositionCurve.CubicBezier.EASE_IN_OUT),
            new CurvePreset("Material Standard", new CompositionCurve.CubicBezier(0.2f, 0f, 0f, 1f)),
            new CurvePreset("Material Emphasized", new CompositionCurve.CubicBezier(0.05f, 0.7f, 0.1f, 1f)),
            new CurvePreset("Anticipate/Overshoot", new CompositionCurve.CubicBezier(0.36f, -0.28f, 0.64f, 1.28f))
    );

    /// Validates non-blank label and Bezier curve.
    public CurvePreset {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(bezier, "bezier");
        if (name.isBlank()) {
            throw new IllegalArgumentException("CurvePreset name must not be blank");
        }
    }

    /// Converts this preset into an equivalent two-keyframe {@link CurveModel}.
    public CurveModel toCurveModel() {
        return CurveModel.fromBezier(bezier);
    }
}
