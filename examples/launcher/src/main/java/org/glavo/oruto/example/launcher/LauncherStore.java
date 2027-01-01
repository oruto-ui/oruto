package org.glavo.oruto.example.launcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.example.common.ExampleAppContext;
import org.glavo.oruto.theme.fluent2.Fluent2Theme;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.spectrum2.Spectrum2Accent;
import org.glavo.oruto.theme.spectrum2.Spectrum2Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.example.launcher.LauncherModels.*;

/// Window-local state. All user changes live only for this session.
@NotNullByDefault
final class LauncherStore {
    /// Host appearance, locale and frame services.
    final ExampleAppContext context;
    /// Visible workspace.
    final Signal<LauncherSection> activeSection = Signal.of(LauncherSection.HOME);
    /// Current design system.
    final Signal<ThemeFamily> themeFamily = Signal.of(ThemeFamily.SPECTRUM_2);
    /// Accent samples in Spectrum preset order.
    static final @Unmodifiable List<Integer> ACCENTS = List.of(0x2675ec, 0x5956db, 0x913de0,
            0xc62b88, 0xd83746, 0xe56518, 0x128654);
    /// Available runtime installations.
    static final @Unmodifiable List<JavaRuntimeInfo> RUNTIMES = List.of(
            new JavaRuntimeInfo("Temurin", "25.0.1", "x64", "/opt/jdks/temurin-25/bin/java"),
            new JavaRuntimeInfo("GraalVM", "25", "x64", "/opt/jdks/graalvm-25/bin/java"),
            new JavaRuntimeInfo("Temurin", "21.0.6", "x64", "/opt/jdks/temurin-21/bin/java"));
    /// Files visible to all pickers in the window.
    final MockLauncherFileSystem disk = new MockLauncherFileSystem();
    /// Global launch and transfer preferences.
    final Signal<LauncherSettingsSnapshot> settings = Signal.of(defaults());
    /// Profiles ordered by creation time.
    final Signal<@Unmodifiable List<AccountProfile>> accounts = Signal.of(List.of(
            new AccountProfile(1, "Rowan", AccountKind.CLOUD, "rowan@example.test", CharacterSkinPreset.ADVENTURER, ArmModel.CLASSIC, true, true),
            new AccountProfile(2, "June", AccountKind.OFFLINE, "", CharacterSkinPreset.EXPLORER, ArmModel.SLIM, false, false),
            new AccountProfile(3, "Atlas", AccountKind.CUSTOM_AUTH, "realm.example.test", CharacterSkinPreset.KNIGHT, ArmModel.CLASSIC, true, false)));
    /// Id of the current profile.
    final Signal<Integer> selectedAccountId = Signal.of(1);
    /// Installation library.
    final Signal<@Unmodifiable List<GameInstance>> instances = Signal.of(List.of(
            new GameInstance(1, "Alpine Crossing", "1.21.4", ModLoaderKind.FABRIC, "0.16.10", 256, "19:42", 3418, InstanceConfig.defaults()),
            new GameInstance(2, "Moss & Brass", "1.21.1", ModLoaderKind.NEOFORGE, "21.1.86", 82, "15:26", 982, InstanceConfig.defaults()),
            new GameInstance(3, "Cinderworks", "1.20.1", ModLoaderKind.FORGE, "47.3.0", 54, "12:05", 780, InstanceConfig.defaults()),
            new GameInstance(4, "Quiet Isles", "1.21.4", ModLoaderKind.VANILLA, "", 0, "09:32", 125, InstanceConfig.defaults())));
    /// Active installation.
    final Signal<Integer> selectedInstanceId = Signal.of(1);
    /// Per-instance files and manifests.
    final InstanceLibrary library = new InstanceLibrary(this);

    /// Resolves an instance override or the shared library root.
    String directory() {
        String local = instance().config().gameDir();
        return local.isBlank() ? settings.get().defaultGameDir() + "/" + instance().id() : local;
    }

    /// Active transfers continue while the catalog is hidden.
    final DownloadSimulator downloads = new DownloadSimulator(this);

    /// Metadata and archive contents for wizard results.
    final java.util.Map<String, LauncherWizardDialog.Manifest> manifests = new java.util.HashMap<>();

