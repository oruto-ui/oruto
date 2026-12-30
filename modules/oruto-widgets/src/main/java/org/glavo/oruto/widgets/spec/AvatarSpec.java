package org.glavo.oruto.widgets.spec;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.widgets.Avatar;
import org.glavo.oruto.widgets.AvatarShape;
import org.glavo.oruto.widgets.AvatarStatus;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link Avatar}.
@NotNullByDefault
public final class AvatarSpec extends AbstractWidgetSpec<AvatarSpec> {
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
    private AvatarSpec(WidgetModifiers modifiers, String name, @Nullable ImageResourceId imageId,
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
    public static AvatarSpec of(String name) {
        return new AvatarSpec(WidgetModifiers.EMPTY, name, null, null, null, null, null, null);
    }

    /// Creates an image-backed avatar spec with fallback {@code name}.
    public static AvatarSpec image(@Nullable ImageResourceId imageId, String name) {
        return new AvatarSpec(WidgetModifiers.EMPTY, name, imageId, null, null, null, null, null);
    }

    @Override
    protected AvatarSpec withModifiers(WidgetModifiers next) {
        return new AvatarSpec(next, name, imageId, background, pixelSize, controlSize, shape, status);
    }

    /// Returns a copy with explicit solid background color.
    public AvatarSpec background(Color color) {
        return new AvatarSpec(modifiers, name, imageId, Objects.requireNonNull(color, "color"),
                pixelSize, controlSize, shape, status);
    }

    /// Returns a copy with explicit logical size.
    public AvatarSpec size(float px) {
        return new AvatarSpec(modifiers, name, imageId, background, px, null, shape, status);
    }

    /// Returns a copy with semantic control size.
    public AvatarSpec size(ControlSize size) {
        return new AvatarSpec(modifiers, name, imageId, background, null,
                Objects.requireNonNull(size, "size"), shape, status);
    }

    /// Returns a copy with avatar shape.
    public AvatarSpec shape(AvatarShape shape) {
        return new AvatarSpec(modifiers, name, imageId, background, pixelSize, controlSize,
                Objects.requireNonNull(shape, "shape"), status);
    }

    /// Returns a copy with presence status badge.
    public AvatarSpec status(AvatarStatus status) {
        return new AvatarSpec(modifiers, name, imageId, background, pixelSize, controlSize, shape,
                Objects.requireNonNull(status, "status"));
    }

    @Override
    protected Widget createWidget() {
        Avatar avatar;
        if (imageId != null) {
            avatar = Avatar.image(imageId, name);
        } else if (background != null) {
            avatar = Avatar.of(name, background);
        } else {
            avatar = Avatar.of(name);
        }
        if (pixelSize != null) avatar.size(pixelSize);
        if (controlSize != null) avatar.size(controlSize);
        if (shape != null) avatar.shape(shape);
        if (status != null) avatar.status(status);
        return avatar;
    }
}
