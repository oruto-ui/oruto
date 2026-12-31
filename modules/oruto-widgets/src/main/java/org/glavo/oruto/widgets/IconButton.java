package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link IconButtonWidget}.
@NotNullByDefault
public final class IconButton extends AbstractWidgetSpec<IconButton> {
    /// Icon rendered inside the button.
    private final StandardIcon icon;
    /// Accessible name.
    private final String accessibleName;
    /// Click callback.
    private final Runnable onClick;
    /// Optional shape.
    private final @Nullable IconButtonShape shape;
    /// Optional variant.
    private final @Nullable ControlVariant variant;
    /// Optional control style.
    private final @Nullable ControlStyle controlStyle;
    /// Optional size.
    private final @Nullable ControlSize size;
    /// Optional static selected state.
    private final @Nullable Boolean selected;
    /// Optional reactive unboxed selected state.
    private final @Nullable ReadableBooleanSignal selectedSignal;
    /// Optional static badge dot flag.
    private final @Nullable Boolean badgeDot;
    /// Optional reactive unboxed badge dot flag.
    private final @Nullable ReadableBooleanSignal badgeDotSignal;
    /// Optional static badge count.
    private final @Nullable Integer badgeCount;
    /// Optional reactive badge count signal.
    private final @Nullable ReadableIntSignal badgeCountSignal;
    /// Optional badge semantic tone.
    private final @Nullable Tone badgeTone;

    /// Full immutable constructor.
    private IconButton(WidgetModifiers modifiers, StandardIcon icon, String accessibleName, Runnable onClick,
                       @Nullable IconButtonShape shape, @Nullable ControlVariant variant,
                       @Nullable ControlStyle controlStyle, @Nullable ControlSize size,
                       @Nullable Boolean selected, @Nullable ReadableBooleanSignal selectedSignal,
                       @Nullable Boolean badgeDot, @Nullable ReadableBooleanSignal badgeDotSignal,
                       @Nullable Integer badgeCount, @Nullable ReadableIntSignal badgeCountSignal,
                       @Nullable Tone badgeTone) {
        super(modifiers);
        this.icon = Objects.requireNonNull(icon, "icon");
        this.accessibleName = Objects.requireNonNull(accessibleName, "accessibleName");
        this.onClick = Objects.requireNonNull(onClick, "onClick");
        this.shape = shape;
        this.variant = variant;
        this.controlStyle = controlStyle;
        this.size = size;
        this.selected = selected;
        this.selectedSignal = selectedSignal;
        this.badgeDot = badgeDot;
        this.badgeDotSignal = badgeDotSignal;
        this.badgeCount = badgeCount;
        this.badgeCountSignal = badgeCountSignal;
        this.badgeTone = badgeTone;
    }

