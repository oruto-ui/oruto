package org.glavo.oruto.example.benchmark.scenes;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Ordered catalog of all 12 deterministic end-to-end Oruto benchmark scenes.
@NotNullByDefault
public final class BenchmarkSceneRegistry {
    /// Static utility namespace only.
    private BenchmarkSceneRegistry() {}

    /// Creates fresh instances of all 12 registered scenes in canonical execution order.
    public static @Unmodifiable List<BenchmarkScene> all() {
        return List.of(
                new SDFCardsOpaqueScene(),
                new SDFCardsTranslucentScene(),
                new TypographyMultilingualScene(),
                new PartialDamageMatrixScene(),
                new SweepChartTelemetryScene(),
                new CompositorZeroCommitScene(),
                new VirtualTableScrollScene(),
                new OpticalGlassLayersScene(),
                new HeavyOpticalGlassScrollScene(),
                new SparseStripsSVGScene(),
                new ImageNinePatchMeshScene(),
                new Viewport3DHUDScene(),
                new IdleZeroWakeupScene()
        );
    }

    /// Filters scenes according to CLI `--scenes` IDs (empty list returns all scenes).
    public static @Unmodifiable List<BenchmarkScene> select(List<String> requestedIds) {
        Objects.requireNonNull(requestedIds, "requestedIds");
        var all = all();
        if (requestedIds.isEmpty()) return all;
        var byId = new LinkedHashMap<String, BenchmarkScene>();
        for (var scene : all) byId.put(scene.id(), scene);
        var selected = new ArrayList<BenchmarkScene>(requestedIds.size());
        for (String id : requestedIds) {
            var match = byId.get(id);
            if (match == null) {
                throw new IllegalArgumentException("Unknown benchmark scene id: '" + id
                        + "'. Available: " + String.join(", ", byId.keySet()));
            }
            selected.add(match);
        }
        return List.copyOf(selected);
    }
}
