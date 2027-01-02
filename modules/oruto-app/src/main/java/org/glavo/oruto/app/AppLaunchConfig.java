package org.glavo.oruto.app;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.host.ControllerSelectionPolicy;
import org.glavo.oruto.core.host.RenderExecutor;
import org.glavo.oruto.core.host.WindowClosePolicy;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.host.WindowInitialPlacement;
import org.glavo.oruto.spi.surface.TitlebarMode;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable configuration passed to {@link OrutoApp} when launching an application.
@NotNullByDefault
public final class AppLaunchConfig {
    /// Default GPU atlas cache budget (32 MiB).
    public static final long DEFAULT_ATLAS_BUDGET_BYTES = 32L << 20;
    /// Minimum allowed GPU atlas cache budget (16 MiB).
    public static final long MIN_ATLAS_BUDGET_BYTES = 16L << 20;

    /// Primary language subtags that default to right-to-left layout.
    private static final @Unmodifiable Set<String> RTL_LANGUAGES = Set.of("ar", "he", "iw", "fa", "ur");

    /// Default writing-mode resolver using vertical left-to-right for Traditional Mongolian.
    private static final Function<Locale, WritingMode> DEFAULT_WRITING_MODE =
            locale -> "Mong".equals(locale.getScript()) ? WritingMode.VERTICAL_LR : WritingMode.HORIZONTAL_TB;

    /// Default text-direction resolver using right-to-left for common RTL languages.
    private static final Function<Locale, TextDirection> DEFAULT_TEXT_DIRECTION =
            locale -> RTL_LANGUAGES.contains(locale.getLanguage()) ? TextDirection.RTL : TextDirection.LTR;

    /// Initial window title.
    private final String title;
    /// Optional presentation policy borrowed by this launch.
    private final @Nullable RenderExecutor renderExecutor;
    /// Optional caller-owned fonts and preloads.
    private final @Nullable SharedAppAssets sharedAssets;
    /// Initial logical window dimensions.
    private final Size initialSize;
    /// Whether the primary window can be resized by the user.
    private final boolean resizable;
    /// Whether the primary window uses host window decorations.
    private final boolean decorated;
    /// Initial screen placement strategy.
    private final WindowInitialPlacement initialPlacement;
    /// Window titlebar integration mode.
    private final TitlebarMode titlebarMode;
    /// Application exit policy when managed windows close.
    private final WindowClosePolicy closePolicy;
    /// Requested platform host identifier (`auto`, `win32`, `macos`, `xdg`, `web`, `headless`).
    private final String platform;
    /// Requested renderer backend (`auto`, `d3d11`, `metal`, `vulkan`, `gl`, `opengl`, `gles`, `webgpu`, `webgl2`, `cpu`, `hybrid`).
    private final String backend;
    /// Opt-in lazy CPU-to-GPU hybrid presentation policy.
    private final HybridPresentationPolicy hybridPresentation;
    /// Optional override for platform discovery.
    private final @Nullable PlatformSelector platformSelector;
    /// Options for any platform host, with web options taking precedence on web hosts.
    private final @Unmodifiable Map<String, String> platformOptions;
    /// Optional adapter policy for native rendering.
    private final @Nullable GPUSelector gpuSelector;
    /// Controller driver policy.
    private final ControllerSelectionPolicy controllerPolicy;
    /// Optional customization applied to the default image registry.
    private final @Nullable Consumer<ImageCodecRegistry.Builder> imageCodecConfigurer;
    /// Optional settings forwarded to the web platform host.
    private final @Unmodifiable Map<String, String> webOptions;
    /// GPU atlas cache budget in bytes, clamped to at least {@link #MIN_ATLAS_BUDGET_BYTES}.
    private final long atlasBudgetBytes;
    /// Initial application theme mode.
    private final AppThemeMode themeMode;
    /// Explicit display medium override, or null to follow host display capabilities.
    private final @Nullable DisplayMedium displayMedium;
    /// Explicit text subpixel layout override, or null for automatic safe resolution.
    private final @Nullable SubpixelLayout subpixelLayoutOverride;
    /// Whether `AppContext` automatically selects OLED true-black and e-paper themes.
    private final boolean adaptThemeToDisplayMedium;
    /// Explicit initial locale, or null to follow the JVM display locale.
    private final @Nullable Locale initialLocale;
    /// Whether the application tracks system display-locale changes automatically.
    private final boolean followSystemLocale;
    /// Resolver mapping a locale to its base writing mode.
    private final Function<Locale, WritingMode> writingModeResolver;
    /// Resolver mapping a locale to its base text direction.
    private final Function<Locale, TextDirection> textDirectionResolver;
    /// Whether to run in automated smoke-verification mode.
    private final boolean smoke;
    /// Optional PNG output path for headless preview rendering.
    private final @Nullable Path previewOutput;
    /// Optional callback executed during smoke runs after the first commit.
    private final @Nullable Consumer<AppContext> onSmoke;
    /// Optional cleanup hook executed after all windows and assets have been closed.
    private final @Nullable Runnable onShutdown;

