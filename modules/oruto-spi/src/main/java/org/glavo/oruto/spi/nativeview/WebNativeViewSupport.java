package org.glavo.oruto.spi.nativeview;

import java.net.URI;
import java.util.Objects;
import org.glavo.oruto.base.geometry.IntRect;
import org.jetbrains.annotations.NotNullByDefault;

/// Shared iframe URL validation and CSS coordinate conversion helpers for browser-backed
/// {@link NativeViewHostCapability} implementations.
@NotNullByDefault
public final class WebNativeViewSupport {
    /// Rectangle scaled from physical pixels into CSS logical pixels.
    @NotNullByDefault
    public record LogicalRect(float x, float y, float width, float height) {}

    /// Clip insets (top, right, bottom, left) relative to a view's bounds in CSS logical pixels.
    @NotNullByDefault
    public record ClipInsets(float top, float right, float bottom, float left) {}

    /// Static helpers only.
    private WebNativeViewSupport() {}

    /// Validates that an iframe navigation target is {@code about:blank} or an {@code http}/{@code https} URL with a host.
    public static String validateIframeURL(String url) {
        Objects.requireNonNull(url, "url");
        var uri = URI.create(url);
        if (!url.equals("about:blank") && (uri.getHost() == null
                || !("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme())))) {
            throw new IllegalArgumentException("Invalid iframe URL");
        }
        return url;
    }

    /// Converts physical pixel bounds into CSS logical coordinates using {@code scale}.
    public static LogicalRect toLogical(IntRect bounds, float scale) {
        return new LogicalRect(bounds.x() / scale, bounds.y() / scale,
                bounds.width() / scale, bounds.height() / scale);
    }

    /// Converts a physical clip rectangle inside {@code bounds} into CSS {@code clip-path} insets.
    public static ClipInsets clipInsets(IntRect bounds, IntRect clip, float scale) {
        return new ClipInsets((clip.y() - bounds.y()) / scale, (bounds.right() - clip.right()) / scale,
                (bounds.bottom() - clip.bottom()) / scale, (clip.x() - bounds.x()) / scale);
    }
}
