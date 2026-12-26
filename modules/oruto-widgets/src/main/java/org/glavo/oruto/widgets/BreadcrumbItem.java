package org.glavo.oruto.widgets;

import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.*;

/// An ancestor action or a non-interactive path component.
@SuppressWarnings("exports")
@NotNullByDefault
public record BreadcrumbItem(String label, @Nullable Runnable action, @Nullable StandardIcon icon) {
    public static BreadcrumbItem of(String label, Runnable action) { return of(label, null, action); }
    public static BreadcrumbItem of(String label, @Nullable StandardIcon icon, Runnable action) {
        return new BreadcrumbItem(label, action, icon);
    }
    public static BreadcrumbItem current(String label) { return new BreadcrumbItem(label, null, null); }
}
