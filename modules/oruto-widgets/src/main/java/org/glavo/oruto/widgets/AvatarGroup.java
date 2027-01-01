package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link AvatarGroupWidget}.
@NotNullByDefault
public final class AvatarGroup extends AbstractWidgetSpec<AvatarGroup> {
    /// Ordered avatar descriptions.
    private final @Unmodifiable List<Avatar> avatars;
    /// Optional maximum visible count before collapsing into {@code +N}.
    private final @Nullable Integer maxVisible;
    /// Optional logical avatar diameter.
    private final @Nullable Float size;
    /// Optional logical overlap spacing.
    private final @Nullable Float overlap;
    /// Optional static ring color override.
    private final @Nullable Color ringColor;
    /// Optional dynamic ring color supplier.
    private final @Nullable Supplier<Color> ringColorSupplier;

    /// Full immutable constructor.
    private AvatarGroup(
            WidgetModifiers modifiers,
            List<Avatar> avatars,
            @Nullable Integer maxVisible,
            @Nullable Float size,
            @Nullable Float overlap,
            @Nullable Color ringColor,
            @Nullable Supplier<Color> ringColorSupplier
    ) {
        super(modifiers);
        this.avatars = List.copyOf(Objects.requireNonNull(avatars, "avatars"));
        this.maxVisible = maxVisible;
        this.size = size;
        this.overlap = overlap;
        this.ringColor = ringColor;
        this.ringColorSupplier = ringColorSupplier;
    }

    /// Creates an avatar group containing {@code avatars}.
    public static AvatarGroup of(List<Avatar> avatars) {
        return new AvatarGroup(WidgetModifiers.EMPTY, avatars, null, null, null, null, null);
    }

    /// Creates an avatar group containing varargs {@code avatars}.
    public static AvatarGroup of(Avatar... avatars) {
        return of(List.of(avatars));
    }

    @Override
    protected AvatarGroup withModifiers(WidgetModifiers next) {
        return new AvatarGroup(next, avatars, maxVisible, size, overlap, ringColor, ringColorSupplier);
    }

    /// Returns a copy limiting visible avatars before displaying the overflow badge.
    public AvatarGroup maxVisible(int count) {
        return new AvatarGroup(modifiers, avatars, count, size, overlap, ringColor, ringColorSupplier);
    }

    /// Returns a copy setting logical avatar diameter.
    public AvatarGroup size(float logicalPx) {
        return new AvatarGroup(modifiers, avatars, maxVisible, logicalPx, overlap, ringColor, ringColorSupplier);
    }

    /// Returns a copy setting overlap distance between adjacent avatars.
    public AvatarGroup overlap(float logicalPx) {
        return new AvatarGroup(modifiers, avatars, maxVisible, size, logicalPx, ringColor, ringColorSupplier);
    }

    /// Returns a copy setting a static cutout ring color.
    public AvatarGroup ringColor(@Nullable Color color) {
        return new AvatarGroup(modifiers, avatars, maxVisible, size, overlap, color, null);
    }

    /// Returns a copy setting a dynamic cutout ring color supplier.
    public AvatarGroup ringColor(Supplier<Color> color) {
        return new AvatarGroup(modifiers, avatars, maxVisible, size, overlap, null,
                Objects.requireNonNull(color, "color"));
    }

    @Override
    protected Widget createWidget() {
        var realized = avatars.stream().map(avatar -> (AvatarWidget) avatar.materialize()).toList();
        var group = AvatarGroupWidget.of(realized);
        if (maxVisible != null) group.maxVisible(maxVisible);
        if (size != null) group.size(size);
        if (overlap != null) group.overlap(overlap);
        if (ringColorSupplier != null) group.ringColor(ringColorSupplier);
        else if (ringColor != null) group.ringColor(ringColor);
        return group;
    }
}
