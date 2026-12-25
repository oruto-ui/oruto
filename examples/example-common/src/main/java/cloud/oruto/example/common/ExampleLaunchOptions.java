package cloud.oruto.example.common;

import cloud.oruto.spi.host.PlatformHostKind;
import cloud.oruto.spi.host.PlatformHostProvider;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Parsed command-line configuration shared across standalone Oruto example applications.
@NotNullByDefault
@SuppressWarnings("exports")
public record ExampleLaunchOptions(
        String platform,
        String backend,
        String theme,
        @Nullable String locale,
        @Nullable Path preview,
        boolean smoke,
        @Unmodifiable Map<String, String> webOptions) {

    /// Validates and freezes launch options.
    public ExampleLaunchOptions {
        webOptions = Map.copyOf(webOptions);
    }

    /// Parses standard `--platform`, `--backend`, `--theme`, `--locale`, `--preview`, `--smoke`, and `--web-*` flags.
    public static ExampleLaunchOptions parse(String @Unmodifiable [] args) {
        String platform = "auto";
        String backend = "auto";
        String theme = "system";
        @Nullable String locale = null;
        @Nullable Path preview = null;
        boolean smoke = false;
        var web = new HashMap<String, String>();
        web.put("web.host", "127.0.0.1");
        web.put("web.port", "0");
        web.put("web.requireAuth", "true");

        for (String arg : args) {
            if (arg.startsWith("--platform=")) {
                platform = arg.substring(11);
            } else if (arg.startsWith("--backend=")) {
                backend = arg.substring(10);
            } else if (arg.startsWith("--theme=")) {
                theme = arg.substring(8).toLowerCase(Locale.ROOT);
                if (!List.of("system", "light", "dark", "high-contrast").contains(theme)) {
                    throw new IllegalArgumentException("Expected --theme=system|light|dark|high-contrast");
                }
            } else if (arg.startsWith("--locale=")) {
                String value = arg.substring(9).strip();
                locale = value.isEmpty() ? null : value;
            } else if (arg.startsWith("--preview=")) {
                preview = Path.of(arg.substring(10));
            } else if (arg.equals("--smoke")) {
                smoke = true;
            } else if (arg.equals("--web-no-auth")) {
                web.put("web.requireAuth", "false");
            } else if (arg.startsWith("--web-host=")) {
                web.put("web.host", arg.substring(11));
            } else if (arg.startsWith("--web-port=")) {
                web.put("web.port", arg.substring(11));
            } else if (arg.startsWith("--web-allowed-origins=")) {
                web.put("web.allowedOrigins", arg.substring(22));
            } else if (arg.startsWith("--web-")) {
                throw new IllegalArgumentException("Unknown web option: " + arg);
            } else {
                throw new IllegalArgumentException("Unknown option: " + arg);
            }
        }
        return new ExampleLaunchOptions(platform, backend, theme, locale, preview, smoke, Map.copyOf(web));
    }

    /// Chooses the best matching provider, preferring native desktops over web when `id` is `auto`.
    public static PlatformHostProvider selectPlatform(String id, List<PlatformHostProvider> providers) {
        boolean auto = id.equals("auto");
        var available = providers.stream()
                .filter(p -> auto || p.id().equals(id))
                .filter(PlatformHostProvider::isAvailable)
                .sorted(Comparator.comparingInt(PlatformHostProvider::priority).reversed())
                .toList();
        if (!auto && !available.isEmpty()) return available.getFirst();
        if (auto) {
            for (var kind : List.of(PlatformHostKind.NATIVE, PlatformHostKind.WEB)) {
                for (var provider : available) {
                    if (provider.kind() == kind) return provider;
                }
            }
        }
        throw new IllegalStateException("No available platform for " + id + " in the current OS session");
    }
}
