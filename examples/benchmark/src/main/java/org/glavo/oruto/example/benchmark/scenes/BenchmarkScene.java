package org.glavo.oruto.example.benchmark.scenes;

import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;

/// Deterministic, self-contained end-to-end rendering benchmark scene.
@NotNullByDefault
public interface BenchmarkScene {
    /// Fixed PRNG seed shared across all scenes for deterministic reproducibility.
    long DEFAULT_SEED = 0x5EED_0131L;

    /// Stable CLI/report identifier (lowercase snake_case).
    String id();

    /// Human-readable display title shown in reports and the summary view.
    String title();

    /// Subsystem category label (`2D`, `Text`, `Damage`, `Compositor`, `Widgets`, `Glass`, `Vector`, `Image`, `3D`, `Audit`).
    String category();

    /// Relative weight used when computing the aggregate weighted FPS score.
    float weight();

    /// Short description printed by `--list`.
    String description();

    /// Constructs the declarative root widget specification for the active viewport context.
    WidgetSpec build(BenchmarkSceneContext cx);

    /// Advances deterministic simulation state for one frame.
    /// Scenes with {@link #expectZeroSteadyCommits()} or {@link #isIdleAudit()} must not dirty UI state here.
    void step(int frameIndex, long simTimeNanos);

    /// Releases any scene-local resources created during {@link #build(BenchmarkSceneContext)}.
    default void reset() {}

    /// When `true`, steady-state measured frames must produce zero UI commits.
    default boolean expectZeroSteadyCommits() {
        return false;
    }

    /// When `true`, the scene audits idle quiescence (zero commits and zero presented frames).
    default boolean isIdleAudit() {
        return false;
    }
}
