package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Supplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link AvatarWidget}.
@NotNullByDefault
public final class Avatar extends AbstractWidgetSpec<Avatar> {
    /// Display name used for initials and accessibility.
    private final String name;
    /// Optional reactive name source for {@link #reactive}.
    private final @Nullable ReadableSignal<String> nameSignal;
    /// Optional image resource.
    private final @Nullable ImageResourceId imageId;
    /// Optional solid background color.
    private final @Nullable Color background;
    /// Optional explicit gradient start color (or reactive start color).
    private final @Nullable ReadableSignal<Color> startColor;
    /// Optional explicit gradient end color (or reactive end color).
    private final @Nullable ReadableSignal<Color> endColor;
    /// Optional explicit static initials override.
    private final @Nullable String initials;
    /// Optional reactive initials override.
    private final @Nullable ReadableSignal<String> initialsSignal;
    /// Optional explicit pixel size.
    private final @Nullable Float pixelSize;
    /// Optional semantic size token.
    private final @Nullable ControlSize controlSize;
    /// Optional shape override.
    private final @Nullable AvatarShape shape;
    /// Optional static presence status.
    private final @Nullable AvatarStatus status;
    /// Optional reactive presence status.
    private final @Nullable ReadableSignal<AvatarStatus> statusSignal;
    /// Optional status ring cutout color supplier.
    private final @Nullable Supplier<Color> statusRingColor;
    /// Optional outer ring enabled flag.
    private final @Nullable Boolean ringEnabled;
    /// Optional outer ring color supplier.
    private final @Nullable Supplier<Color> ringColor;

    /// Full immutable constructor.
    private Avatar(
            WidgetModifiers modifiers,
            String name,
            @Nullable ReadableSignal<String> nameSignal,
            @Nullable ImageResourceId imageId,
            @Nullable Color background,
            @Nullable ReadableSignal<Color> startColor,
            @Nullable ReadableSignal<Color> endColor,
            @Nullable String initials,
            @Nullable ReadableSignal<String> initialsSignal,
            @Nullable Float pixelSize,
            @Nullable ControlSize controlSize,
            @Nullable AvatarShape shape,
            @Nullable AvatarStatus status,
            @Nullable ReadableSignal<AvatarStatus> statusSignal,
            @Nullable Supplier<Color> statusRingColor,
            @Nullable Boolean ringEnabled,
            @Nullable Supplier<Color> ringColor
    ) {
        super(modifiers);
        this.name = Objects.requireNonNull(name, "name");
        this.nameSignal = nameSignal;
        this.imageId = imageId;
        this.background = background;
        this.startColor = startColor;
        this.endColor = endColor;
        this.initials = initials;
        this.initialsSignal = initialsSignal;
        this.pixelSize = pixelSize;
        this.controlSize = controlSize;
        this.shape = shape;
        this.status = status;
        this.statusSignal = statusSignal;
        this.statusRingColor = statusRingColor;
        this.ringEnabled = ringEnabled;
        this.ringColor = ringColor;
    }

