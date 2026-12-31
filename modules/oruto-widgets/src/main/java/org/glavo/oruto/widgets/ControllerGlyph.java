package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.spi.controller.ConfirmButtonPolicy;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.GamepadAxis;
import org.glavo.oruto.spi.controller.GamepadButton;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative spec materializing a pure-vector {@link ControllerGlyphWidget}.
@NotNullByDefault
public final class ControllerGlyph extends AbstractWidgetSpec<ControllerGlyph> {
    /// Semantic action target when bound by action.
    private final @Nullable UINavigationAction action;
    /// Physical button target when bound by button.
    private final @Nullable GamepadButton button;
    /// Analog axis target when bound by axis.
    private final @Nullable GamepadAxis axis;
    /// Logical badge height in dp.
    private final float size;
    /// Optional explicit glyph style override.
    private final @Nullable ControllerGlyphStyle styleOverride;
    /// Optional explicit confirm-button policy override.
    private final @Nullable ConfirmButtonPolicy policyOverride;

    /// Stores immutable glyph configuration and base modifiers.
    private ControllerGlyph(@Nullable UINavigationAction action,
                            @Nullable GamepadButton button,
                            @Nullable GamepadAxis axis,
                            float size,
                            @Nullable ControllerGlyphStyle styleOverride,
                            @Nullable ConfirmButtonPolicy policyOverride,
                            WidgetModifiers modifiers) {
        super(modifiers);
        this.action = action;
        this.button = button;
        this.axis = axis;
        this.size = size;
        this.styleOverride = styleOverride;
        this.policyOverride = policyOverride;
    }

    /// Creates a glyph resolving {@code action} against the active style and confirm-button policy.
    public static ControllerGlyph of(UINavigationAction action) {
        return new ControllerGlyph(Objects.requireNonNull(action, "action"), null, null, 20f,
                null, null, WidgetModifiers.EMPTY);
    }

    /// Creates a glyph displaying physical {@code button} for the active style.
    public static ControllerGlyph of(GamepadButton button) {
        return new ControllerGlyph(null, Objects.requireNonNull(button, "button"), null, 20f,
                null, null, WidgetModifiers.EMPTY);
    }

    /// Creates a glyph displaying analog {@code axis} for the active style.
    public static ControllerGlyph of(GamepadAxis axis) {
        return new ControllerGlyph(null, null, Objects.requireNonNull(axis, "axis"), 20f,
                null, null, WidgetModifiers.EMPTY);
    }

    /// Returns a copy with the specified logical badge height in dp.
    public ControllerGlyph size(float value) {
        if (!Float.isFinite(value) || value <= 0f) {
            throw new IllegalArgumentException("Glyph size must be finite and positive: " + value);
        }
        return new ControllerGlyph(action, button, axis, value, styleOverride, policyOverride, modifiers);
    }

    /// Returns a copy overriding {@link org.glavo.oruto.core.environment.Environment#CONTROLLER_GLYPH_STYLE}.
    public ControllerGlyph styleOverride(@Nullable ControllerGlyphStyle style) {
        return new ControllerGlyph(action, button, axis, size, style, policyOverride, modifiers);
    }

    /// Returns a copy overriding {@link org.glavo.oruto.core.environment.Environment#CONFIRM_BUTTON_POLICY}.
    public ControllerGlyph policyOverride(@Nullable ConfirmButtonPolicy policy) {
        return new ControllerGlyph(action, button, axis, size, styleOverride, policy, modifiers);
    }

    /// Returns a copy applying updated base widget modifiers.
    @Override
    protected ControllerGlyph withModifiers(WidgetModifiers next) {
        return new ControllerGlyph(action, button, axis, size, styleOverride, policyOverride, next);
    }

    /// Materializes a fresh {@link ControllerGlyphWidget}.
    @Override
    protected Widget createWidget() {
        var glyph = action != null
                ? ControllerGlyphWidget.of(action)
                : axis != null
                ? ControllerGlyphWidget.of(axis)
                : ControllerGlyphWidget.of(Objects.requireNonNull(button));
        glyph.size(size);
        if (styleOverride != null) glyph.styleOverride(styleOverride);
        if (policyOverride != null) glyph.policyOverride(policyOverride);
        return glyph;
    }
}
