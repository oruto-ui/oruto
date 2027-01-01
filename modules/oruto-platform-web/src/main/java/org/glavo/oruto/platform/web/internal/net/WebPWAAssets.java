package org.glavo.oruto.platform.web.internal.net;

import org.glavo.oruto.platform.web.WebMirrorRole;
import org.glavo.oruto.platform.web.WebPWAConfig;
import org.glavo.oruto.platform.web.internal.protocol.JSONCodec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.glavo.oruto.platform.web.internal.net.WebServer.error;
import static org.glavo.oruto.platform.web.internal.net.WebServer.send;

/// Public shell resources and optional installable web app metadata.
@NotNullByDefault
final class WebPWAAssets {
    /// Pre-serialized Web App Manifest payload, or null when PWA support is disabled.
    private final byte @Nullable @Unmodifiable [] manifestJson;
    /// Precomputed public PNG icons keyed by request path.
    private final @Unmodifiable Map<String, byte @Unmodifiable []> pwaIcons;
    /// Whether `/sw.js` is served for the installable shell.
    private final boolean pwaServiceWorkerEnabled;
    /// Pre-escaped metadata tags injected into `/index.html` when PWA support is enabled.
    private final @Nullable String pwaHeadTags;

    /// Optional public ICO asset shared by the browser shell and its tabs.
    private volatile byte @Nullable @Unmodifiable [] favicon;

    /// Copies the icon before publishing it to HTTP readers.
    void setFavicon(byte[] ico) {
        if (ico.length == 0) throw new IllegalArgumentException("Empty favicon");
        favicon = ico.clone();
    }

    /// Prepares immutable manifest, icon and head content for this listener.
    WebPWAAssets(@Nullable WebPWAConfig pwa) {
        if (pwa == null) {
            manifestJson = null;
            pwaIcons = Map.of();
            pwaServiceWorkerEnabled = false;
            pwaHeadTags = null;
        } else {
            var iconMap = new LinkedHashMap<String, byte @Unmodifiable []>();
            var manifestIcons = new ArrayList<Map<String, String>>(pwa.icons().size());
            for (var icon : pwa.icons()) {
                String iconPath = (icon.maskable() ? "/pwa-icon-maskable-" : "/pwa-icon-") + icon.size() + ".png";
                iconMap.put(iconPath, icon.pngBytes());
                var entry = new LinkedHashMap<String, String>();
                entry.put("src", iconPath);
                entry.put("sizes", icon.size() + "x" + icon.size());
                entry.put("type", "image/png");
                entry.put("purpose", icon.maskable() ? "maskable" : "any");
                manifestIcons.add(entry);
            }
            pwaIcons = Collections.unmodifiableMap(iconMap);
            var manifest = new LinkedHashMap<String, Object>();
            manifest.put("id", "/");
            manifest.put("name", pwa.name());
            manifest.put("short_name", pwa.shortName());
            if (pwa.description() != null) manifest.put("description", pwa.description());
            manifest.put("start_url", "/");
            manifest.put("scope", "/");
            manifest.put("display", pwa.display());
            manifest.put("theme_color", pwa.themeColor());
            manifest.put("background_color", pwa.backgroundColor());
            manifest.put("icons", manifestIcons);
            manifestJson = JSONCodec.stringify(manifest).getBytes(UTF_8);
            pwaServiceWorkerEnabled = pwa.serviceWorkerEnabled();
            var head = new StringBuilder();
            head.append("<link rel='manifest' href='/manifest.webmanifest'>");
            head.append("<meta name='theme-color' content='").append(escapeHTMLAttr(pwa.themeColor())).append("'>");
            if (pwaIcons.containsKey("/pwa-icon-180.png")) {
                head.append("<link rel='apple-touch-icon' href='/pwa-icon-180.png'>");
            } else if (pwaIcons.containsKey("/pwa-icon-192.png")) {
                head.append("<link rel='apple-touch-icon' href='/pwa-icon-192.png'>");
            }
            pwaHeadTags = head.toString();
        }
    }

    /// Handles public asset routes, including disabled or missing assets.
    boolean serve(ByteTransport peer, String route) throws IOException {
        if (route.equals("/favicon.ico")) {
            byte @Nullable @Unmodifiable [] icon = favicon;
            if (icon == null) { error(peer, "404 Not Found"); return true; }
            send(peer, "HTTP/1.1 200 OK\r\nContent-Length: " + icon.length + "\r\nContent-Type: image/x-icon\r\n"
                    + "Cache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n");
            peer.write(icon, 0, icon.length);
            return true;
        }
        if (route.equals("/manifest.webmanifest")) {
            if (manifestJson == null) { error(peer, "404 Not Found"); return true; }
            send(peer, "HTTP/1.1 200 OK\r\nContent-Length: " + manifestJson.length
                    + "\r\nContent-Type: application/manifest+json; charset=utf-8\r\n"
                    + "Cache-Control: no-cache\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n");
            peer.write(manifestJson, 0, manifestJson.length);
            return true;
        }
        if (route.startsWith("/pwa-icon-") && route.endsWith(".png")) {
            byte @Nullable @Unmodifiable [] icon = pwaIcons.get(route);
            if (icon == null) { error(peer, "404 Not Found"); return true; }
            send(peer, "HTTP/1.1 200 OK\r\nContent-Length: " + icon.length + "\r\nContent-Type: image/png\r\n"
                    + "Cache-Control: no-cache\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n");
            peer.write(icon, 0, icon.length);
            return true;
        }
        if (route.equals("/sw.js")) {
            if (!pwaServiceWorkerEnabled) { error(peer, "404 Not Found"); return true; }
            try (var resource = WebPWAAssets.class.getResourceAsStream("/org/glavo/oruto/platform/web/client/sw.js")) {
                if (resource == null) { error(peer, "404 Not Found"); return true; }
                var body = resource.readAllBytes();
                send(peer, "HTTP/1.1 200 OK\r\nContent-Length: " + body.length
                        + "\r\nContent-Type: text/javascript; charset=utf-8\r\n"
                        + "Cache-Control: no-cache\r\nService-Worker-Allowed: /\r\n"
                        + "X-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n");
                peer.write(body, 0, body.length);
            }
            return true;
        }
        return false;
    }

    /// Adds the requested mirror role and optional metadata to the shell.
    byte[] decorateIndex(byte[] body, @Nullable WebMirrorRole role) {
        if (role == null && favicon == null && pwaHeadTags == null) return body;
        String page = new String(body, UTF_8);
        if (role != null) {
            String mode = role == WebMirrorRole.INTERACTIVE ? "control" : "observe";
            page = page.replace("<body>", "<body data-role='" + mode + "'>");
        }
        var head = new StringBuilder();
        if (favicon != null) head.append("<link rel='icon' type='image/x-icon' href='/favicon.ico'>");
        if (pwaHeadTags != null) head.append(pwaHeadTags);
        if (!head.isEmpty()) page = page.replace("</head>", head + "</head>");
        return page.getBytes(UTF_8);
    }

    /// Escapes HTML attribute characters in injected head metadata.
    private static String escapeHTMLAttr(String value) {
        var out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '\'' -> out.append("&#39;");
                case '"' -> out.append("&quot;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
