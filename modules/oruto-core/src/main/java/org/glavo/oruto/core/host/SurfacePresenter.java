package org.glavo.oruto.core.host;

import org.glavo.oruto.render.cpu.CpuSurfacePresenter;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.surface.Surface;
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

    /// Delivers logical regions to capable backends and a bounding rectangle to legacy presenters.
    default boolean present(Surface surface, Scene scene, @Nullable DamageRegion logicalDamage) {
        return present(surface, scene, logicalDamage == null ? null : logicalDamage.bounds());
    }

    /// Optional counters on the presenting thread.
    default @Nullable PresentationMetrics lastPresentationMetrics() { return null; }

    /// Adapts a software presenter without losing sparse damage or diagnostics.
    static SurfacePresenter cpu(CpuSurfacePresenter cpu) {
        return new SurfacePresenter() {
            /// Forwards legacy damage.
            @Override public boolean present(Surface surface, Scene scene, @Nullable Rect damage) {
                return cpu.present(surface, scene, damage);
            }

            /// Forwards all changed rectangles.
            @Override public boolean present(Surface surface, Scene scene, @Nullable DamageRegion damage) {
                return cpu.present(surface, scene, damage);
            }

            /// Reports physical work from the software backend.
            @Override public PresentationMetrics lastPresentationMetrics() {
                return PresentationMetrics.from(cpu.lastRenderStats());
            }

            /// Releases software workspaces.
            @Override public void hibernate() { cpu.hibernate(); }
        };
    }
}