    /// Creates an icon button spec.
    public static IconButton of(StandardIcon icon, String accessibleName, Runnable onClick) {
        return new IconButton(WidgetModifiers.EMPTY, icon, accessibleName, onClick,
                null, null, null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected IconButton withModifiers(WidgetModifiers next) {
        return new IconButton(next, icon, accessibleName, onClick, shape, variant, controlStyle, size,
                selected, selectedSignal, badgeDot, badgeDotSignal, badgeCount, badgeCountSignal, badgeTone);
    }

    /// Returns a copy replacing the activation callback.
    public IconButton onClick(Runnable action) {
        return new IconButton(modifiers, icon, accessibleName, Objects.requireNonNull(action, "action"),
                shape, variant, controlStyle, size, selected, selectedSignal,
                badgeDot, badgeDotSignal, badgeCount, badgeCountSignal, badgeTone);
    }

    /// Returns a copy with updated shape.
    public IconButton shape(IconButtonShape shape) {
        return new IconButton(modifiers, icon, accessibleName, onClick,
                Objects.requireNonNull(shape, "shape"), variant, controlStyle, size,
                selected, selectedSignal, badgeDot, badgeDotSignal, badgeCount, badgeCountSignal, badgeTone);
    }

    /// Returns a copy with updated variant.
    public IconButton variant(ControlVariant variant) {
        return new IconButton(modifiers, icon, accessibleName, onClick, shape,
                Objects.requireNonNull(variant, "variant"), controlStyle, size,
                selected, selectedSignal, badgeDot, badgeDotSignal, badgeCount, badgeCountSignal, badgeTone);
    }

    /// Returns a copy with updated control style.
    public IconButton controlStyle(ControlStyle controlStyle) {
        return new IconButton(modifiers, icon, accessibleName, onClick, shape, variant,
                Objects.requireNonNull(controlStyle, "controlStyle"), size,
                selected, selectedSignal, badgeDot, badgeDotSignal, badgeCount, badgeCountSignal, badgeTone);
    }

    /// Returns a copy with updated size.
    public IconButton size(ControlSize size) {
        return new IconButton(modifiers, icon, accessibleName, onClick, shape, variant, controlStyle,
                Objects.requireNonNull(size, "size"),
                selected, selectedSignal, badgeDot, badgeDotSignal, badgeCount, badgeCountSignal, badgeTone);
    }

    /// Returns a copy setting a static toggle state.
    public IconButton selected(boolean value) {
        return new IconButton(modifiers, icon, accessibleName, onClick, shape, variant, controlStyle, size,
                value, null, badgeDot, badgeDotSignal, badgeCount, badgeCountSignal, badgeTone);
    }

    /// Returns a copy binding an unboxed reactive toggle state.
    public IconButton selected(ReadableBooleanSignal signal) {
        return new IconButton(modifiers, icon, accessibleName, onClick, shape, variant, controlStyle, size,
                null, Objects.requireNonNull(signal, "signal"), badgeDot, badgeDotSignal,
                badgeCount, badgeCountSignal, badgeTone);
    }

    /// Returns a copy displaying a static notification dot with {@code tone}.
    public IconButton badgeDot(boolean visible, Tone tone) {
        return new IconButton(modifiers, icon, accessibleName, onClick, shape, variant, controlStyle, size,
                selected, selectedSignal, visible, null, null, null, Objects.requireNonNull(tone, "tone"));
    }

    /// Returns a copy displaying a reactive notification dot with {@code tone}.
    public IconButton badgeDot(ReadableBooleanSignal visible, Tone tone) {
        return new IconButton(modifiers, icon, accessibleName, onClick, shape, variant, controlStyle, size,
                selected, selectedSignal, null, Objects.requireNonNull(visible, "visible"),
                null, null, Objects.requireNonNull(tone, "tone"));
    }

    /// Returns a copy displaying a static badge count using {@link Tone#ACCENT}.
    public IconButton badgeCount(int count) {
        return badgeCount(count, Tone.ACCENT);
    }

    /// Returns a copy displaying a static badge count with {@code tone}.
    public IconButton badgeCount(int count, Tone tone) {
        return new IconButton(modifiers, icon, accessibleName, onClick, shape, variant, controlStyle, size,
                selected, selectedSignal, null, null, count, null, Objects.requireNonNull(tone, "tone"));
    }

    /// Returns a copy displaying a reactive badge count using {@link Tone#ACCENT}.
    public IconButton badgeCount(ReadableIntSignal count) {
        return badgeCount(count, Tone.ACCENT);
    }

    /// Returns a copy displaying a reactive badge count with {@code tone}.
    public IconButton badgeCount(ReadableIntSignal count, Tone tone) {
        return new IconButton(modifiers, icon, accessibleName, onClick, shape, variant, controlStyle, size,
                selected, selectedSignal, null, null, null, Objects.requireNonNull(count, "count"),
                Objects.requireNonNull(tone, "tone"));
    }

    @Override
    protected Widget createWidget() {
        var button = IconButtonWidget.of(icon, accessibleName, onClick);
        if (shape != null) button.shape(shape);
        if (variant != null) button.variant(variant);
        if (controlStyle != null) button.controlStyle(controlStyle);
        if (size != null) button.size(size);
        if (selectedSignal != null) button.selected(selectedSignal);
        else if (selected != null) button.selected(selected);
        if (badgeDotSignal != null) button.badgeDot(badgeDotSignal, Objects.requireNonNullElse(badgeTone, Tone.ACCENT));
        else if (badgeDot != null) button.badgeDot(badgeDot, Objects.requireNonNullElse(badgeTone, Tone.ACCENT));
        else if (badgeCountSignal != null) button.badgeCount(badgeCountSignal, Objects.requireNonNullElse(badgeTone, Tone.ACCENT));
        else if (badgeCount != null) button.badgeCount(badgeCount, Objects.requireNonNullElse(badgeTone, Tone.ACCENT));
        return button;
    }
}
