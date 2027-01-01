package org.glavo.oruto.example.launcher;

import java.util.List;
import org.glavo.oruto.widgets.collection.TreeDataSource;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable snapshots used by the launcher and its simulations.
@NotNullByDefault
final class LauncherModels {
    /// Namespace only.
    private LauncherModels() {}

    /// Top-level workspaces.
    @NotNullByDefault
    enum LauncherSection { HOME, INSTANCES, DOWNLOAD, ACCOUNTS, TOOLS, SETTINGS }

    /// Design systems available at runtime.
    @NotNullByDefault
    enum ThemeFamily { SPECTRUM_2, MATERIAL_3, FLUENT_2 }

    /// Procedural landscapes.
    @NotNullByDefault
    enum BackdropPreset { TWILIGHT_PEAKS, EMERALD_VALLEY, DEEP_SLATE, NETHER_DUSK, CLEAN_SURFACE }

    /// Source of a simulated identity.
    @NotNullByDefault
    enum AccountKind { CLOUD, OFFLINE, CUSTOM_AUTH }

    /// Palettes shared by the stage and avatar.
    @NotNullByDefault
    enum CharacterSkinPreset { ADVENTURER, EXPLORER, KNIGHT, MAGE }

    /// Arm widths in voxel units.
    @NotNullByDefault
    enum ArmModel { CLASSIC, SLIM }

    /// Available animation loops and the resting pose.
    @NotNullByDefault
    enum CharacterPose { STATIC, IDLE, WALK, WAVE, RUN }

    /// A local identity with independent studio preferences.
    @NotNullByDefault
    record AccountProfile(int id, String name, AccountKind kind, String provider,
                          CharacterSkinPreset skin, ArmModel arms, boolean outer, boolean cape) {}

    /// Launch environments.
    @NotNullByDefault
    enum ModLoaderKind { VANILLA, FABRIC, NEOFORGE, FORGE, QUILT }

    /// Launch overrides, with zero memory and empty paths inheriting global defaults.
    @NotNullByDefault
    record InstanceConfig(int memoryMB, String javaPath, String gameDir, String jvmArgs,
                          int windowWidth, int windowHeight, boolean fullscreen) {
        /// Starts with the global JVM settings.
        static InstanceConfig defaults() {
            return new InstanceConfig(0, "", "", "", 1280, 720, false);
        }
    }

    /// Local installation and simulated play history.
    @NotNullByDefault
    record GameInstance(int id, String name, String gameVersion, ModLoaderKind loader, String loaderVersion,
                        int modCount, String lastPlayed, int totalMinutes, InstanceConfig config) {
        /// Short version label for the dock and dashboard.
        String badge() {
            return gameVersion + "  ·  " + loaderName(loader);
        }
    }

    /// Display spelling of loader brands.
    static String loaderName(ModLoaderKind loader) {
        return switch (loader) {
            case VANILLA -> "Vanilla";
            case FABRIC -> "Fabric";
            case NEOFORGE -> "NeoForge";
            case FORGE -> "Forge";
            case QUILT -> "Quilt";
        };
    }

    /// Compatibility and update status for installed content.
    @NotNullByDefault
    enum IssueKind { NONE, MISSING_DEPENDENCY, CONFLICT, OUTDATED }

    /// One mod in an instance's manifest.
    @NotNullByDefault
    record ModEntry(String id, String name, String author, String version, String latestVersion, ModLoaderKind loader,
                    long fileSizeBytes, boolean enabled, IssueKind issueKind, String issueDetail, String description,
                    @Unmodifiable List<String> dependencies) {
        /// Preserves the original package metadata when changing state.
        ModEntry change(boolean active, boolean upgrade) {
            boolean update = upgrade && issueKind == IssueKind.OUTDATED;
            return new ModEntry(id, name, author, update ? latestVersion : version, latestVersion, loader,
                    fileSizeBytes, active, update ? IssueKind.NONE : issueKind, update ? "" : issueDetail, description, dependencies);
        }
    }

    /// Local texture or shader archive.
    @NotNullByDefault
    record PackEntry(String name, long sizeBytes, boolean enabled) {}

    /// One locally simulated world.
    @NotNullByDefault
    record WorldSaveEntry(String name, String gameMode, long seed, long sizeBytes, String lastPlayed, String nbtFileId) {}

    /// Types of installable content.
    @NotNullByDefault
    enum Category { GAME, MOD, MODPACK, RESOURCE, SHADER }

    /// A published package in the virtual catalog.
    @NotNullByDefault
    record CatalogItem(String id, Category category, String title, String summary, String author, int downloads,
                       @Unmodifiable List<String> supportedVersions, ModLoaderKind loader, long sizeBytes) {}

    /// Position of a transfer in the scheduler.
    @NotNullByDefault
    enum DownloadStage { QUEUED, DOWNLOADING, PAUSED, COMPLETED, CANCELLED, FAILED }