    /// Creates an avatar spec displaying initials derived from {@code name}.
    public static Avatar of(String name) {
        return new Avatar(WidgetModifiers.EMPTY, name, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates an avatar spec displaying initials and an explicit solid background color.
    public static Avatar of(String name, Color background) {
        return new Avatar(WidgetModifiers.EMPTY, name, null, null, Objects.requireNonNull(background, "background"),
                null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates an avatar spec with an explicit diagonal two-stop gradient.
    public static Avatar gradient(String name, Color start, Color end) {
        return new Avatar(WidgetModifiers.EMPTY, name, null, null, null,
                org.glavo.oruto.base.reactive.Signal.of(Objects.requireNonNull(start, "start")),
                org.glavo.oruto.base.reactive.Signal.of(Objects.requireNonNull(end, "end")),
                null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a reactive avatar spec bound directly to live name and optional gradient signals.
    public static Avatar reactive(ReadableSignal<String> name,
                                  @Nullable ReadableSignal<Color> start,
                                  @Nullable ReadableSignal<Color> end) {
        return new Avatar(WidgetModifiers.EMPTY, "", Objects.requireNonNull(name, "name"),
                null, null, start, end, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates an image-backed avatar spec with fallback {@code name}.
    public static Avatar image(@Nullable ImageResourceId imageId, String name) {
        return new Avatar(WidgetModifiers.EMPTY, name, null, imageId, null, null, null,
                null, null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected Avatar withModifiers(WidgetModifiers next) {
        return new Avatar(next, name, nameSignal, imageId, background, startColor, endColor,
                initials, initialsSignal, pixelSize, controlSize, shape, status, statusSignal,
                statusRingColor, ringEnabled, ringColor);
    }

    /// Returns a copy overriding automatically extracted monogram initials.
    public Avatar initials(String explicitInitials) {
        return new Avatar(modifiers, name, nameSignal, imageId, background, startColor, endColor,
                Objects.requireNonNull(explicitInitials, "explicitInitials"), null,
                pixelSize, controlSize, shape, status, statusSignal, statusRingColor, ringEnabled, ringColor);
    }

    /// Returns a copy binding explicit monogram initials reactively.
    public Avatar initials(ReadableSignal<String> explicitInitials) {
        return new Avatar(modifiers, name, nameSignal, imageId, background, startColor, endColor,
                null, Objects.requireNonNull(explicitInitials, "explicitInitials"),
                pixelSize, controlSize, shape, status, statusSignal, statusRingColor, ringEnabled, ringColor);
    }

    /// Returns a copy with explicit solid background color.
    public Avatar background(Color color) {
        return new Avatar(modifiers, name, nameSignal, imageId, Objects.requireNonNull(color, "color"),
                null, null, initials, initialsSignal, pixelSize, controlSize, shape,
                status, statusSignal, statusRingColor, ringEnabled, ringColor);
    }

    /// Returns a copy with explicit logical size.
    public Avatar size(float px) {
        return new Avatar(modifiers, name, nameSignal, imageId, background, startColor, endColor,
                initials, initialsSignal, px, null, shape, status, statusSignal,
                statusRingColor, ringEnabled, ringColor);
    }

    /// Returns a copy with semantic control size.
    public Avatar size(ControlSize size) {
        return new Avatar(modifiers, name, nameSignal, imageId, background, startColor, endColor,
                initials, initialsSignal, null, Objects.requireNonNull(size, "size"), shape,
                status, statusSignal, statusRingColor, ringEnabled, ringColor);
    }

    /// Returns a copy with avatar shape.
    public Avatar shape(AvatarShape shape) {
        return new Avatar(modifiers, name, nameSignal, imageId, background, startColor, endColor,
                initials, initialsSignal, pixelSize, controlSize, Objects.requireNonNull(shape, "shape"),
                status, statusSignal, statusRingColor, ringEnabled, ringColor);
    }

    /// Returns a copy with presence status badge.
    public Avatar status(AvatarStatus status) {
        return new Avatar(modifiers, name, nameSignal, imageId, background, startColor, endColor,
                initials, initialsSignal, pixelSize, controlSize, shape,
                Objects.requireNonNull(status, "status"), null, statusRingColor, ringEnabled, ringColor);
    }

    /// Returns a copy binding a reactive presence status badge.
    public Avatar status(ReadableSignal<AvatarStatus> status) {
        return new Avatar(modifiers, name, nameSignal, imageId, background, startColor, endColor,
                initials, initialsSignal, pixelSize, controlSize, shape,
                null, Objects.requireNonNull(status, "status"), statusRingColor, ringEnabled, ringColor);
    }

    /// Returns a copy overriding the cutout ring color surrounding the status dot.
    public Avatar statusRingColor(@Nullable Color color) {
        return new Avatar(modifiers, name, nameSignal, imageId, background, startColor, endColor,
                initials, initialsSignal, pixelSize, controlSize, shape, status, statusSignal,
                color == null ? null : () -> color, ringEnabled, ringColor);
    }

    /// Returns a copy dynamically resolving the cutout ring color surrounding the status dot.
    public Avatar statusRingColor(Supplier<Color> color) {
        return new Avatar(modifiers, name, nameSignal, imageId, background, startColor, endColor,
                initials, initialsSignal, pixelSize, controlSize, shape, status, statusSignal,
                Objects.requireNonNull(color, "color"), ringEnabled, ringColor);
    }

    /// Returns a copy enabling or disabling the outer border ring.
    public Avatar ring(boolean enabled) {
        return new Avatar(modifiers, name, nameSignal, imageId, background, startColor, endColor,
                initials, initialsSignal, pixelSize, controlSize, shape, status, statusSignal,
                statusRingColor, enabled, ringColor);
    }

    /// Returns a copy setting and enabling an outer border ring color.
    public Avatar ringColor(Supplier<Color> color) {
        return new Avatar(modifiers, name, nameSignal, imageId, background, startColor, endColor,
                initials, initialsSignal, pixelSize, controlSize, shape, status, statusSignal,
                statusRingColor, true, Objects.requireNonNull(color, "color"));
    }

    @Override
    protected Widget createWidget() {
        AvatarWidget avatar;
        if (nameSignal != null) {
            avatar = AvatarWidget.reactive(nameSignal, startColor, endColor);
        } else if (imageId != null) {
            avatar = AvatarWidget.image(imageId, name);
        } else if (startColor != null && endColor != null) {
            avatar = AvatarWidget.gradient(name, startColor.peek(), endColor.peek());
        } else if (background != null) {
            avatar = AvatarWidget.of(name, background);
        } else {
            avatar = AvatarWidget.of(name);
        }
        if (initialsSignal != null) avatar.initials(initialsSignal);
        else if (initials != null) avatar.initials(initials);
        if (pixelSize != null) avatar.size(pixelSize);
        if (controlSize != null) avatar.size(controlSize);
        if (shape != null) avatar.shape(shape);
        if (statusSignal != null) avatar.status(statusSignal);
        else if (status != null) avatar.status(status);
        if (statusRingColor != null) avatar.statusRingColor(statusRingColor);
        if (ringEnabled != null) avatar.ring(ringEnabled);
        if (ringColor != null) avatar.ringColor(ringColor);
        return avatar;
    }
}