    /// Copies validated settings from the builder.
    private AppLaunchConfig(Builder builder) {
        this.title = builder.title;
        renderExecutor = builder.renderExecutor;
        sharedAssets = builder.sharedAssets;
        this.initialSize = builder.initialSize;
        this.resizable = builder.resizable;
        this.decorated = builder.decorated;
        this.initialPlacement = builder.initialPlacement;
        this.titlebarMode = builder.titlebarMode;
        this.closePolicy = builder.closePolicy;
        this.platform = builder.platform;
        this.backend = builder.backend;
        this.hybridPresentation = builder.hybridPresentation;
        this.platformSelector = builder.platformSelector;
        this.platformOptions = Map.copyOf(builder.platformOptions);
        this.gpuSelector = builder.gpuSelector;
        this.controllerPolicy = builder.controllerPolicy;
        this.imageCodecConfigurer = builder.imageCodecConfigurer;
        this.webOptions = Map.copyOf(builder.webOptions);
        this.atlasBudgetBytes = Math.max(MIN_ATLAS_BUDGET_BYTES, builder.atlasBudgetBytes);
        this.themeMode = builder.themeMode;
        this.displayMedium = builder.displayMedium;
        this.subpixelLayoutOverride = builder.subpixelLayoutOverride;
        this.adaptThemeToDisplayMedium = builder.adaptThemeToDisplayMedium;
        this.initialLocale = builder.initialLocale;
        this.followSystemLocale = builder.followSystemLocale;
        this.writingModeResolver = builder.writingModeResolver;
        this.textDirectionResolver = builder.textDirectionResolver;
        this.smoke = builder.smoke;
        this.previewOutput = builder.previewOutput;
        this.onSmoke = builder.onSmoke;
        this.onShutdown = builder.onShutdown;
    }

    /// Creates a new fluent builder with default desktop window, theme, and backend options.
    public static Builder builder(String title, Size initialSize) {
        return new Builder(title, initialSize);
    }

    /// Creates a launch configuration using all default options.
    public static AppLaunchConfig of(String title, Size initialSize) {
        return builder(title, initialSize).build();
    }

    /// Returns the default locale-to-writing-mode resolver.
    public static WritingMode defaultWritingMode(Locale locale) {
        return DEFAULT_WRITING_MODE.apply(Objects.requireNonNull(locale));
    }

    /// Returns the default locale-to-text-direction resolver.
    public static TextDirection defaultTextDirection(Locale locale) {
        return DEFAULT_TEXT_DIRECTION.apply(Objects.requireNonNull(locale));
    }

    /// Builds a {@link WindowDescriptor} for the primary application window.
    public WindowDescriptor windowDescriptor() {
        return new WindowDescriptor(title, initialSize, resizable, decorated, initialPlacement);
    }

    /// Returns the scheduling override, or null for host defaults.
    public @Nullable RenderExecutor renderExecutor() { return renderExecutor; }

    /// Returns the shared foundation, or null for private assets.
    public @Nullable SharedAppAssets sharedAssets() { return sharedAssets; }

    /// Initial window title.
    public String title() { return title; }

    /// Initial logical window size.
    public Size initialSize() { return initialSize; }

