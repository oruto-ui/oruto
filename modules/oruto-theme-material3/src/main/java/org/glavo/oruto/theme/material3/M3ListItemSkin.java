package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.ListItemSkin;
import org.glavo.oruto.widgets.ListItemWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Material Design 3 {@link ListItemSkin} giving neutral {@code ListItem} widgets MD3
/// `secondaryContainer` selection fills, `56/72/88dp` canonical heights, rectangular edges,
/// and segmented list corner geometry when hosted inside {@code M3SegmentedList}.
@NotNullByDefault
final class M3ListItemSkin implements ListItemSkin {
    /// Shared stateless singleton registered on Material 3 themes.
    static final M3ListItemSkin INSTANCE = new M3ListItemSkin();

    private M3ListItemSkin() {}

    @Override
    public Color background(Theme theme, boolean selected) {
        var tokens = theme.extension(Material3Tokens.class);
        if (tokens == null) return ListItemSkin.super.background(theme, selected);
        var c = tokens.colors();
        return selected ? c.secondaryContainer() : c.surface();
    }

    @Override
    public Color background(ListItemWidget item, Theme theme, boolean selected) {
        var tokens = theme.extension(Material3Tokens.class);
        if (tokens == null) return ListItemSkin.super.background(theme, selected);
        var c = tokens.colors();
        if (selected) return c.secondaryContainer();
        return M3ListSegmentPosition.of(item) != null ? c.surfaceContainerLow() : c.surface();
    }

    @Override
    public CornerRadii cornerRadii(Theme theme) {
        return CornerRadii.ZERO;
    }

    @Override
    public CornerRadii cornerRadii(ListItemWidget item, Theme theme, boolean selected, boolean pressed) {
        @Nullable M3ListSegmentPosition pos = M3ListSegmentPosition.of(item);
        if (pos == null) return CornerRadii.ZERO;
        var tokens = theme.extension(Material3Tokens.class);
        if (tokens == null) return CornerRadii.ZERO;
        float outer = tokens.shapes().large();
        float inner = tokens.shapes().extraSmall();
        if ((selected || pressed) && tokens.motion().expressive()) {
            return CornerRadii.all(outer);
        }
        return switch (pos) {
            case ONLY -> CornerRadii.all(outer);
            case FIRST -> new CornerRadii(outer, outer, inner, inner);
            case MIDDLE -> CornerRadii.all(inner);
            case LAST -> new CornerRadii(inner, inner, outer, outer);
        };
    }

    @Override
    public boolean suppressesDivider(ListItemWidget item, Theme theme) {
        return M3ListSegmentPosition.of(item) != null;
    }

    @Override
    public float minHeight(int lineCount, boolean dense) {
        return switch (lineCount) {
            case 1 -> dense ? 48f : 56f;
            case 2 -> dense ? 64f : 72f;
            default -> dense ? 80f : 88f;
        };
    }

    @Override
    public Color selectionMarkerColor(Theme theme) {
        var tokens = theme.extension(Material3Tokens.class);
        return tokens != null ? tokens.colors().onSecondaryContainer() : theme.palette().accent();
    }
}
