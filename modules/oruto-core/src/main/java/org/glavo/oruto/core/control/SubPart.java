package org.glavo.oruto.core.control;

import org.glavo.oruto.base.geometry.Insets;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.input.HitShape;
import org.glavo.oruto.core.semantics.SemanticRole;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A control-local region shared by hit testing, focus navigation and accessibility.
@NotNullByDefault
public record SubPart(PartId id, Rect localBounds, boolean focusable, boolean touchSlopEnabled,
                      SemanticRole role, String accessibleName, @Nullable Double valueMin,
                      @Nullable Double valueMax, @Nullable Double valueNow,
                      @Nullable HitShape hitShape, @Nullable Insets hitInsets) {
    /// Requires a stable identity and a non-null accessible description.
    public SubPart {
        Objects.requireNonNull(id);
        Objects.requireNonNull(localBounds);
        Objects.requireNonNull(role);
        Objects.requireNonNull(accessibleName);
    }

    /// Creates a rectangular sub-part with no custom {@link HitShape} or {@link Insets} expansion.
    public SubPart(PartId id, Rect localBounds, boolean focusable, boolean touchSlopEnabled,
                   SemanticRole role, String accessibleName, @Nullable Double valueMin,
                   @Nullable Double valueMax, @Nullable Double valueNow) {
        this(id, localBounds, focusable, touchSlopEnabled, role, accessibleName,
                valueMin, valueMax, valueNow, null, null);
    }

    /// Returns a copy configured with {@code shape} in part-local coordinates.
    public SubPart withHitShape(@Nullable HitShape shape) {
        return new SubPart(id, localBounds, focusable, touchSlopEnabled, role, accessibleName,
                valueMin, valueMax, valueNow, shape, hitInsets);
    }

    /// Returns a copy configured with device-agnostic outward hit expansion {@code insets}.
    public SubPart withHitInsets(@Nullable Insets insets) {
        return new SubPart(id, localBounds, focusable, touchSlopEnabled, role, accessibleName,
                valueMin, valueMax, valueNow, hitShape, insets);
    }
}
