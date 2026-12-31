package org.glavo.oruto.widgets.docking;

import java.util.Objects;
import java.util.function.Supplier;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Descriptor for a panel hosted inside a {@link DockWorkspaceWidget}.
@NotNullByDefault
public record DockPanel(
        String id,
        String title,
        @Nullable StandardIcon icon,
        boolean closable,
        boolean floatable,
        Supplier<? extends WidgetSource> contentBuilder) {
    /// Validates required panel metadata and content factory.
    public DockPanel {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(contentBuilder, "contentBuilder");
    }

    /// Creates a closable, floatable panel with the given title and content builder.
    public static DockPanel of(String id, String title, Supplier<? extends WidgetSource> contentBuilder) {
        return new DockPanel(id, title, null, true, true, contentBuilder);
    }
}
