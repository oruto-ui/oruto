package cloud.oruto.spi.font;

import java.nio.file.Path;
import org.jetbrains.annotations.NotNullByDefault;

/// Stable location and style of a single face.
@SuppressWarnings("exports")
@NotNullByDefault
public record SystemFontDescriptor(String familyName, int weight, boolean italic, boolean monospace,
                                   Path filePath, int faceIndex) {
    /// Rejects invalid locations and weights.
    public SystemFontDescriptor {
        if (familyName.isBlank() || weight < 1 || weight > 1000 || faceIndex < 0) {
            throw new IllegalArgumentException("Invalid font descriptor");
        }
        java.util.Objects.requireNonNull(filePath);
    }
}
