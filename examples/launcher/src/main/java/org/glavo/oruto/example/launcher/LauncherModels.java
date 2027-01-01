package org.glavo.oruto.example.launcher;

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
