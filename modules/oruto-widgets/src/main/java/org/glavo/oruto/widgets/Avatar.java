package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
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
    /// Optional image resource.
    private final @Nullable ImageResourceId imageId;
    /// Optional solid background color.
    private final @Nullable Color background;
    /// Optional explicit pixel size.
    private final @Nullable Float pixelSize;
    /// Optional semantic size token.
    private final @Nullable ControlSize controlSize;
    /// Optional shape override.
    private final @Nullable AvatarShape shape;
    /// Optional presence status.
    private final @Nullable AvatarStatus status;

    /// Full immutable constructor.
    private Avatar(WidgetModifiers modifiers, String name, @Nullable ImageResourceId imageId,
                       @Nullable Color background, @Nullable Float pixelSize,
                       @Nullable ControlSize controlSize, @Nullable AvatarShape shape,
                       @Nullable AvatarStatus status) {
        super(modifiers);
        this.name = Objects.requireNonNull(name, "name");
        this.imageId = imageId;
        this.background = background;
        this.pixelSize = pixelSize;
        this.controlSize = controlSize;
        this.shape = shape;
        this.status = status;
    }

    /// Creates an avatar spec displaying initials derived from {@code name}.
    public static Avatar of(String name) {
        return new Avatar(WidgetModifiers.EMPTY, name, null, null, null, null, null, null);
    }

    /// Creates an image-backed avatar spec with fallback {@code name}.
    public static Avatar image(@Nullable ImageResourceId imageId, String name) {
        return new Avatar(WidgetModifiers.EMPTY, name, imageId, null, null, null, null, null);
    }

    @Override
    protected Avatar withModifiers(WidgetModifiers next) {
        return new Avatar(next, name, imageId, background, pixelSize, controlSize, shape, status);
    }

    /// Returns a copy with explicit solid background color.
    public Avatar background(Color color) {
        return new Avatar(modifiers, name, imageId, Objects.requireNonNull(color, "color"),
                pixelSize, controlSize, shape, status);
    }

    /// Returns a copy with explicit logical size.
    public Avatar size(float px) {
        return new Avatar(modifiers, name, imageId, background, px, null, shape, status);
    }

    /// Returns a copy with semantic control size.
    public Avatar size(ControlSize size) {
        return new Avatar(modifiers, name, imageId, background, null,
                Objects.requireNonNull(size, "size"), shape, status);
    }

    /// Returns a copy with avatar shape.
    public Avatar shape(AvatarShape shape) {
        return new Avatar(modifiers, name, imageId, background, pixelSize, controlSize,
                Objects.requireNonNull(shape, "shape"), status);
    }

    /// Returns a copy with presence status badge.
    public Avatar status(AvatarStatus status) {
        return new Avatar(modifiers, name, imageId, background, pixelSize, controlSize, shape,
                Objects.requireNonNull(status, "status"));
    }

    @Override
    protected Widget createWidget() {
        AvatarWidget avatar;
        if (imageId != null) {
            avatar = AvatarWidget.image(imageId, name);
        } else if (background != null) {
            avatar = AvatarWidget.of(name, background);
        } else {
            avatar = AvatarWidget.of(name);
        }
        if (pixelSize != null) avatar.size(pixelSize);
        if (controlSize != null) avatar.size(controlSize);
        if (shape != null) avatar.shape(shape);
        if (status != null) avatar.status(status);
        return avatar;
    }
}
