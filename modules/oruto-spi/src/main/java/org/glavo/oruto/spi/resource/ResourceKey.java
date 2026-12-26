package org.glavo.oruto.spi.resource;

import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.ImageResourceId;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Logical identity scoped by resource kind.
@SuppressWarnings("exports")
@NotNullByDefault
public record ResourceKey(ResourceKind kind, long id) {
    /// Requires a namespace.
    public ResourceKey {
        Objects.requireNonNull(kind);
    }

    /// Creates an image key.
    public static ResourceKey of(ImageResourceId image) {
        return new ResourceKey(ResourceKind.IMAGE, image.value());
    }

    /// Creates a font key.
    public static ResourceKey of(FontResourceId font) {
        return new ResourceKey(ResourceKind.FONT, font.value());
    }
}
