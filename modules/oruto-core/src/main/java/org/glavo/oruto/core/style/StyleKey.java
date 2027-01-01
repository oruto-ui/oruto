package org.glavo.oruto.core.style;

import org.glavo.oruto.text.TextOrientation;
import org.glavo.oruto.text.Hyphens;

import org.glavo.oruto.text.FontFeature;
import org.glavo.oruto.text.FontSlant;
import org.glavo.oruto.text.FontSynthesis;
import org.glavo.oruto.text.TextDecoration;
import java.util.List;
import org.jetbrains.annotations.Unmodifiable;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.scene.SolidBrush;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Identity key defining the type, default, inheritance and invalidation cost of a style property.
@NotNullByDefault
public final class StyleKey<T> {
    /// Surface fill. Only solid brush pairs blend continuously.
    public static final StyleKey<Brush> BACKGROUND = new StyleKey<>(Brush.solid(Color.TRANSPARENT),
            DirtyDomain.PAINT, (a, b, t) -> a instanceof SolidBrush x && b instanceof SolidBrush y
                    ? Brush.solid(ValueInterpolator.COLOR.interpolate(x.color(), y.color(), t)) : b);
    /// Discrete pointer feedback inherited by descendants.
    public static final StyleKey<CursorShape> CURSOR = new StyleKey<>(CursorShape.DEFAULT,
            DirtyDomain.STYLE, null, true);
    /// Inherited text and icon color.
    public static final StyleKey<Color> FOREGROUND = new StyleKey<>(Color.BLACK,
            DirtyDomain.PAINT, ValueInterpolator.COLOR, true);
    /// Overall paint opacity.
    public static final StyleKey<Float> OPACITY = new StyleKey<>(1f, DirtyDomain.PAINT,
            (a, b, t) -> Math.clamp(ValueInterpolator.FLOAT.interpolate(a, b, t), 0f, 1f));
    /// Visual horizontal translation in logical units.
    public static final StyleKey<Float> TRANSLATE_X = new StyleKey<>(0f, DirtyDomain.PAINT, ValueInterpolator.FLOAT);
    /// Visual vertical translation in logical units.
    public static final StyleKey<Float> TRANSLATE_Y = new StyleKey<>(0f, DirtyDomain.PAINT, ValueInterpolator.FLOAT);
    /// Visual horizontal scale around the widget center.
    public static final StyleKey<Float> SCALE_X = new StyleKey<>(1f, DirtyDomain.PAINT, ValueInterpolator.FLOAT);
    /// Visual vertical scale around the widget center.
    public static final StyleKey<Float> SCALE_Y = new StyleKey<>(1f, DirtyDomain.PAINT, ValueInterpolator.FLOAT);
    /// Visual rotation in radians around the widget transform origin.
    public static final StyleKey<Float> ROTATION = new StyleKey<>(0f, DirtyDomain.PAINT, ValueInterpolator.FLOAT);
    /// Normalized pivot `(0..1, 0..1)` for visual scale and rotation, defaulting to widget center `(0.5, 0.5)`.
    public static final StyleKey<Point> TRANSFORM_ORIGIN = new StyleKey<>(new Point(0.5f, 0.5f),
            DirtyDomain.PAINT, ValueInterpolator.POINT);
    /// Per-corner rounding.
    public static final StyleKey<CornerRadii> CORNER_RADII = new StyleKey<>(CornerRadii.ZERO,
            DirtyDomain.PAINT, ValueInterpolator.RADII);
    /// Border extent in logical units.
    public static final StyleKey<Float> BORDER_WIDTH = length(0f);
    /// Border ink.
    public static final StyleKey<Color> BORDER_COLOR = new StyleKey<>(Color.TRANSPARENT,
            DirtyDomain.PAINT, ValueInterpolator.COLOR);
    /// A transparent shadow by default.
    public static final StyleKey<Shadow> SHADOW = new StyleKey<>(Shadow.outer(0, 0, 0, Color.TRANSPARENT),
            DirtyDomain.PAINT, null);
    /// Optional backdrop lens applied before the fill.
    public static final StyleKey<java.util.Optional<org.glavo.oruto.scene.OpticalGlassSpec>> OPTICAL_GLASS =
            new StyleKey<>(java.util.Optional.empty(), DirtyDomain.PAINT, null);
    /// Inset along the inline axis.
    public static final StyleKey<Float> PADDING_INLINE = length(0f);
    /// Inset along the block axis.
    public static final StyleKey<Float> PADDING_BLOCK = length(0f);
    /// Space between neighboring elements.
    public static final StyleKey<Float> GAP = length(0f);
    /// Inherited OpenType switches.
    public static final StyleKey<@Unmodifiable List<FontFeature>> FONT_FEATURES =
            new StyleKey<>(List.of(), DirtyDomain.LAYOUT, null, true);
    /// Preferred width as a percentage of normal.
    public static final StyleKey<Float> FONT_STRETCH = new StyleKey<>(100f, DirtyDomain.LAYOUT, null, true);
    /// Inherited policy for discretionary hyphens.
    public static final StyleKey<TextOrientation> TEXT_ORIENTATION =
            new StyleKey<>(TextOrientation.MIXED, DirtyDomain.LAYOUT, null, true);
    public static final StyleKey<Integer> COMBINE_DIGITS = new StyleKey<>(0, DirtyDomain.LAYOUT, null, true);
    public static final StyleKey<Hyphens> HYPHENS = new StyleKey<>(Hyphens.MANUAL, DirtyDomain.LAYOUT, null, true);
    /// Enables optical size selection.
    public static final StyleKey<Boolean> FONT_OPTICAL_SIZING = new StyleKey<>(true, DirtyDomain.LAYOUT, null, true);

