package org.glavo.oruto.example.gallery;

import org.glavo.oruto.platform.web.WebListenAddress;
import org.glavo.oruto.platform.web.WebMirrorConfig;
import org.glavo.oruto.platform.web.WebServerConfig;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import org.glavo.oruto.spi.surface.RemoteGPUCapability;
import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.gpu.GPUBackendProvider;
import org.glavo.oruto.spi.host.PlatformHostKind;
import org.glavo.oruto.spi.host.PlatformHostProvider;
import org.glavo.oruto.spi.host.RemoteEndpointCapability;
import org.glavo.oruto.terminal.TerminalSession;
import org.glavo.oruto.terminal.spi.TerminalPTYConfig;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Showcase launcher. Only auto mode may fall back from native to browser presentation.
@NotNullByDefault
public final class OrutoGalleryMain {
    /// Opts into shell access outside the authenticated loopback default.
    private static final String LOCAL_TERMINAL = "--enable-local-terminal";

    /// Web and mirror listeners share the same shell policy. Mirrors always authenticate their viewers.
    /// With neither listener, the desktop window is local.
    public static boolean localTerminalEnabled(@Nullable WebServerConfig web, @Nullable WebMirrorConfig mirror,
                                               boolean explicit) {
        if (explicit) return true;
        return (web == null || web.requireAuthToken() && isLoopback(web.listenAddress()))
                && (mirror == null || isLoopback(mirror.listenAddress()));
    }

    /// Checks the resolved bind address without looking up the hostname again.
    private static boolean isLoopback(WebListenAddress address) {
        return address instanceof WebListenAddress.Tcp tcp && tcp.bindAddress().isLoopbackAddress();
    }

    /// Offers an explicit launch action only when the optional desktop provider is available.
    static @Nullable TerminalPage.Launcher nativeShell(@Nullable WebServerConfig web, @Nullable WebMirrorConfig mirror,
                                                       boolean explicit) {
        if (!localTerminalEnabled(web, mirror, explicit)) return null;
        if (!TerminalSession.isPTYAvailable()) {
            if (explicit) throw new UnsupportedOperationException("Local terminal requested but no PTY provider is available");
            return null;
        }
        if (web != null || mirror != null) {
            System.err.println("Local terminal enabled. Anyone with input access can run commands as the host user.");
        }
        return () -> TerminalSession.spawnPTY(new TerminalPTYConfig());
    }

    /// Applies a desktop library preference only after successful client initialization.
    static MediaPage.Probe probeMPV(String path) {
        try {
            @Nullable Path selected = path.isBlank() ? null : Path.of(path.strip());
            var result = org.glavo.oruto.media.mpv.MPVMediaBackendProvider.probe(selected);
            if (!result.isOk()) return new MediaPage.Probe(false, result.status() + " · " + result.message());
            org.glavo.oruto.media.mpv.MPVMediaBackendProvider.configuredLibraryPath(selected);
            return new MediaPage.Probe(true, "OK · libmpv " + result.clientAPIVersionString() + " · "
                    + result.mpvVersion() + " · FFmpeg " + result.ffmpegVersion());
        } catch (IllegalArgumentException ex) {
            return new MediaPage.Probe(false, ex.toString());
        }
    }

