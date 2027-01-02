package org.glavo.oruto.theme.material3;

import java.util.Objects;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.PropertyKey;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.HitShape;
import org.glavo.oruto.core.spec.WidgetDirective;
import org.glavo.oruto.widgets.IconButtonShape;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Zero-wrapper directive and sparse property facade attaching Material Design 3 Expressive styling
/// options directly to neutral widget specifications and retained widgets.
@NotNullByDefault
public final class M3Styles {
    /// Sparse key for button resting silhouette shape.
    static final PropertyKey<M3ButtonShape> BUTTON_SHAPE = new PropertyKey<>();
    /// Sparse key for icon button horizontal width tier.
    static final PropertyKey<M3IconButtonWidth> ICON_BUTTON_WIDTH = new PropertyKey<>();
    /// Sparse key for slider track thickness tier.
    static final PropertyKey<M3SliderTrackSize> SLIDER_TRACK_SIZE = new PropertyKey<>();
    /// Sparse key for slider inset icon glyph.
    static final PropertyKey<StandardIcon> SLIDER_INSET_ICON = new PropertyKey<>();
    /// Sparse key for progress indicator geometry style.
    static final PropertyKey<M3ProgressStyle> PROGRESS_STYLE = new PropertyKey<>();
    /// Sparse key for wavy progress wavelength in logical dp.
    static final PropertyKey<Float> PROGRESS_WAVELENGTH = new PropertyKey<>();
    /// Sparse key for wavy progress peak amplitude in logical dp.
    static final PropertyKey<Float> PROGRESS_AMPLITUDE = new PropertyKey<>();
    /// Sparse key for menu color presentation style (`STANDARD` or `VIBRANT`).
    static final PropertyKey<M3MenuStyle> MENU_STYLE = new PropertyKey<>();
    /// Sparse key toggling Expressive grouped card rendering for menus.
    static final PropertyKey<Boolean> MENU_GROUPED = new PropertyKey<>();

    /// Static facade only.
    private M3Styles() {}

    /// Attaches a resting silhouette shape (`ROUND` or `SQUARE`) to buttons and toggle buttons.
    public static WidgetDirective buttonShape(M3ButtonShape shape) {
        Objects.requireNonNull(shape, "shape");
        return widget -> applyProperty(widget, BUTTON_SHAPE, shape == M3ButtonShape.ROUND ? null : shape, false);
    }

    /// Attaches an Expressive width tier (`NARROW`, `DEFAULT`, or `WIDE`) to icon buttons.
    public static WidgetDirective iconButtonWidth(M3IconButtonWidth width) {
        Objects.requireNonNull(width, "width");
        return widget -> {
            applyProperty(widget, ICON_BUTTON_WIDTH, width == M3IconButtonWidth.DEFAULT ? null : width, true);
            if (widget instanceof IconButtonWidget iconButton) {
                syncIconButtonHitShape(iconButton, width);
            }
        };
    }

    /// Attaches an Expressive 5-tier track thickness preset to sliders and range sliders.
    public static WidgetDirective sliderTrackSize(M3SliderTrackSize size) {
        Objects.requireNonNull(size, "size");
        return widget -> applyProperty(widget, SLIDER_TRACK_SIZE, size, true);
    }

    /// Attaches or clears an inset glyph rendered inside slider tracks of `24dp` thickness or larger.
    public static WidgetDirective sliderInsetIcon(@Nullable StandardIcon icon) {
        return widget -> applyProperty(widget, SLIDER_INSET_ICON, icon, false);
    }

    /// Attaches a progress indicator style (`FLAT` or `WAVY`) to linear and circular progress widgets.
    public static WidgetDirective progressStyle(M3ProgressStyle style) {
        Objects.requireNonNull(style, "style");
        return widget -> applyProperty(widget, PROGRESS_STYLE, style == M3ProgressStyle.FLAT ? null : style, true);
    }

    /// Overrides the sinusoidal wavelength (in logical dp) for wavy progress indicators.
    public static WidgetDirective progressWavelength(float wavelength) {
        if (!Float.isFinite(wavelength) || wavelength <= 0f) {
            throw new IllegalArgumentException("wavelength must be finite and > 0");
        }
        return widget -> applyProperty(widget, PROGRESS_WAVELENGTH, wavelength, true);
    }

    /// Overrides the sinusoidal peak amplitude (in logical dp) for wavy progress indicators.
    public static WidgetDirective progressAmplitude(float amplitude) {
        if (!Float.isFinite(amplitude) || amplitude < 0f) {
            throw new IllegalArgumentException("amplitude must be finite and >= 0");
        }
        return widget -> applyProperty(widget, PROGRESS_AMPLITUDE, amplitude, true);
    }

