package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.ListItemSkin;
import org.jetbrains.annotations.NotNullByDefault;

/// Fluent 2 {@link ListItemSkin} giving neutral {@code ListItem} widgets WinUI 3 `4dp` rounded
/// rows, compact WinUI heights, and accent selection markers.
@NotNullByDefault
final class Fluent2ListItemSkin implements ListItemSkin {
    /// Shared stateless singleton registered on Fluent 2 themes.
    static final Fluent2ListItemSkin INSTANCE = new Fluent2ListItemSkin();

    private Fluent2ListItemSkin() {}

    @Override
    public Color background(Theme theme, boolean selected) {
        return selected ? theme.palette().selectionFill() : Color.TRANSPARENT;
    }

    @Override
    public CornerRadii cornerRadii(Theme theme) {
        return CornerRadii.all(4f);
    }

    @Override
    public float minHeight(int lineCount, boolean dense) {
        return switch (lineCount) {
            case 1 -> dense ? 36f : 40f;
            case 2 -> dense ? 52f : 56f;
            default -> dense ? 68f : 72f;
        };
    }

    @Override
    public float horizontalPadding(boolean dense) {
        return dense ? 10f : 12f;
    }

    @Override
    public float verticalPadding(boolean dense) {
        return dense ? 4f : 6f;
    }

    @Override
    public float gap(boolean dense) {
        return dense ? 8f : 12f;
    }

    @Override
    public Color selectionMarkerColor(Theme theme) {
        return theme.palette().accent();
    }
}