    /// Whether the primary window is resizable.
    public boolean resizable() { return resizable; }

    /// Whether the primary window uses native decorations.
    public boolean decorated() { return decorated; }

    /// Initial screen placement strategy.
    public WindowInitialPlacement initialPlacement() { return initialPlacement; }

    /// Window titlebar integration mode.
    public TitlebarMode titlebarMode() { return titlebarMode; }

    /// Exit policy applied when managed windows close.
    public WindowClosePolicy closePolicy() { return closePolicy; }

    /// Requested platform host identifier.
    public String platform() { return platform; }

    /// Requested rendering backend identifier.
    public String backend() { return backend; }

    /// Opt-in lazy CPU-to-GPU hybrid presentation policy.
    public HybridPresentationPolicy hybridPresentation() { return hybridPresentation; }

    /// Optional override for platform discovery.
    public @Nullable PlatformSelector platformSelector() { return platformSelector; }

    /// Options for any platform host, with web options taking precedence on web hosts.
    public @Unmodifiable Map<String, String> platformOptions() { return platformOptions; }

    /// Optional adapter policy for native rendering.
    public @Nullable GPUSelector gpuSelector() { return gpuSelector; }

    /// Controller driver policy.
    public ControllerSelectionPolicy controllerPolicy() { return controllerPolicy; }

    /// Optional customization applied to the default image registry.
    public @Nullable Consumer<ImageCodecRegistry.Builder> imageCodecConfigurer() { return imageCodecConfigurer; }

    /// Immutable web platform options map.
    public @Unmodifiable Map<String, String> webOptions() { return webOptions; }

    /// GPU atlas cache budget in bytes (at least {@link #MIN_ATLAS_BUDGET_BYTES}).
    public long atlasBudgetBytes() { return atlasBudgetBytes; }

    /// Initial application theme mode.
    public AppThemeMode themeMode() { return themeMode; }

    /// Explicit display medium override, or null when using the active display's reported medium.
    public @Nullable DisplayMedium displayMedium() { return displayMedium; }

    /// Explicit subpixel layout override, or null when resolved automatically from display properties.
    public @Nullable SubpixelLayout subpixelLayoutOverride() { return subpixelLayoutOverride; }

    /// Whether theme selection automatically adapts to OLED and e-paper displays.
    public boolean adaptThemeToDisplayMedium() { return adaptThemeToDisplayMedium; }

    /// Parses a `-Doruto.display.medium` value, returning null when unset or blank.
    public static @Nullable DisplayMedium parseDisplayMedium(@Nullable String value) {
        if (value == null || value.isBlank()) return null;
        return switch (value.strip().toLowerCase(Locale.ROOT).replace('-', '_')) {
            case "standard" -> DisplayMedium.STANDARD;
            case "oled" -> DisplayMedium.OLED;
            case "e_paper", "epaper" -> DisplayMedium.E_PAPER;
            case "projector" -> DisplayMedium.PROJECTOR;
            default -> throw new IllegalArgumentException(
                    "Expected display medium standard|oled|e-paper|projector, got: " + value);
        };
    }

    /// Parses a `-Doruto.display.subpixel` value, returning null when unset or blank.
    public static @Nullable SubpixelLayout parseSubpixelLayout(@Nullable String value) {
        if (value == null || value.isBlank()) return null;
        return switch (value.strip().toLowerCase(Locale.ROOT).replace('-', '_')) {
            case "none" -> SubpixelLayout.NONE;
            case "rgb", "rgb_horizontal" -> SubpixelLayout.RGB_HORIZONTAL;
            case "bgr", "bgr_horizontal" -> SubpixelLayout.BGR_HORIZONTAL;
            default -> throw new IllegalArgumentException(
                    "Expected subpixel layout none|rgb|bgr, got: " + value);
        };
    }

    /// Explicit initial locale, or null when following the system default locale.
    public @Nullable Locale initialLocale() { return initialLocale; }

    /// Whether the application tracks system locale updates automatically.
    public boolean followSystemLocale() { return followSystemLocale; }