    /// Session phase for both the dock and the dashboard.
    final Signal<LaunchPhase> launchPhase = Signal.of(LaunchPhase.IDLE);
    /// Fraction of startup work completed.
    final Signal<Double> launchProgress = Signal.of(0.0);
    /// Active tools tab.
    final Signal<Boolean> editingNBT = Signal.of(false);
    /// Bounded log and crash diagnostics.
    final GameLog log = new GameLog(this);
    /// Wall time advanced by the deterministic launch clock.
    private double elapsed;

    /// Adopts the host's initial appearance and locale.
    LauncherStore(ExampleAppContext context) {
        this.context = context;
        applyTheme(ThemeFamily.SPECTRUM_2);
    }

    /// Factory settings.
    static LauncherSettingsSnapshot defaults() {
        return new LauncherSettingsSnapshot(2048, false, RUNTIMES.getFirst().path(), "/Users/player/games/instances",
                "-XX:+UseG1GC", 3, Mirror.BALANCED, true, BackdropPreset.TWILIGHT_PEAKS, 0.94, 0, 0, false);
    }

    /// Short-lived preference edit, published atomically as an immutable snapshot.
    @NotNullByDefault
    static final class SettingsDraft {
        /// Manual heap in megabytes.
        int memoryMB;
        /// Automatic heap selection.
        boolean autoMemory;
        /// Selected virtual executable.
        String selectedJavaPath;
        /// Library root.
        String defaultGameDir;
        /// Extra startup flags.
        String jvmArgs;
        /// Transfer slots.
        int maxConcurrentDownloads;
        /// Content provider.
        Mirror mirrorSource;
        /// Verify downloaded content.
        boolean verify;
        /// Landscape selection.
        BackdropPreset backdropPreset;
        /// Panel tint.
        double glassOpacity;
        /// Backdrop blur radius.
        double blur;
        /// Palette sample.
        int customAccentIndex;
        /// Local motion preference.
        boolean reducedMotion;

        /// Starts from the current preferences.
        SettingsDraft(LauncherSettingsSnapshot current) {
            memoryMB = current.memoryMB();
            autoMemory = current.autoMemory();
            selectedJavaPath = current.selectedJavaPath();
            defaultGameDir = current.defaultGameDir();
            jvmArgs = current.jvmArgs();
            maxConcurrentDownloads = current.maxConcurrentDownloads();
            mirrorSource = current.mirrorSource();
            verify = current.verify();
            backdropPreset = current.backdropPreset();
            glassOpacity = current.glassOpacity();
            blur = current.blur();
            customAccentIndex = current.customAccentIndex();
            reducedMotion = current.reducedMotion();
        }

        /// Constrains values to the ranges offered by the controls.
        LauncherSettingsSnapshot snapshot() {
            return new LauncherSettingsSnapshot(Math.clamp(memoryMB, 512, 16384), autoMemory, selectedJavaPath,
                    defaultGameDir, jvmArgs, Math.clamp(maxConcurrentDownloads, 1, 16), mirrorSource, verify,
                    backdropPreset, glassOpacity, blur, customAccentIndex, reducedMotion);
        }
    }

    /// Publishes one edit and updates any affected host services.
    void updateSettings(java.util.function.Consumer<SettingsDraft> edit) {
        var previous = settings.peek();
        var draft = new SettingsDraft(previous);
        edit.accept(draft);
        settings.set(draft.snapshot());
        if (draft.maxConcurrentDownloads != previous.maxConcurrentDownloads()) downloads.rebalance();
        if (previous.customAccentIndex() != draft.customAccentIndex) applyTheme(themeFamily.peek());
    }

    /// Changes the manual heap limit.
    void setMemory(int value) {
        updateSettings(d -> d.memoryMB = value);
    }

    /// Current UI strings.
    LauncherMessages messages() {
        return LauncherMessages.forLocale(context.locale().get());
    }

    /// Changes language without losing library edits.
    void toggleLanguage() {
        context.setLocale(context.locale().peek().getLanguage().equals("zh") ? Locale.ENGLISH : Locale.SIMPLIFIED_CHINESE);
    }

