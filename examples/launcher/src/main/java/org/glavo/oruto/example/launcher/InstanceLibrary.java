package org.glavo.oruto.example.launcher;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.IntStream;
import org.glavo.oruto.base.reactive.Signal;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.example.launcher.LauncherModels.*;

/// Isolated inventories keyed by installation id. Download completion targets the original installation.
@NotNullByDefault
final class InstanceLibrary {
    /// Installation roster and counters.
    private final LauncherStore store;
    /// All manifests in this session.
    private final Map<Integer, Inventory> manifests = new HashMap<>();

    /// Content for a single installation.
    @NotNullByDefault
    record Inventory(Signal<@Unmodifiable List<ModEntry>> mods, Signal<@Unmodifiable List<PackEntry>> resources,
                     Signal<@Unmodifiable List<PackEntry>> shaders, @Unmodifiable List<WorldSaveEntry> worlds) {}

    /// Seeds each manifest with a separate set of editable snapshots.
    InstanceLibrary(LauncherStore store) {
        this.store = store;
        for (var game : store.instances.peek()) {
            var mods = IntStream.range(0, game.modCount()).mapToObj(i -> mod(i, game.loader())).toList();
            var worlds = IntStream.range(0, 6).mapToObj(i -> new WorldSaveEntry(
                    List.of("North Basin", "Cloud Lab", "Fjord", "New Port", "Meadow", "Shallows").get(i),
                    List.of("Survival", "Creative", "Hardcore").get(i % 3), 874136515L + 127 * i,
                    (45L + 73L * i) << 20, "2026-12-" + (30 - i), game.id() + "/" + i + "/level.dat")).toList();
            manifests.put(game.id(), new Inventory(Signal.of(mods), Signal.of(packs(12, "Atlas")),
                    Signal.of(packs(8, "Lumen")), worlds));
        }
    }

    /// Active content for reactive filters.
    Inventory current() {
        return manifests.get(store.selectedInstanceId.get());
    }

    /// Updates counters without losing per-instance launch overrides.
    void setMods(int id, @Unmodifiable List<ModEntry> mods) {
        var game = store.instances.peek().stream().filter(i -> i.id() == id).findFirst().orElseThrow();
        boolean vertex = mods.stream().anyMatch(mod -> mod.name().equals("Vertex API"));
        manifests.get(id).mods().set(mods.stream().map(mod -> {
            if (!mod.dependencies().contains("Vertex API")) return mod;
            return new ModEntry(mod.id(), mod.name(), mod.author(), mod.version(), mod.latestVersion(), mod.loader(),
                    mod.fileSizeBytes(), mod.enabled(), vertex ? IssueKind.NONE : IssueKind.MISSING_DEPENDENCY,
                    vertex ? "" : "Vertex API", mod.description(), mod.dependencies());
        }).toList());
        if (game.modCount() != mods.size()) update(game, mods.size(), game.config());
    }

    /// Applies a config or content change without changing selection.
    void update(GameInstance game, int count, InstanceConfig config) {
        var next = new GameInstance(game.id(), game.name(), game.gameVersion(), game.loader(), game.loaderVersion(),
                count, game.lastPlayed(), game.totalMinutes(), config);
        store.instances.set(store.instances.peek().stream().map(i -> i.id() == game.id() ? next : i).toList());
    }

    /// Creates a launchable installation from selected content.
    GameInstance create(String name, String version, ModLoaderKind loader, Inventory inventory) {
        var games = new java.util.ArrayList<>(store.instances.peek());
        int id = games.getLast().id() + 1;
        var game = new GameInstance(id, name, version, loader, loader == ModLoaderKind.VANILLA ? "" : "1.0",
                inventory.mods().peek().size(), "—", 0, InstanceConfig.defaults());
        manifests.put(id, inventory);
        store.disk.put(store.settings.peek().defaultGameDir() + "/" + id + "/instance.json", 1024);
        games.add(game);
        store.instances.set(List.copyOf(games));
        return game;
    }

    /// Delivers the downloaded artifact to its original target.
    void install(int target, CatalogItem item) {
        var inventory = manifests.get(target);
        switch (item.category()) {
            case GAME, MODPACK -> {
                var mods = item.category() == Category.GAME ? List.<ModEntry>of() :
                        IntStream.range(0, 12).mapToObj(i -> mod(i, item.loader())).toList();
                create(item.title(), item.supportedVersions().getFirst(), item.loader(),
                        new Inventory(Signal.of(mods), Signal.of(List.of()), Signal.of(List.of()), List.of()));
            }
            case MOD -> {
                var mods = new java.util.ArrayList<>(inventory.mods().peek());
                mods.add(new ModEntry(item.id(), item.title(), item.author(), "1.0", "1.0", item.loader(),
                        item.sizeBytes(), true, IssueKind.NONE, "", item.summary(), List.of()));
                setMods(target, mods);
            }
            case RESOURCE, SHADER -> {
                var packs = item.category() == Category.RESOURCE ? inventory.resources() : inventory.shaders();
                var next = new java.util.ArrayList<>(packs.peek());
                next.add(new PackEntry(item.title(), item.sizeBytes(), true));
                packs.set(List.copyOf(next));
            }
        }
    }

    /// Generates named archives with deterministic sizes.
    private static @Unmodifiable List<PackEntry> packs(int count, String prefix) {
        return IntStream.range(0, count).mapToObj(i -> new PackEntry(prefix + " " + prefix(i),
                (i + 4L) << 20, i == 0)).toList();
    }

    /// First component of package names.
    static String prefix(int i) {
        return List.of("Amber", "Azure", "Boreal", "Cobalt", "Cloud", "Drift", "Echo", "Frost",
                "Hearth", "Ivory", "Linen", "Ocean", "Pine", "Ruby", "Sage", "Willow").get(i % 16);
    }

    /// Stable package identifiers, distribution metadata and dependency conflicts.
    static ModEntry mod(int i, ModLoaderKind loader) {
        var group = List.of("Trails", "Atlas", "Gears", "Lanterns", "Caves", "Canopies", "Harvest", "Flocks",
                "Bridges", "Echoes", "Rails", "Furnaces", "Vaults", "Castles", "Gems", "Rivers").get(i / 16);
        String name = i == 0 ? "ShaderBridge" : prefix(i) + " " + group;
        var issue = i % 37 == 0 ? IssueKind.CONFLICT : i % 13 == 0 ? IssueKind.MISSING_DEPENDENCY
                : i % 7 == 0 ? IssueKind.OUTDATED : IssueKind.NONE;
        String version = (i % 4 + 1) + "." + (i % 8) + ".1";
        String dependency = issue == IssueKind.MISSING_DEPENDENCY ? "Vertex API" : "Core API";
        return new ModEntry(name.replace(" ", "-").toLowerCase(Locale.ROOT), name, prefix(i + 6) + " Studio",
                version, issue == IssueKind.OUTDATED ? version + ".2" : version,
                i > 0 && i % 37 == 0 ? ModLoaderKind.QUILT : loader,
                204800L + 59381L * i, i % 5 != 2, issue,
                issue == IssueKind.MISSING_DEPENDENCY ? dependency : issue == IssueKind.CONFLICT ? "Render API" : "",
                group, List.of(dependency));
    }
}