    /// Resolver converting a locale into its base {@link WritingMode}.
    public Function<Locale, WritingMode> writingModeResolver() { return writingModeResolver; }

    /// Resolver converting a locale into its base {@link TextDirection}.
    public Function<Locale, TextDirection> textDirectionResolver() { return textDirectionResolver; }

    /// Whether automated smoke mode is enabled.
    public boolean smoke() { return smoke; }

    /// Optional PNG preview output path.
    public @Nullable Path previewOutput() { return previewOutput; }

    /// Optional callback run during smoke verification.
    public @Nullable Consumer<AppContext> onSmoke() { return onSmoke; }

    /// Optional shutdown hook run after closing all resources.
    public @Nullable Runnable onShutdown() { return onShutdown; }

    /// Fluent mutable builder for {@link AppLaunchConfig}.
    @NotNullByDefault
    public static final class Builder {
        /// Primary window title.
        private String title;
        /// Borrowed scheduling policy.
        private @Nullable RenderExecutor renderExecutor;
        /// Borrowed fonts and preloads.
        private @Nullable SharedAppAssets sharedAssets;
        /// Primary window logical size.
        private Size initialSize;
        /// Resizable flag.
        private boolean resizable = true;
        /// Decorated flag.
        private boolean decorated = true;
        /// Initial placement preference.
        private WindowInitialPlacement initialPlacement = WindowInitialPlacement.CENTER_CURSOR_DISPLAY;
        /// Titlebar mode.
        private TitlebarMode titlebarMode = TitlebarMode.SYSTEM;
        /// Close exit policy.
        private WindowClosePolicy closePolicy = WindowClosePolicy.EXIT_WHEN_PRIMARY_CLOSED;
        /// Requested platform identifier.
        private String platform = "auto";
        /// Requested backend identifier.
        private String backend = "auto";
        /// Opt-in lazy CPU-to-GPU hybrid presentation policy.
        private HybridPresentationPolicy hybridPresentation = HybridPresentationPolicy.DISABLED;
        /// Optional override for platform discovery.
        private @Nullable PlatformSelector platformSelector;
        /// Options for any platform host, with web options taking precedence on web hosts.
        private Map<String, String> platformOptions = new HashMap<>();
        /// Optional adapter policy for native rendering.
        private @Nullable GPUSelector gpuSelector;
        /// Controller driver policy.
        private ControllerSelectionPolicy controllerPolicy = ControllerSelectionPolicy.automatic();
        /// Optional customization applied to the default image registry.
        private @Nullable Consumer<ImageCodecRegistry.Builder> imageCodecConfigurer;
        /// Mutable web host options map.
        private Map<String, String> webOptions = new HashMap<>();
        /// GPU atlas cache budget.
        private long atlasBudgetBytes = DEFAULT_ATLAS_BUDGET_BYTES;
        /// Initial theme mode.
        private AppThemeMode themeMode = AppThemeMode.SYSTEM;
        /// Optional display medium override initialized from `-Doruto.display.medium`.
        private @Nullable DisplayMedium displayMedium = parseDisplayMedium(System.getProperty("oruto.display.medium"));
        /// Optional subpixel layout override initialized from `-Doruto.display.subpixel`.
        private @Nullable SubpixelLayout subpixelLayoutOverride =
                parseSubpixelLayout(System.getProperty("oruto.display.subpixel"));
        /// Whether to automatically adapt themes for OLED dark mode and e-paper panels.
        private boolean adaptThemeToDisplayMedium = true;
        /// Optional explicit locale.
        private @Nullable Locale initialLocale;
        /// Whether follow-system-locale was explicitly configured.
        private @Nullable Boolean followSystemLocaleOverride;
        /// Computed follow-system-locale flag.
        private boolean followSystemLocale = true;
        /// Writing-mode resolver.
        private Function<Locale, WritingMode> writingModeResolver = DEFAULT_WRITING_MODE;
        /// Text-direction resolver.
        private Function<Locale, TextDirection> textDirectionResolver = DEFAULT_TEXT_DIRECTION;
        /// Smoke mode flag.
        private boolean smoke;
        /// Preview output path.
        private @Nullable Path previewOutput;
        /// Smoke callback.
        private @Nullable Consumer<AppContext> onSmoke;
        /// Shutdown callback.
        private @Nullable Runnable onShutdown;