    /// Command-line usage for the packaged JAR and native launcher.
    private static final String HELP = """
            Usage: oruto-gallery [options]
                   java -jar oruto-gallery-all.jar [options]

            With no options, open the gallery on the native desktop if available,
            otherwise serve it in a browser.

            General:
              --help                           Print this help and exit.
              --platform=<name>                auto (default), native-only, win32, macos,
                                               xdg, sdl3, kms, web, or headless (for PDF export).
              --xdg-backend=<name>             auto (default), wayland, or x11.
              --backend=<name>                 auto (default), cpu, d3d11, vulkan, metal,
                                               opengl, or gles.
              --devtools                       Open developer tools on startup.
              --smoke                          Run a smoke test and exit.

            Browser:
              --web-mode=<mode>                auto (default), webgpu, webgl2, or raster.
              --web-host=<host>                Bind address (default 127.0.0.1).
              --web-port=<port>                TCP port (default 0 for an available port).
              --web-unix-socket=<path>         Listen on a Unix socket instead of TCP.
              --web-allowed-origins=<list>     Comma-separated allowed origins.
              --web-no-auth                    Disable token authentication.
              --enable-local-terminal          Allow the host shell on other Web or mirror listeners.
                                               Authenticated loopback TCP enables it by default.
                                               Anyone with input access can run commands as the host user.

            Native window mirroring:
              --mirror-web[=mode]              Stream to a browser in interactive (default)
                                               or observe mode.
              --mirror-host=<ip>               Bind address (default 127.0.0.1).
              --mirror-port=<port>             TCP port (default 0 for an available port).
              --mirror-allowed-origins=<list>  Comma-separated allowed origins.

            Gallery export:
              --preview=<file>                 Save a PNG preview and exit.
              --export-pdf=<file>              Save a PDF and exit. Use --platform=headless
                                               to export without a display.
              --preview-page=<index>           Zero-based gallery room (0 Overview, 1 Controls & Forms,
                                               2 Typography & i18n, 3 Data & Editing, 4 Graphics & Motion,
                                               5 Hybrid & Platform, 6 Widget Catalog).
              --preview-tab=<index>            Zero-based sub-tab inside the preview room (default 0).
              --preview-size=<width>x<height>  Window size in logical pixels for previews (default 1240x820).
              --preview-theme=<theme>          light, dark, or high-contrast.
              --preview-font=<family>          UI font family for the export.

            Windowless animation (choose one output):
              --export-frames=<dir>            Write numbered PNG frames.
              --spout-sender=<name>            Stream via Spout2 (64-bit Windows).
              --export-size=<width>x<height>   Frame size in pixels (default 640x360).
              --export-count=<count>           PNG frame count (default 3). Spout2 streams
                                               continuously unless --smoke is set.
              --transparent                    Use a transparent background.
            """;

    /// Entry point only.
    private OrutoGalleryMain() {}

    /// Chooses a provider without opening any endpoint.
    public static PlatformHostProvider selectPlatform(String id, List<PlatformHostProvider> providers) {
        boolean auto = id.equals("auto");
        boolean nativeOnly = id.equals("native-only");
        var available = providers.stream()
                .filter(p -> auto || (nativeOnly ? p.kind() == PlatformHostKind.NATIVE : p.id().equals(id)))
                .filter(PlatformHostProvider::isAvailable)
                .sorted(Comparator.comparingInt(PlatformHostProvider::priority).reversed()).toList();
        if (!auto && !available.isEmpty()) return available.getFirst();
        if (auto) {
            for (var kind : List.of(PlatformHostKind.NATIVE, PlatformHostKind.WEB)) {
                for (var p : available) if (p.kind() == kind) return p;
            }
        }
        throw new IllegalStateException("No available platform for " + id + " in the current OS session");
    }

    /// Maps only explicitly supported browser arguments to host settings.
    public static @Unmodifiable Map<String, String> webOptions(String @Unmodifiable [] args) {
        var options = new HashMap<>(Map.of("web.host", "127.0.0.1", "web.port", "0", "web.requireAuth", "true"));
        for (String arg : args) {
            if (arg.equals("--web-no-auth")) options.put("web.requireAuth", "false");
            else if (arg.startsWith("--web-mode=")) {
                String mode = arg.substring(11);
                if (!List.of("auto", "webgpu", "webgl2", "raster").contains(mode)) {
                    throw new IllegalArgumentException("Expected --web-mode=auto|webgpu|webgl2|raster");
                }
                options.put("web.mode", mode);
            }
            else if (arg.startsWith("--web-host=")) options.put("web.host", arg.substring(11));
            else if (arg.startsWith("--web-port=")) options.put("web.port", arg.substring(11));
            else if (arg.startsWith("--web-unix-socket=")) options.put("web.unixSocket", arg.substring(18));
            else if (arg.startsWith("--web-allowed-origins=")) options.put("web.allowedOrigins", arg.substring(22));
            else if (arg.startsWith("--web-")) throw new IllegalArgumentException("Unknown option " + arg);
        }
        return Map.copyOf(options);
    }