    /// Ordered family names and CSS generics.
    public static final StyleKey<@Unmodifiable List<String>> FONT_FAMILY =
            new StyleKey<>(List.of("system-ui"), DirtyDomain.LAYOUT, null, true);
    /// Preferred upright, italic or oblique design.
    public static final StyleKey<FontSlant> FONT_SLANT =
            new StyleKey<>(FontSlant.NORMAL, DirtyDomain.LAYOUT, null, true);
    /// Allowed substitutes for missing weight or slant designs.
    public static final StyleKey<FontSynthesis> FONT_SYNTHESIS =
            new StyleKey<>(FontSynthesis.ALL, DirtyDomain.LAYOUT, null, true);
    /// Local text marks use the metrics of each shaped run.
    public static final StyleKey<TextDecoration> TEXT_DECORATION =
            new StyleKey<>(TextDecoration.NONE, DirtyDomain.LAYOUT, null);

    /// Inherited variable-font weight in CSS weight units.
    public static final StyleKey<Float> FONT_WEIGHT = new StyleKey<>(400f, DirtyDomain.LAYOUT,
            (a, b, t) -> Math.clamp(ValueInterpolator.FLOAT.interpolate(a, b, t), 1f, 1000f), true);
    /// Inherited font size in logical units.
    public static final StyleKey<Float> FONT_SIZE = new StyleKey<>(14f, DirtyDomain.LAYOUT,
            (a, b, t) -> Math.max(Float.MIN_NORMAL, ValueInterpolator.FLOAT.interpolate(a, b, t)), true);

    /// Initial value for absent declarations.
    private final T defaultValue;
    /// Domain affected by changes to the presentation.
    private final DirtyDomain domain;
    /// Optional transition function.
    private final @Nullable ValueInterpolator<T> interpolator;
    /// Whether a parent's value participates in the cascade.
    private final boolean inherited;

    /// Defines a non-inherited key.
    public StyleKey(T defaultValue, DirtyDomain domain, @Nullable ValueInterpolator<T> interpolator) {
        this(defaultValue, domain, interpolator, false);
    }

    /// Defines a key with explicit inheritance.
    public StyleKey(T defaultValue, DirtyDomain domain, @Nullable ValueInterpolator<T> interpolator, boolean inherited) {
        this.defaultValue = Objects.requireNonNull(defaultValue);
        this.domain = Objects.requireNonNull(domain);
        this.interpolator = interpolator;
        this.inherited = inherited;
    }

    /// Creates a nonnegative layout length.
    private static StyleKey<Float> length(float initial) {
        return new StyleKey<>(initial, DirtyDomain.LAYOUT,
                (a, b, t) -> Math.max(0f, ValueInterpolator.FLOAT.interpolate(a, b, t)));
    }

    /// Value used without a contributing declaration.
    public T defaultValue() {
        return defaultValue;
    }

    /// Domain invalidated when the presented value changes.
    public DirtyDomain domain() {
        return domain;
    }

    /// Interpolator or null for a discrete change.
    public @Nullable ValueInterpolator<T> interpolator() {
        return interpolator;
    }

    /// Returns a readable reflection-free diagnostic name for built-in keys, or {@code super.toString()}.
    public String name() {
        if (this == BACKGROUND) return "BACKGROUND";
        if (this == CURSOR) return "CURSOR";
        if (this == FOREGROUND) return "FOREGROUND";
        if (this == OPACITY) return "OPACITY";
        if (this == TRANSLATE_X) return "TRANSLATE_X";
        if (this == TRANSLATE_Y) return "TRANSLATE_Y";
        if (this == SCALE_X) return "SCALE_X";
        if (this == SCALE_Y) return "SCALE_Y";
        if (this == ROTATION) return "ROTATION";
        if (this == TRANSFORM_ORIGIN) return "TRANSFORM_ORIGIN";
        if (this == CORNER_RADII) return "CORNER_RADII";
        if (this == BORDER_WIDTH) return "BORDER_WIDTH";
        if (this == BORDER_COLOR) return "BORDER_COLOR";
        if (this == OPTICAL_GLASS) return "OPTICAL_GLASS";
        if (this == SHADOW) return "SHADOW";
        if (this == PADDING_INLINE) return "PADDING_INLINE";
        if (this == PADDING_BLOCK) return "PADDING_BLOCK";
        if (this == GAP) return "GAP";
        if (this == FONT_FEATURES) return "FONT_FEATURES";
        if (this == FONT_STRETCH) return "FONT_STRETCH";
        if (this == TEXT_ORIENTATION) return "TEXT_ORIENTATION";
        if (this == COMBINE_DIGITS) return "COMBINE_DIGITS";
        if (this == HYPHENS) return "HYPHENS";
        if (this == FONT_OPTICAL_SIZING) return "FONT_OPTICAL_SIZING";
        if (this == FONT_FAMILY) return "FONT_FAMILY";
        if (this == FONT_SLANT) return "FONT_SLANT";
        if (this == FONT_SYNTHESIS) return "FONT_SYNTHESIS";
        if (this == TEXT_DECORATION) return "TEXT_DECORATION";
        if (this == FONT_WEIGHT) return "FONT_WEIGHT";
        if (this == FONT_SIZE) return "FONT_SIZE";
        return super.toString();
    }

    /// Stable names for built-in properties in diagnostics.
    @Override public String toString() {
        return name();
    }

    /// Whether descendants inherit this property by default.
    public boolean inherited() {
        return inherited;
    }
}