        /// Initializes the builder with required title and initial logical size.
        private Builder(String title, Size initialSize) {
            this.title = Objects.requireNonNull(title, "title");
            this.initialSize = Objects.requireNonNull(initialSize, "initialSize");
        }

        /// Overrides the host default without transferring ownership.
        public Builder renderExecutor(@Nullable RenderExecutor executor) {
            renderExecutor = executor;
            return this;
        }

        /// Borrows an existing catalog in place of private fonts and codecs.
        public Builder sharedAssets(@Nullable SharedAppAssets assets) {
            sharedAssets = assets;
            return this;
        }

        /// Sets the primary window title.
        public Builder title(String title) {
            this.title = Objects.requireNonNull(title, "title");
            return this;
        }

        /// Sets the initial logical window size.
        public Builder initialSize(Size initialSize) {
            this.initialSize = Objects.requireNonNull(initialSize, "initialSize");
            return this;
        }

        /// Controls whether the primary window can be resized.
        public Builder resizable(boolean resizable) {
            this.resizable = resizable;
            return this;
        }

        /// Controls whether the primary window displays host decorations.
        public Builder decorated(boolean decorated) {
            this.decorated = decorated;
            return this;
        }

        /// Sets the initial window placement preference.
        public Builder initialPlacement(WindowInitialPlacement placement) {
            this.initialPlacement = Objects.requireNonNull(placement, "placement");
            return this;
        }

        /// Sets the titlebar integration mode (`SYSTEM` by default).
        public Builder titlebarMode(TitlebarMode titlebarMode) {
            this.titlebarMode = Objects.requireNonNull(titlebarMode, "titlebarMode");
            return this;
        }

        /// Sets the window-manager exit policy.
        public Builder closePolicy(WindowClosePolicy closePolicy) {
            this.closePolicy = Objects.requireNonNull(closePolicy, "closePolicy");
            return this;
        }

        /// Sets the requested platform host (`auto`, `win32`, `macos`, `xdg`, `web`, `headless`).
        public Builder platform(String platform) {
            String normalized = Objects.requireNonNull(platform, "platform").strip().toLowerCase(Locale.ROOT);
            if (normalized.isEmpty()) throw new IllegalArgumentException("platform must not be blank");
            this.platform = normalized;
            return this;
        }

        /// Sets the requested renderer backend (`auto`, `d3d11`, `metal`, `vulkan`, `gl`, `opengl`, `gles`, `webgpu`, `webgl2`, `cpu`, `hybrid`).
        public Builder backend(String backend) {
            String normalized = Objects.requireNonNull(backend, "backend").strip().toLowerCase(Locale.ROOT);
            if (normalized.isEmpty()) throw new IllegalArgumentException("backend must not be blank");
            this.backend = normalized;
            if (normalized.equals("hybrid") && this.hybridPresentation == HybridPresentationPolicy.DISABLED) {
                this.hybridPresentation = HybridPresentationPolicy.ADAPTIVE_HYBRID;
            }
            return this;
        }

