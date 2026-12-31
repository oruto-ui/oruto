package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.PropertyKey;
import org.glavo.oruto.core.component.Widget;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Flex factors and optional cross-axis override attached to a direct child.
@NotNullByDefault
public record FlexLayoutData(float flexGrow, float flexShrink, @Nullable CrossAxisAlignment alignSelf) {
    /// Sparse storage for per-child factors.
    public static final PropertyKey<FlexLayoutData> KEY = new PropertyKey<>();
    /// Default content-sized child.
    public static final FlexLayoutData NONE = new FlexLayoutData(0, 0, null);

    /// Factors must be finite and nonnegative.
    public FlexLayoutData {
        if (!(flexGrow >= 0 && flexShrink >= 0) || !Float.isFinite(flexGrow) || !Float.isFinite(flexShrink)) {
            throw new IllegalArgumentException("Invalid flex factors");
        }
    }

    /// Flexible child with a zero basis.
    public static FlexLayoutData grow(float factor) {
        return new FlexLayoutData(factor, 0, null);
    }

    /// Attaches these factors and invalidates the parent's allocation.
    public <T extends Widget> T applyTo(T child) {
        child.setProperty(KEY, this);
        if (child.parent() != null) child.parent().markDirty(DirtyDomain.LAYOUT);
        return child;
    }

    /// Reads the child's factors or the non-flexible defaults.
    public static FlexLayoutData get(Widget child) {
        return Objects.requireNonNullElse(child.property(KEY), NONE);
    }
}
