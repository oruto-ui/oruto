package cloud.oruto.core.host;

import cloud.oruto.base.geometry.Rect;
import cloud.oruto.scene.tree.Scene;
import cloud.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Synchronous presentation boundary. Calls finish using all leased resources before returning.
@FunctionalInterface
@SuppressWarnings("exports")
@NotNullByDefault
public interface SurfacePresenter {
    /// Releases private presentation resources on the rendering thread.
    default void hibernate() {}

    /// Returns true on successful presentation. Null damage requests a full redraw.
    boolean present(Surface surface, Scene scene, @Nullable Rect logicalDamage);
}