        /// Configures the opt-in lazy CPU-to-GPU hybrid presentation policy.
        public Builder hybridPresentation(HybridPresentationPolicy policy) {
            this.hybridPresentation = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /// Optional override for platform discovery.
        public Builder platformSelector(@Nullable PlatformSelector value) {
            platformSelector = value;
            return this;
        }

        /// Options for any platform host, with web options taking precedence on web hosts.
        public Builder platformOptions(Map<String, String> value) {
            platformOptions = new HashMap<>(value);
            return this;
        }

        /// Optional adapter policy for native rendering.
        public Builder gpuSelector(@Nullable GPUSelector value) {
            gpuSelector = value;
            return this;
        }

        /// Controller driver policy.
        public Builder controllerPolicy(ControllerSelectionPolicy value) {
            controllerPolicy = Objects.requireNonNull(value);
            return this;
        }

        /// Registers codec overrides after discovery and before the shared registry is frozen.
        public Builder imageCodecConfigurer(@Nullable Consumer<ImageCodecRegistry.Builder> value) {
            imageCodecConfigurer = value;
            return this;
        }

        /// Adds or replaces a single platform option.
        public Builder platformOption(String key, String value) {
            platformOptions.put(Objects.requireNonNull(key), Objects.requireNonNull(value));
            return this;
        }

        /// Tries matching adapters in the given order, stopping at the first CPU entry.
        public Builder backendFallbackOrder(List<String> backendIds) {
            var order = backendIds.stream().map(id -> id.strip().toLowerCase(Locale.ROOT))
                    .takeWhile(id -> !id.equals("cpu")).toList();
            return gpuSelector((adapters, surface, env) -> order.stream()
                    .flatMap(id -> adapters.stream().filter(adapter -> OrutoApp.matchesBackend(adapter.backendId(), id)))
                    .distinct().toList());
        }

        /// Replaces the web host option map.
        public Builder webOptions(Map<String, String> webOptions) {
            Objects.requireNonNull(webOptions, "webOptions");
            this.webOptions = new HashMap<>(webOptions);
            return this;
        }

        /// Sets a single web host option key/value pair.
        public Builder webOption(String key, String value) {
            this.webOptions.put(Objects.requireNonNull(key, "key"), Objects.requireNonNull(value, "value"));
            return this;
        }

        /// Sets the GPU atlas cache budget in bytes, clamped to at least {@link #MIN_ATLAS_BUDGET_BYTES}.
        public Builder atlasBudgetBytes(long atlasBudgetBytes) {
            this.atlasBudgetBytes = Math.max(MIN_ATLAS_BUDGET_BYTES, atlasBudgetBytes);
            return this;
        }

        /// Sets the initial application theme mode.
        public Builder themeMode(AppThemeMode themeMode) {
            this.themeMode = Objects.requireNonNull(themeMode, "themeMode");
            return this;
        }

        /// Overrides the display medium reported by the platform host (null restores automatic detection).
        public Builder displayMedium(@Nullable DisplayMedium displayMedium) {
            this.displayMedium = displayMedium;
            return this;
        }

        /// Overrides automatic subpixel layout resolution (null restores safe automatic resolution).
        public Builder subpixelLayoutOverride(@Nullable SubpixelLayout subpixelLayoutOverride) {
            this.subpixelLayoutOverride = subpixelLayoutOverride;
            return this;
        }

        /// Controls whether OLED dark mode uses `Themes.darkOled()` and e-paper uses `Themes.ePaper()`.
        public Builder adaptThemeToDisplayMedium(boolean adaptThemeToDisplayMedium) {
            this.adaptThemeToDisplayMedium = adaptThemeToDisplayMedium;
            return this;
        }

        /// Sets an explicit initial locale (or null to follow the system default locale).
        public Builder initialLocale(@Nullable Locale locale) {
            this.initialLocale = locale;
            if (followSystemLocaleOverride == null) {
                this.followSystemLocale = (locale == null);
            }
            return this;
        }

        /// Explicitly controls whether the app tracks system display-locale updates.
        public Builder followSystemLocale(boolean followSystemLocale) {
            this.followSystemLocaleOverride = followSystemLocale;
            this.followSystemLocale = followSystemLocale;
            return this;
        }

        /// Overrides the locale-to-writing-mode resolver. Passing null restores the default resolver.
        public Builder writingModeResolver(@Nullable Function<Locale, WritingMode> resolver) {
            this.writingModeResolver = resolver == null ? DEFAULT_WRITING_MODE : resolver;
            return this;
        }

        /// Overrides the locale-to-text-direction resolver. Passing null restores the default resolver.
        public Builder textDirectionResolver(@Nullable Function<Locale, TextDirection> resolver) {
            this.textDirectionResolver = resolver == null ? DEFAULT_TEXT_DIRECTION : resolver;
            return this;
        }

        /// Enables or disables automated smoke mode.
        public Builder smoke(boolean smoke) {
            this.smoke = smoke;
            return this;
        }

        /// Sets an optional PNG output path for headless preview export.
        public Builder previewOutput(@Nullable Path previewOutput) {
            this.previewOutput = previewOutput;
            return this;
        }

        /// Registers an optional callback invoked during smoke verification after the initial commit.
        public Builder onSmoke(@Nullable Consumer<AppContext> onSmoke) {
            this.onSmoke = onSmoke;
            return this;
        }

        /// Registers an optional shutdown hook invoked after all application resources close.
        public Builder onShutdown(@Nullable Runnable onShutdown) {
            this.onShutdown = onShutdown;
            return this;
        }

        /// Parses standard CLI flags (`--platform`, `--backend`, `--theme`, `--locale`, `--web-host`, `--web-port`,
        /// `--web-mode`, `--web-no-auth`, `--web-allowed-origins`, `--smoke`, `--preview`).
        public Builder parseArgs(String @Unmodifiable [] args) {
            Objects.requireNonNull(args, "args");
            for (String arg : args) {
                if (arg.startsWith("--platform=")) {
                    platform(arg.substring(11));
                } else if (arg.startsWith("--backend=")) {
                    backend(arg.substring(10));
                } else if (arg.startsWith("--theme=")) {
                    String value = arg.substring(8).strip().toLowerCase(Locale.ROOT);
                    themeMode(switch (value) {
                        case "system" -> AppThemeMode.SYSTEM;
                        case "light" -> AppThemeMode.LIGHT;
                        case "dark" -> AppThemeMode.DARK;
                        case "high-contrast" -> AppThemeMode.HIGH_CONTRAST;
                        default -> throw new IllegalArgumentException(
                                "Expected --theme=system|light|dark|high-contrast, got: " + value);
                    });
                } else if (arg.startsWith("--locale=")) {
                    String value = arg.substring(9).strip();
                    if (value.isEmpty() || value.equalsIgnoreCase("system")) {
                        this.initialLocale = null;
                        this.followSystemLocaleOverride = null;
                        this.followSystemLocale = true;
                    } else {
                        this.initialLocale = Locale.forLanguageTag(value);
                        this.followSystemLocaleOverride = null;
                        this.followSystemLocale = false;
                    }
                } else if (arg.startsWith("--web-port=")) {
                    String portText = arg.substring(11).strip();
                    int port;
                    try {
                        port = Integer.parseInt(portText);
                    } catch (NumberFormatException ex) {
                        throw new IllegalArgumentException("Invalid --web-port value: " + portText, ex);
                    }
                    if (port < 0 || port > 65535) {
                        throw new IllegalArgumentException("--web-port must be in 0..65535, got: " + port);
                    }
                    webOption("web.port", Integer.toString(port));
                } else if (arg.startsWith("--web-host=")) {
                    webOption("web.host", arg.substring(11));
                } else if (arg.startsWith("--web-mode=")) {
                    String mode = arg.substring(11).strip().toLowerCase(Locale.ROOT);
                    if (!Set.of("auto", "webgpu", "webgl2", "raster").contains(mode)) {
                        throw new IllegalArgumentException(
                                "Expected --web-mode=auto|webgpu|webgl2|raster, got: " + mode);
                    }
                    webOption("web.mode", mode);
                } else if (arg.equals("--web-no-auth")) {
                    webOption("web.requireAuth", "false");
                } else if (arg.startsWith("--web-allowed-origins=")) {
                    webOption("web.allowedOrigins", arg.substring(22));
                } else if (arg.startsWith("--web-")) {
                    throw new IllegalArgumentException("Unknown web option: " + arg);
                } else if (arg.equals("--smoke")) {
                    smoke(true);
                } else if (arg.startsWith("--preview=")) {
                    String path = arg.substring(10);
                    if (path.isBlank()) {
                        throw new IllegalArgumentException("--preview path must not be blank");
                    }
                    previewOutput(Path.of(path));
                } else {
                    throw new IllegalArgumentException("Unknown option: " + arg);
                }
            }
            return this;
        }

        /// Builds an immutable {@link AppLaunchConfig} snapshot.
        public AppLaunchConfig build() {
            return new AppLaunchConfig(this);
        }
    }
}