    /// Phase within an active transfer slot.
    @NotNullByDefault
    enum TransferPhase { RESOLVING, CHUNKS, VERIFYING, INSTALLING }

    /// Immutable queue row, bound to its original installation.
    @NotNullByDefault
    record DownloadTask(int id, int target, CatalogItem item, DownloadStage stage, TransferPhase phase,
                        long bytesDone, long speedBytesPerSec, double phaseSeconds, String errorMessage) {
        /// Changes scheduler state while preserving a resumable offset.
        DownloadTask move(DownloadStage next) {
            return new DownloadTask(id, target, item, next, phase, bytesDone, 0, phaseSeconds, "");
        }

        /// Completed fraction of the package.
        double progress() {
            return (double) bytesDone / item.sizeBytes();
        }
    }

    /// Tag representations accepted by the editor.
    @NotNullByDefault
    enum NBTValueType {
        COMPOUND, LIST, BYTE, SHORT, INT, LONG, FLOAT, DOUBLE, STRING, INT_ARRAY;

        /// Only containers own children.
        boolean container() {
            return this == COMPOUND || this == LIST;
        }

        /// Validates numeric bounds and rejects non-finite floating point values.
        boolean accepts(String value) {
            try {
                return switch (this) {
                    case COMPOUND, LIST -> value.isEmpty();
                    case STRING -> true;
                    case BYTE -> Byte.parseByte(value) >= Byte.MIN_VALUE;
                    case SHORT -> Short.parseShort(value) >= Short.MIN_VALUE;
                    case INT -> Integer.parseInt(value) >= Integer.MIN_VALUE;
                    case LONG -> Long.parseLong(value) >= Long.MIN_VALUE;
                    case FLOAT -> Float.isFinite(Float.parseFloat(value));
                    case DOUBLE -> Double.isFinite(Double.parseDouble(value));
                    case INT_ARRAY -> {
                        if (!value.isBlank()) {
                            for (String part : value.split(",", -1)) Integer.parseInt(part.strip());
                        }
                        yield true;
                    }
                };
            } catch (NumberFormatException ex) {
                return false;
            }
        }
    }

    /// Immutable editable tree with stable row identities.
    @NotNullByDefault
    record NBTNode(int id, String name, NBTValueType type, @Nullable String scalarValue,
                   @Unmodifiable List<NBTNode> children) implements TreeDataSource<NBTNode> {
        /// Freezes children for history snapshots.
        NBTNode {
            children = List.copyOf(children);
        }

        /// Single file root.
        @Override public @Unmodifiable List<NBTNode> roots() { return List.of(this); }
        /// Stable tag key.
        @Override public Object keyOf(NBTNode item) { return item.id; }
        /// Whether to show disclosure.
        @Override public boolean hasChildren(NBTNode item) { return !item.children.isEmpty(); }
        /// Ordered nested tags.
        @Override public @Unmodifiable List<NBTNode> childrenOf(NBTNode item) { return item.children; }

        /// All tags in document order.
        java.util.stream.Stream<NBTNode> walk() {
            return java.util.stream.Stream.concat(java.util.stream.Stream.of(this), children.stream().flatMap(NBTNode::walk));
        }

        /// Replaces only the descendants of a container.
        NBTNode withChildren(@Unmodifiable List<NBTNode> next) {
            return new NBTNode(id, name, type, scalarValue, next);
        }
    }

    /// Reproducible terminal failures.
    @NotNullByDefault
    enum CrashScenario { OUT_OF_MEMORY, MISSING_DEPENDENCY, OPENGL_CONTEXT }

    /// Actionable diagnosis derived from a log signature.
    @NotNullByDefault
    record CrashDiagnosis(String title, String summary, String culprit, String fixLabel, CrashScenario fixActionId) {}

    /// Visible stages of the simulated game session.
    @NotNullByDefault
    enum LaunchPhase { IDLE, CHECKING_FILES, PREPARING_LIBS, LAUNCHING_JVM, RUNNING, CRASHED }

    /// Runtime discovered on the virtual disk.
    @NotNullByDefault
    record JavaRuntimeInfo(String label, String version, String arch, String path) {}

    /// Simulated content sources.
    @NotNullByDefault
    enum Mirror { OFFICIAL, BALANCED, CACHE }

    /// Defaults applied to new launch sessions.
    @NotNullByDefault
    record LauncherSettingsSnapshot(int memoryMB, boolean autoMemory, String selectedJavaPath, String defaultGameDir,
                                    String jvmArgs, int maxConcurrentDownloads, Mirror mirrorSource, boolean verify,
                                    BackdropPreset backdropPreset, double glassOpacity, double blur, int customAccentIndex,
                                    boolean reducedMotion) {}
}