    /// Preserves manual or system appearance across family changes.
    void applyTheme(ThemeFamily family) {
        int index = settings.peek().customAccentIndex();
        var accent = Color.argb8(0xff000000 | ACCENTS.get(index));
        var theme = switch (family) {
            case SPECTRUM_2 -> Spectrum2Theme.light(Spectrum2Accent.values()[index]);
            case MATERIAL_3 -> Material3Theme.light(accent);
            case FLUENT_2 -> Fluent2Theme.light(accent);
        };
        themeFamily.set(family);
        context.theme().set(theme.withAppearance(context.theme().peek().appearance()));
    }

    /// Selects the active workspace.
    void selectSection(LauncherSection section) {
        activeSection.set(section);
    }

    /// Resolves the selected account against the latest snapshot.
    AccountProfile account() {
        int id = selectedAccountId.get();
        return accounts.get().stream().filter(a -> a.id() == id).findFirst().orElseThrow();
    }

    /// Selects an existing account.
    void selectAccount(int id) {
        if (accounts.peek().stream().anyMatch(a -> a.id() == id)) selectedAccountId.set(id);
    }

    /// Adds and selects a local profile.
    void addAccount(String name, AccountKind kind, String provider) {
        var next = new ArrayList<>(accounts.peek());
        int id = next.getLast().id() + 1;
        next.add(new AccountProfile(id, name.strip(), kind, provider, CharacterSkinPreset.ADVENTURER,
                ArmModel.CLASSIC, true, false));
        accounts.set(List.copyOf(next));
        selectAccount(id);
    }

    /// Keeps at least one account in the roster.
    void removeAccount() {
        if (accounts.peek().size() == 1) return;
        int id = selectedAccountId.peek();
        var next = accounts.peek().stream().filter(a -> a.id() != id).toList();
        selectAccount(next.getFirst().id());
        accounts.set(next);
    }

    /// Changes the current profile without altering roster order.
    void updateAccount(UnaryOperator<AccountProfile> change) {
        accounts.set(accounts.peek().stream().map(a -> a.id() == selectedAccountId.peek() ? change.apply(a) : a).toList());
    }

    /// Current installation for launch and editing.
    GameInstance instance() {
        int id = selectedInstanceId.get();
        return instances.get().stream().filter(i -> i.id() == id).findFirst().orElseThrow();
    }

    /// Ends a previous session before changing launch targets.
    void selectInstance(int id) {
        if (selectedInstanceId.peek() != id && instances.peek().stream().anyMatch(i -> i.id() == id)) {
            stopSimulatedGame();
            selectedInstanceId.set(id);
        }
    }

    /// Effective heap size, including instance overrides.
    int memoryMB() {
        int local = instance().config().memoryMB();
        return local > 0 ? local : settings.get().autoMemory() ? 4096 : settings.get().memoryMB();
    }

    /// Opens the live session or begins a new one.
    void launchOrConsole() {
        if (launchPhase.peek() == LaunchPhase.RUNNING || launchPhase.peek() == LaunchPhase.CRASHED) {
            editingNBT.set(false);
            selectSection(LauncherSection.TOOLS);
        } else if (!starting()) {
            startSimulatedLaunch();
        }
    }

    /// True while the progress bar still needs frames.
    boolean starting() {
        return switch (launchPhase.get()) {
            case CHECKING_FILES, PREPARING_LIBS, LAUNCHING_JVM -> true;
            default -> false;
        };
    }

    /// Starts verification at time zero.
    void startSimulatedLaunch() {
        log.begin();
        elapsed = 0;
        launchProgress.set(0.0);
        launchPhase.set(LaunchPhase.CHECKING_FILES);
        context.session().runtime().notifyTickerActive();
    }

    /// Advances startup by virtual seconds, including any crossed boundaries.
    void stepLaunch(double seconds) {
        if (!starting()) return;
        log.milestones(elapsed, elapsed + seconds);
        elapsed += seconds;
        launchProgress.set(Math.min(1, elapsed / 3));
        launchPhase.set(elapsed < 1 ? LaunchPhase.CHECKING_FILES : elapsed < 2 ? LaunchPhase.PREPARING_LIBS
                : elapsed < 3 ? LaunchPhase.LAUNCHING_JVM : LaunchPhase.RUNNING);
    }

    /// Stops startup or a running session.
    void stopSimulatedGame() {
        if (launchPhase.peek() != LaunchPhase.IDLE) log.stopped();
        launchPhase.set(LaunchPhase.IDLE);
        launchProgress.set(0.0);
    }
}
