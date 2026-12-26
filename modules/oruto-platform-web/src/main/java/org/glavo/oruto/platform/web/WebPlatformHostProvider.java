package org.glavo.oruto.platform.web;

import org.glavo.oruto.spi.host.PlatformHostKind;
import org.glavo.oruto.spi.host.PlatformHostProvider;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Discovers the raster backend without opening a socket until creation.
@NotNullByDefault
@SuppressWarnings("exports")
public final class WebPlatformHostProvider implements PlatformHostProvider {
    /// Stateless service entry.
    public WebPlatformHostProvider() {}

    /// Stable browser backend identifier.
    @Override public String id() { return "web"; }

    /// Browser presentation.
    @Override public PlatformHostKind kind() { return PlatformHostKind.WEB; }

    /// Default within the web provider family.
    @Override public int priority() { return 10; }

    /// No display server is needed.
    @Override public boolean isAvailable() { return true; }

    /// Parses web options. Invalid boolean values never disable authentication.
    @Override public WebPlatformHost create(@Unmodifiable Map<String, String> options) {
        String mode = options.getOrDefault("web.mode", "auto");
        var config = WebServerConfig.builder();
        switch (mode) {
            case "auto" -> config.webGpuEnabled(true).webGl2Enabled(true);
            case "webgpu" -> config.webGpuEnabled(true).webGl2Enabled(false);
            case "webgl2" -> config.webGpuEnabled(false).webGl2Enabled(true);
            case "raster" -> config.webGpuEnabled(false).webGl2Enabled(false);
            default -> throw new IllegalArgumentException("Unsupported web.mode: " + mode);
        }
        @Nullable String path = options.get("web.unixSocket");
        if (path != null) config.listenAddress(new WebListenAddress.UnixDomain(Path.of(path), true));
        else {
            try {
                var address = InetAddress.getByName(options.getOrDefault("web.host", "127.0.0.1"));
                int port = Integer.parseInt(options.getOrDefault("web.port", "0"));
                config.listenAddress(new WebListenAddress.Tcp(address, port));
            } catch (UnknownHostException ex) {
                throw new IllegalArgumentException("Invalid web.host", ex);
            }
        }
        var auth = options.getOrDefault("web.requireAuth", "true");
        if (!auth.equals("true") && !auth.equals("false")) throw new IllegalArgumentException("Invalid web.requireAuth");
        config.requireAuthToken(Boolean.parseBoolean(auth));
        if (options.containsKey("web.authToken")) config.authToken(options.get("web.authToken"));
        config.allowedOrigins(java.util.Arrays.stream(options.getOrDefault("web.allowedOrigins", "").split(","))
                .map(String::strip).filter(s -> !s.isEmpty()).collect(Collectors.toUnmodifiableSet()));
        return new WebPlatformHost(config.build());
    }
}