    /// Lists compatible providers in automatic selection order without opening devices.
    public static @Unmodifiable List<BackendOption> availableBackends(boolean nativeSurface,
                                                                     @Nullable RemoteGPUCapability remote) {
        return availableBackends(nativeSurface, remote, "auto");
    }

    /// Lists compatible providers, seeding the initial browser GPU option according to `webMode`.
    public static @Unmodifiable List<BackendOption> availableBackends(boolean nativeSurface,
                                                                     @Nullable RemoteGPUCapability remote,
                                                                     String webMode) {
        return backends(nativeSurface ? NativeSurfaceKind.UNKNOWN : null, remote, webMode);
    }

    /// Lists compatible drivers for a borrowed native handle.
    static @Unmodifiable List<BackendOption> availableBackends(@Nullable NativeHandleCapability handles,
                                                              @Nullable RemoteGPUCapability remote, String webMode) {
        return backends(handles == null ? null : handles.nativeSurfaceKind(), remote, webMode);
    }

    /// Filters native drivers by their presentation support, expanding multi-GPU backends per adapter.
    private static @Unmodifiable List<BackendOption> backends(@Nullable NativeSurfaceKind kind,
                                                              @Nullable RemoteGPUCapability remote, String webMode) {
        if (remote != null) {
            String initialGpu = webMode.equals("webgl2") ? "webgl2" : "webgpu";
            return List.of(BackendOption.of(initialGpu), BackendOption.of("raster"));
        }
        var options = new java.util.ArrayList<BackendOption>();
        if (kind != null) {
            ServiceLoader.load(GPUBackendProvider.class).stream().map(ServiceLoader.Provider::get)
                    .filter(p -> p.isAvailable(kind))
                    .sorted(Comparator.comparingInt(GPUBackendProvider::priority).reversed())
                    .forEach(provider -> {
                        var adapters = provider.enumerateAdapters(kind);
                        if (adapters.size() > 1) {
                            for (var adapter : adapters) {
                                options.add(BackendOption.ofAdapter(adapter));
                            }
                        } else if (adapters.size() == 1) {
                            options.add(BackendOption.of(provider.id(), adapters.getFirst(), false));
                        } else {
                            options.add(BackendOption.of(provider.id()));
                        }
                    });
        }
        options.add(BackendOption.of("cpu"));
        return List.copyOf(options);
    }

    /// Finds a driver only when a native swapchain can be created.
    static @Nullable GPUBackend gpu(String backend, @Nullable NativeHandleCapability handles) {
        return gpu(backend, -1, handles);
    }

    /// Finds a driver pinned to {@code adapterIndex} (or default when negative).
    static @Nullable GPUBackend gpu(String backend, int adapterIndex, @Nullable NativeHandleCapability handles) {
        if (backend.equals("cpu")) return null;
        boolean auto = backend.equals("auto");
        if (handles != null) {
            var provider = ServiceLoader.load(GPUBackendProvider.class).stream().map(ServiceLoader.Provider::get)
                    .filter(p -> auto || p.id().equals(backend)).filter(p -> p.isAvailable(handles.nativeSurfaceKind()))
                    .max(Comparator.comparingInt(GPUBackendProvider::priority));
            if (provider.isPresent()) {
                return adapterIndex >= 0 ? provider.get().create(adapterIndex) : provider.get().create();
            }
        }
        if (!auto) throw new IllegalStateException("Unavailable renderer for this surface: " + backend);
        return null;
    }

