package cloud.oruto.core;

import cloud.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Phase six seam for retained scene, hit-test and semantics projections.
@FunctionalInterface
@SuppressWarnings("exports")
@NotNullByDefault
public interface ProjectionPhaseHook {
    /// Projects one mounted node without changing the tree or reactive state.
    void project(Widget widget, long frameTimeNanos);
}
