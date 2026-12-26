package cloud.oruto.core.control;

import cloud.oruto.base.geometry.Rect;
import cloud.oruto.core.semantics.SemanticRole;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A control-local region shared by hit testing, focus navigation and accessibility.
@SuppressWarnings("exports")
@NotNullByDefault
public record SubPart(PartId id, Rect localBounds, boolean focusable, boolean touchSlopEnabled,
                      SemanticRole role, String accessibleName, @Nullable Double valueMin,
                      @Nullable Double valueMax, @Nullable Double valueNow) {
    /// Requires a stable identity and a non-null accessible description.
    public SubPart {
        Objects.requireNonNull(id);
        Objects.requireNonNull(localBounds);
        Objects.requireNonNull(role);
        Objects.requireNonNull(accessibleName);
    }
}
