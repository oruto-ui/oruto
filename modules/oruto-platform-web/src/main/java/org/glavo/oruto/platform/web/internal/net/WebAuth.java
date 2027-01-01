package org.glavo.oruto.platform.web.internal.net;

import org.glavo.oruto.platform.web.WebListenAddress;
import org.glavo.oruto.platform.web.WebMirrorConfig;
import org.glavo.oruto.platform.web.WebMirrorRole;
import org.glavo.oruto.platform.web.WebServerConfig;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.Objects;

import static java.nio.charset.StandardCharsets.UTF_8;

/// Listener-scoped browser sessions, mirror roles and WebSocket origin checks.
@NotNullByDefault
final class WebAuth {
    /// Provides the bound origin and port, including ephemeral ports.
    private final WebServer server;
    /// Fixed token and origin policy.
    private final WebServerConfig config;
    /// Additional role policy for native mirroring.
    private final @Nullable WebMirrorConfig mirror;
    /// Separate from navigation tokens, unique to this server lifetime.
    private final @Nullable String observerSession, controllerSession;

    /// Creates independent session credentials for each enabled mirror role.
    WebAuth(WebServer server, WebServerConfig config, @Nullable WebMirrorConfig mirror) {
        this.server = server;
        this.config = config;
        this.mirror = mirror;
        observerSession = mirror == null ? null : sessionSecret();
        controllerSession = mirror == null || !mirror.allowInteractive() ? null : sessionSecret();
    }

    /// Whether requests use mirror roles instead of the ordinary session token.
    boolean mirroring() {
        return mirror != null;
    }

    /// Selects the role for a WebSocket or shell request, rejecting invalid credentials.
    @Nullable WebMirrorRole authenticate(String query, Map<String, String> headers) {
        if (mirror != null) return authenticateMirror(query, headers);
        return sessionAuthenticated(query, headers) ? WebMirrorRole.INTERACTIVE : null;
    }

    /// Returns the session header for an authenticated shell request.
    String sessionCookie(WebMirrorRole role) {
        String cookie = "";
        if (mirror != null) {
            boolean control = role == WebMirrorRole.INTERACTIVE;
            cookie = "Set-Cookie: " + cookiePrefix(control) + (control ? controllerSession : observerSession)
                    + "; HttpOnly; SameSite=Strict; Path=/\r\n";
        } else if (config.requireAuthToken()) {
            cookie = "Set-Cookie: oruto_session=" + config.authToken() + "; HttpOnly; SameSite=Strict; Path=/\r\n";
        }
        return cookie;
    }

    /// Creates a session credential independent of other listeners on the same host.
    private static String sessionSecret() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /// Only HTTP(S) origins on the listener or an explicit allowlist are trusted.
    boolean allowed(String host, String origin) {
        @Nullable var baseUri = server.baseURI();
        if (!origin.startsWith("http://") && !origin.startsWith("https://")) return false;
        if (config.allowedOrigins().contains(origin)) return true;
        if (baseUri == null) return config.allowedOrigins().isEmpty()
                && (origin.equalsIgnoreCase("http://" + host) || origin.equalsIgnoreCase("https://" + host));
        if (origin.equalsIgnoreCase("http://" + baseUri.getRawAuthority())) return true;
        if (config.listenAddress() instanceof WebListenAddress.Tcp tcp) {
            if (tcp.bindAddress().isLoopbackAddress()) {
                return origin.equalsIgnoreCase("http://localhost:" + server.port())
                        || origin.equalsIgnoreCase("http://127.0.0.1:" + server.port())
                        || origin.equalsIgnoreCase("http://[::1]:" + server.port());
            }
            if (tcp.bindAddress().isAnyLocalAddress()) {
                return config.allowedOrigins().isEmpty()
                        && (origin.equalsIgnoreCase("http://" + host) || origin.equalsIgnoreCase("https://" + host));
            }
        }
        return false;
    }

    /// Cookies are shared across TCP ports by the browser.
    private String cookiePrefix(boolean control) {
        return "oruto_" + (control ? "control_" : "observe_") + Math.max(0, server.port()) + "=";
    }

    /// Explicit credentials take precedence over cookies from other tabs.
    private @Nullable WebMirrorRole authenticateMirror(String query, Map<String, String> headers) {
        var settings = Objects.requireNonNull(mirror);
        byte[] observe = settings.observeToken().getBytes(UTF_8);
        byte[] control = Objects.requireNonNullElse(settings.controlToken(), "").getBytes(UTF_8);
        boolean read = false, write = false;
        for (String part : query.split("&")) {
            if (part.startsWith("token=")) {
                byte[] token = part.substring(6).getBytes(UTF_8);
                boolean viewer = MessageDigest.isEqual(observe, token);
                boolean operator = MessageDigest.isEqual(control, token);
                if (viewer) return WebMirrorRole.OBSERVE_ONLY;
                return operator && settings.allowInteractive() ? WebMirrorRole.INTERACTIVE : null;
            }
        }
        String observer = cookiePrefix(false), controller = cookiePrefix(true);
        for (String pair : headers.getOrDefault("cookie", "").split(";")) {
            String cookie = pair.trim();
            if (cookie.startsWith(observer))
                read |= MessageDigest.isEqual(Objects.requireNonNull(observerSession).getBytes(UTF_8),
                        cookie.substring(observer.length()).getBytes(UTF_8));
            if (controllerSession != null && cookie.startsWith(controller))
                write |= MessageDigest.isEqual(controllerSession.getBytes(UTF_8),
                        cookie.substring(controller.length()).getBytes(UTF_8));
        }
        if (read && !hasQueryParam(query, "role=control")) return WebMirrorRole.OBSERVE_ONLY;
        return write && settings.allowInteractive() && !hasQueryParam(query, "role=observe") ? WebMirrorRole.INTERACTIVE : null;
    }

    /// Matches an exact key=value token in a raw query string.
    private static boolean hasQueryParam(String query, String expected) {
        for (String part : query.split("&")) {
            if (part.equals(expected)) return true;
        }
        return false;
    }

    /// Query and cookie credentials are compared without prefix-dependent timing.
    boolean sessionAuthenticated(String query, Map<String, String> headers) {
        if (!config.requireAuthToken()) return true;
        byte[] expected = Objects.requireNonNull(config.authToken()).getBytes(UTF_8);
        for (String param : query.split("&")) {
            if (param.startsWith("token=") && MessageDigest.isEqual(expected, param.substring(6).getBytes(UTF_8))) {
                return true;
            }
        }
        String prefix = "oruto_session=";
        for (String cookie : headers.getOrDefault("cookie", "").split(";")) {
            cookie = cookie.trim();
            if (cookie.startsWith(prefix)
                    && MessageDigest.isEqual(expected, cookie.substring(prefix.length()).getBytes(UTF_8))) return true;
        }
        return false;
    }
}
