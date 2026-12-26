package cloud.oruto.scene;

import cloud.oruto.base.color.Color;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Uniform color across the entire primitive.
@SuppressWarnings("exports")
@NotNullByDefault
public record SolidBrush(Color color) implements Brush {
    /// Requires a color.
    public SolidBrush {
        Objects.requireNonNull(color);
    }
}
