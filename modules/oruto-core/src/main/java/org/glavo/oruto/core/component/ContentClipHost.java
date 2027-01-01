package org.glavo.oruto.core.component;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.ClipShape;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Implemented by container widgets that apply a custom {@link ClipShape} (including {@code PathClip})
/// to their children during both scene projection and pointer hit testing.
@NotNullByDefault
public interface ContentClipHost {
    /// Resolves the world-space clip shape applied to descendant content, or {@code null} for no clip.
    @Nullable ClipShape resolveContentClip(Rect worldBounds, float scale);

    /// Reports whether hit testing should enforce {@link #resolveContentClip(Rect, float)} on descendants.
    default boolean clipsContentHitTest() {
        return true;
    }
}