    /// Attaches a menu color presentation style (`STANDARD` or `VIBRANT`) to menus and exposed dropdowns.
    public static WidgetDirective menuStyle(M3MenuStyle style) {
        Objects.requireNonNull(style, "style");
        return widget -> applyProperty(widget, MENU_STYLE, style == M3MenuStyle.STANDARD ? null : style, false);
    }

    /// Enables or disables Expressive grouped card rendering for menus partitioned at separators.
    public static WidgetDirective menuGrouped(boolean grouped) {
        return widget -> applyProperty(widget, MENU_GROUPED, grouped ? Boolean.TRUE : null, true);
    }

    /// Reads the configured button shape, defaulting to {@link M3ButtonShape#ROUND} with zero allocations.
    public static M3ButtonShape buttonShape(Widget widget) {
        @Nullable M3ButtonShape value = widget.property(BUTTON_SHAPE);
        return value != null ? value : M3ButtonShape.ROUND;
    }

    /// Reads the configured icon button width tier, defaulting to {@link M3IconButtonWidth#DEFAULT}.
    public static M3IconButtonWidth iconButtonWidth(Widget widget) {
        @Nullable M3IconButtonWidth value = widget.property(ICON_BUTTON_WIDTH);
        return value != null ? value : M3IconButtonWidth.DEFAULT;
    }

    /// Reads the configured slider track thickness tier, or `null` when using the default `16dp`/`44dp` layout.
    public static @Nullable M3SliderTrackSize sliderTrackSize(Widget widget) {
        return widget.property(SLIDER_TRACK_SIZE);
    }

    /// Reads the optional inset icon configured on a slider, or `null` when unset.
    public static @Nullable StandardIcon sliderInsetIcon(Widget widget) {
        return widget.property(SLIDER_INSET_ICON);
    }

    /// Reads the configured progress indicator style, defaulting to {@link M3ProgressStyle#FLAT}.
    public static M3ProgressStyle progressStyle(Widget widget) {
        @Nullable M3ProgressStyle value = widget.property(PROGRESS_STYLE);
        return value != null ? value : M3ProgressStyle.FLAT;
    }

    /// Reads the configured wavy progress wavelength in logical dp, or {@code defaultValue} when unset.
    public static float progressWavelength(Widget widget, float defaultValue) {
        @Nullable Float value = widget.property(PROGRESS_WAVELENGTH);
        return value != null ? value : defaultValue;
    }

    /// Reads the configured wavy progress peak amplitude in logical dp, or {@code defaultValue} when unset.
    public static float progressAmplitude(Widget widget, float defaultValue) {
        @Nullable Float value = widget.property(PROGRESS_AMPLITUDE);
        return value != null ? value : defaultValue;
    }

    /// Reads the configured menu color style, defaulting to {@link M3MenuStyle#STANDARD}.
    public static M3MenuStyle menuStyle(Widget widget) {
        @Nullable M3MenuStyle value = widget.property(MENU_STYLE);
        return value != null ? value : M3MenuStyle.STANDARD;
    }

    /// Reads whether Expressive grouped card rendering is enabled on {@code widget}.
    public static boolean menuGrouped(Widget widget) {
        return Boolean.TRUE.equals(widget.property(MENU_GROUPED));
    }

    /// Synchronizes an icon button's hit mask with its active width tier and shape silhouette.
    static void syncIconButtonHitShape(IconButtonWidget button, M3IconButtonWidth width) {
        if (width == M3IconButtonWidth.DEFAULT) {
            button.hitShape(button.shape() == IconButtonShape.CIRCLE ? HitShape.inscribedCircle() : null);
        } else {
            // Non-square targets paint a full capsule or rounded rectangle rather than an inscribed circle.
            button.hitShape(button.shape() == IconButtonShape.CIRCLE
                    ? HitShape.capsule()
                    : HitShape.roundedRect(Material3ShapeScale.DEFAULT.medium()));
        }
    }

    /// Updates a sparse widget property and invalidates layout when geometry may change.
    private static <T> void applyProperty(Widget widget, PropertyKey<T> key, @Nullable T value, boolean affectsLayout) {
        if (Objects.equals(widget.property(key), value)) return;
        widget.setProperty(key, value);
        if (affectsLayout) widget.markDirty(DirtyDomain.LAYOUT);
    }
}