    /// Prints help before processing other options, or launches the requested demo.
    public static void main(String @Unmodifiable [] args) throws IOException {
        if (Arrays.asList(args).contains("--help")) {
            System.out.print(HELP);
            return;
        }
        if (HeadlessOutputRunner.run(args)) return;
        String platform = "auto", backend = "auto", webMode = "auto", xdgBackend = "auto";
        @Nullable Path preview = null;
        @Nullable Path exportPDF = null;
        int previewPage = 0;
        int previewTab = 0;
        int previewWidth = 1240;
        int previewHeight = 820;
        @Nullable org.glavo.oruto.theme.ThemeAppearance previewTheme = null;
        @Nullable String previewFont = null;
        boolean smoke = false, devtools = false, enableLocalTerminal = false;
        boolean mirror = false, interactive = false;
        String mirrorHost = "127.0.0.1";
        int mirrorPort = 0;
        Set<String> mirrorAllowedOrigins = Set.of();
        for (String arg : args) {
            if (arg.startsWith("--platform=")) platform = arg.substring(11);
            else if (arg.startsWith("--xdg-backend=")) xdgBackend = arg.substring(14);
            else if (arg.startsWith("--backend=")) backend = arg.substring(10);
            else if (arg.startsWith("--web-mode=")) webMode = arg.substring(11);
            else if (arg.startsWith("--preview=")) preview = Path.of(arg.substring(10));
            else if (arg.startsWith("--export-pdf=")) exportPDF = Path.of(arg.substring(13));
            else if (arg.startsWith("--preview-page=")) previewPage = Integer.parseInt(arg.substring(15));
            else if (arg.startsWith("--preview-tab=")) previewTab = Integer.parseInt(arg.substring(14));
            else if (arg.startsWith("--preview-size=")) {
                String spec = arg.substring(15);
                int sep = spec.indexOf('x');
                if (sep <= 0 || sep >= spec.length() - 1) {
                    throw new IllegalArgumentException("Expected --preview-size=<width>x<height>");
                }
                previewWidth = Integer.parseInt(spec.substring(0, sep));
                previewHeight = Integer.parseInt(spec.substring(sep + 1));
            }
            else if (arg.startsWith("--preview-font=")) previewFont = arg.substring(15);
            else if (arg.startsWith("--preview-theme=")) {
                previewTheme = switch (arg.substring(16)) {
                    case "light" -> org.glavo.oruto.theme.ThemeAppearance.LIGHT;
                    case "dark" -> org.glavo.oruto.theme.ThemeAppearance.DARK;
                    case "high-contrast" -> org.glavo.oruto.theme.ThemeAppearance.HIGH_CONTRAST;
                    default -> throw new IllegalArgumentException("Expected --preview-theme=light|dark|high-contrast");
                };
            }
            else if (arg.equals("--mirror-web") || arg.equals("--mirror-web=interactive") || arg.equals("--mirror-web=observe")) {
                mirror = true;
                interactive = !arg.endsWith("=observe");
            }
            else if (arg.startsWith("--mirror-port=")) mirrorPort = Integer.parseInt(arg.substring(14));
            else if (arg.startsWith("--mirror-host=")) mirrorHost = arg.substring(14);
            else if (arg.startsWith("--mirror-allowed-origins=")) {
                mirrorAllowedOrigins = Arrays.stream(arg.substring(25).split(","))
                        .map(String::strip).filter(s -> !s.isEmpty())
                        .collect(Collectors.toUnmodifiableSet());
            }
            else if (arg.equals("--smoke")) smoke = true;
            else if (arg.equals("--devtools")) devtools = true;
            else if (arg.equals(LOCAL_TERMINAL)) enableLocalTerminal = true;
            else if (!arg.startsWith("--web-")) throw new IllegalArgumentException("Unknown option " + arg);
        }
        if (platform.equals("headless") && (exportPDF != null || preview != null)) {
            try (var host = new org.glavo.oruto.core.host.VirtualOutputHost()) {
                OrutoShowcase.show(host, preview, exportPDF, previewPage, previewTab, previewWidth, previewHeight,
                        previewTheme, previewFont, "cpu", webMode, false, false, null, false);
            }
            return;
        }
        if (smoke && platform.equals("headless") && (Boolean.getBoolean("oruto.switchSmoke") || isI18nSmoke())) {
            try (var host = new org.glavo.oruto.core.host.VirtualOutputHost()) {
                OrutoShowcase.show(host, null, "cpu", webMode, true, false, null);
            }
            return;
        }
        if (smoke && ((backend.equals("vulkan") && Boolean.getBoolean("oruto.demo.optionalVulkan"))
                || (backend.equals("opengl") && Boolean.getBoolean("oruto.demo.optionalOpenGl")))) {
            String requested = backend;
            var driver = ServiceLoader.load(GPUBackendProvider.class).stream().map(ServiceLoader.Provider::get)
                    .filter(p -> p.id().equals(requested)).findFirst().orElseThrow();
            if (!driver.isAvailable()) {
                System.out.println("Skipping " + requested + " smoke: no available device.");
                return;
            }
        }
        var provider = selectPlatform(platform, ServiceLoader.load(PlatformHostProvider.class).stream()
                .map(ServiceLoader.Provider::get).toList());
        if (mirror && (provider.kind() == PlatformHostKind.WEB || preview != null || exportPDF != null))
            throw new IllegalArgumentException("Mirroring requires a native desktop window");
        @Nullable var mirrorConfig = mirror ? buildMirrorConfig(mirrorHost, mirrorPort, interactive,
                mirrorAllowedOrigins, webMode) : null;
        var options = webOptions(args);
        if (platform.equals("auto") && provider.kind() == PlatformHostKind.WEB) {
            System.out.println("No native desktop available in this session. Falling back to the browser.");
        }
        if (provider.kind() == PlatformHostKind.WEB && (backend.equals("cpu") || webMode.equals("raster"))) {
            var software = new HashMap<>(options);
            software.put("web.mode", "raster");
            options = Map.copyOf(software);
        }
        var settings = provider.kind() == PlatformHostKind.WEB ? options
                : provider.id().equals("xdg") ? Map.of("xdg.backend", xdgBackend) : Map.<String, String>of();
        try (var host = provider.create(settings)) {
            @Nullable var endpoint = host.queryCapability(RemoteEndpointCapability.class);
            if (endpoint != null) {
                if (endpoint.endpointURI() != null) System.out.println("Open " + endpoint.endpointURI());
                else System.out.println("Unix socket: " + endpoint.unixSocketPath());
            }
            OrutoShowcase.show(host, preview, exportPDF, previewPage, previewTab, previewWidth, previewHeight,
                    previewTheme, previewFont, backend, webMode, smoke, devtools, mirrorConfig, enableLocalTerminal);
        }
        if (smoke) System.out.println("Oruto demo smoke OK (" + provider.id() + ", " + backend + ")");
    }

    /// Returns whether `-Doruto.i18nSmoke` enables automatic or full-round-trip locale verification.
    static boolean isI18nSmoke() {
        String mode = System.getProperty("oruto.i18nSmoke", "");
        return !mode.isEmpty() && !"false".equalsIgnoreCase(mode);
    }

    /// Builds mirror server configuration preserving optional explicit origin restrictions and web GPU mode.
    private static WebMirrorConfig buildMirrorConfig(
            String host, int port, boolean interactive, Set<String> allowedOrigins, String webMode) {
        boolean allowWebGpu = webMode.equals("auto") || webMode.equals("webgpu");
        boolean allowWebGl2 = webMode.equals("auto") || webMode.equals("webgl2");
        var builder = WebMirrorConfig.builder()
                .listenAddress(new WebListenAddress.Tcp(InetAddress.ofLiteral(host), port))
                .allowInteractive(interactive)
                .webGPUEnabled(allowWebGpu)
                .webGL2Enabled(allowWebGl2);
        if (!allowedOrigins.isEmpty()) builder.allowedOrigins(allowedOrigins);
        return builder.build();
    }
}
